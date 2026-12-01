import {
  base64ToBytes,
  buildAad,
  bytesToBase64,
  computeEcdhSharedSecret,
  computeKeyProof,
  computeResumeProof,
  constantTimeEqualStrings,
  decryptAesGcm,
  derivePerConnectionSessionKey,
  deriveSessionKeys,
  encryptAesGcm,
  exportPublicKeySpkiB64,
  generateEcKeyPair,
  importPeerPublicKeySpkiB64,
  randomBase64,
  ReplayCounterGuard,
} from "../shared/crypto";
import {
  ALL_COMPANION_SCOPES,
  CompanionScope,
  CompanionTabInfo,
  ConfirmationRequestPayload,
  ConfirmationResponsePayload,
  ConnectionState,
  ErrorPayload,
  HelloPayload,
  isValidProtocolFrame,
  PageContextPayload,
  PairRequestPayload,
  PairResponsePayload,
  PROTOCOL_VERSION,
  ResumeChallengePayload,
  ResumeConfirmPayload,
  ResumeHelloPayload,
  SessionStatusPayload,
  SidePanelStateSnapshot,
  TaskControlPayload,
  TaskCreatePayload,
  TaskUpdatePayload,
  ToolQueryPayload,
  ToolRequestPayload,
  ToolResultPayload,
  WireFrame,
} from "../shared/protocol";
import { computeReconnectDelayMs, DEFAULT_RECONNECT_POLICY } from "../shared/reconnect";
import {
  clearCompanionMeta,
  CompanionConfigMetadata,
  loadCompanionMeta,
  saveCompanionMeta,
} from "../shared/storage";

export type PanelListener = (snapshot: SidePanelStateSnapshot) => void;

export interface BrowserBridge {
  getAllUrlsGranted(): Promise<boolean>;
  requestAllUrlsPermission(): Promise<boolean>;
  listTabs(): Promise<CompanionTabInfo[]>;
  openTab(url: string): Promise<CompanionTabInfo>;
  switchTab(tabId: number): Promise<void>;
  closeTab(tabId: number): Promise<void>;
  executeOnActiveTab(
    toolName: string,
    args: Record<string, unknown>
  ): Promise<Omit<ToolResultPayload, "callId" | "toolName">>;
  captureActivePageContext(): Promise<PageContextPayload | null>;
  getUiMode?: () => "sidepanel" | "tab";
  getTargetTabInfo?: () => Promise<CompanionTabInfo | null>;
  setTargetTab?: (tabId: number) => Promise<void>;
}

export interface CompanionClientOptions {
  heartbeatIntervalMs?: number;
  heartbeatTimeoutMs?: number;
  maxCachedToolResults?: number;
  webSocketFactory?: (url: string) => WebSocket;
}

const DEFAULT_HEARTBEAT_INTERVAL_MS = 20_000;
const DEFAULT_HEARTBEAT_TIMEOUT_MS = 10_000;
const DEFAULT_MAX_CACHED_RESULTS = 100;

export class CompanionClient {
  private ws: WebSocket | null = null;
  private pairingSecretBytes: Uint8Array | null = null;
  private aesKeyBytes: Uint8Array | null = null;
  private outboundCounter = 0;
  private replayGuard = new ReplayCounterGuard(0);

  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private heartbeatIntervalTimer: ReturnType<typeof setInterval> | null = null;
  private heartbeatTimeoutTimer: ReturnType<typeof setTimeout> | null = null;

  private manualDisconnect = false;
  private inFlightCalls = new Map<string, string>();
  private completedToolResults = new Map<string, ToolResultPayload>();

  private pendingPair: {
    code: string;
    host: string;
    port: number;
    deviceName: string;
    clientKeyPair: CryptoKeyPair;
    clientSpki: string;
    clientNonce: string;
  } | null = null;

  private pendingResume: {
    deviceId: string;
    clientNonce: string;
  } | null = null;

  private readonly heartbeatIntervalMs: number;
  private readonly heartbeatTimeoutMs: number;
  private readonly maxCachedToolResults: number;
  private readonly createSocket: (url: string) => WebSocket;

  private state: SidePanelStateSnapshot = {
    connectionState: "disconnected",
    host: "127.0.0.1",
    port: 18790,
    deviceId: null,
    deviceName: "Chrome Companion",
    grantedScopes: [],
    expiresAt: null,
    connectedSinceMs: null,
    reconnectAttempt: 0,
    nextRetryDelayMs: null,
    maxReconnectAttempts: 0,
    lastError: null,
    hasAllUrlsPermission: false,
    activeTask: null,
    steps: [],
    events: [],
    activeTasks: [],
    historyTasks: [],
    historyIncluded: true,
    historyDeniedReason: null,
    pendingConfirmations: [],
    monitoredSessions: [],
    tabs: [],
    latestPageContext: null,
    uiMode: "sidepanel",
    targetTab: null,
  };

  private listeners = new Set<PanelListener>();

  constructor(
    private readonly browser: BrowserBridge,
    options: CompanionClientOptions = {}
  ) {
    this.heartbeatIntervalMs = options.heartbeatIntervalMs ?? DEFAULT_HEARTBEAT_INTERVAL_MS;
    this.heartbeatTimeoutMs = options.heartbeatTimeoutMs ?? DEFAULT_HEARTBEAT_TIMEOUT_MS;
    this.maxCachedToolResults = options.maxCachedToolResults ?? DEFAULT_MAX_CACHED_RESULTS;
    this.createSocket = options.webSocketFactory ?? ((url: string) => new WebSocket(url));
  }

  subscribe(listener: PanelListener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  getSnapshot(): SidePanelStateSnapshot {
    return { ...this.state };
  }

  private emit() {
    const snap = this.getSnapshot();
    for (const l of this.listeners) {
      l(snap);
    }
  }

  async initializeFromStorage(): Promise<void> {
    const hasPerms = await this.browser.getAllUrlsGranted();
    const meta = await loadCompanionMeta();
    const tabs = await this.browser.listTabs().catch(() => []);
    const uiMode = this.browser.getUiMode ? this.browser.getUiMode() : "sidepanel";
    const targetTab = this.browser.getTargetTabInfo
      ? await this.browser.getTargetTabInfo().catch(() => null)
      : null;

    this.state = {
      ...this.state,
      hasAllUrlsPermission: hasPerms,
      tabs,
      uiMode,
      targetTab,
    };

    if (meta && meta.deviceId && meta.pairingSecretB64) {
      if (Date.now() > meta.expiresAt) {
        await this.clearStoredCredentials("Paired session expired. Pair again on Android.", "needs_repair");
        return;
      }
      this.pairingSecretBytes = base64ToBytes(meta.pairingSecretB64);
      this.aesKeyBytes = null;
      this.outboundCounter = 0;
      this.replayGuard = new ReplayCounterGuard(0);
      this.state = {
        ...this.state,
        host: meta.host,
        port: meta.port,
        deviceId: meta.deviceId,
        deviceName: meta.deviceName,
        grantedScopes: meta.grantedScopes,
        expiresAt: meta.expiresAt,
      };
      this.emit();
      if (meta.desiredConnected) {
        await this.connectExisting();
      }
    } else {
      this.emit();
    }
  }

  async refreshPermissionsAndTabs(): Promise<void> {
    const hasPerms = await this.browser.getAllUrlsGranted();
    const tabs = await this.browser.listTabs().catch(() => []);
    const uiMode = this.browser.getUiMode ? this.browser.getUiMode() : this.state.uiMode;
    const targetTab = this.browser.getTargetTabInfo
      ? await this.browser.getTargetTabInfo().catch(() => this.state.targetTab)
      : this.state.targetTab;
    this.state = { ...this.state, hasAllUrlsPermission: hasPerms, tabs, uiMode, targetTab };
    this.emit();
  }

  async selectTargetTab(tabId: number): Promise<void> {
    if (this.browser.setTargetTab) {
      await this.browser.setTargetTab(tabId);
    }
    await this.refreshPermissionsAndTabs();
  }

  async pair(params: {
    host: string;
    port: number;
    code: string;
    deviceName?: string;
    requestedScopes?: CompanionScope[];
  }): Promise<void> {
    const cleanHost = params.host.trim() || "127.0.0.1";
    const cleanCode = params.code.trim();
    if (!/^\d{8}$/.test(cleanCode)) {
      this.setState({ lastError: "Pairing code must be exactly 8 digits.", connectionState: "error" });
      return;
    }
    this.clearReconnectTimer();
    this.stopHeartbeatTimers();
    this.closeSocketOnly();
    this.manualDisconnect = false;

    const kp = await generateEcKeyPair();
    const clientSpki = await exportPublicKeySpkiB64(kp.publicKey);
    const clientNonce = randomBase64(16);
    const deviceName = params.deviceName?.trim() || "Chrome Companion";
    const scopes = params.requestedScopes?.length ? params.requestedScopes : ALL_COMPANION_SCOPES;

    this.pendingPair = {
      code: cleanCode,
      host: cleanHost,
      port: params.port,
      deviceName,
      clientKeyPair: kp,
      clientSpki,
      clientNonce,
    };

    this.setState({
      connectionState: "pairing",
      host: cleanHost,
      port: params.port,
      lastError: null,
      reconnectAttempt: 0,
      nextRetryDelayMs: null,
      connectedSinceMs: null,
    });

    const url = `ws://${cleanHost}:${params.port}`;
    try {
      const socket = this.createSocket(url);
      this.ws = socket;

      socket.onopen = () => {
        const pairPayload: PairRequestPayload = {
          pairingCode: cleanCode,
          deviceName,
          clientPublicKeySpki: clientSpki,
          clientNonce,
          requestedScopes: scopes,
        };
        const frame: WireFrame = {
          protocolVersion: PROTOCOL_VERSION,
          type: "pair",
          requestId: crypto.randomUUID(),
          timestampMs: Date.now(),
          payload: pairPayload as unknown as Record<string, unknown>,
        };
        socket.send(JSON.stringify(frame));
      };

      this.attachSocketHandlers(socket);
    } catch (err) {
      this.pendingPair = null;
      this.setState({
        connectionState: "error",
        lastError: err instanceof Error ? err.message : "Failed to open WebSocket connection",
      });
    }
  }

  async connectExisting(): Promise<void> {
    if (!this.pairingSecretBytes || !this.state.deviceId) {
      this.setState({
        connectionState: "disconnected",
        lastError: "Not paired yet. Enter an 8-digit pairing code from Android.",
      });
      return;
    }
    if (this.state.expiresAt && Date.now() > this.state.expiresAt) {
      await this.clearStoredCredentials("Paired session expired. Generate a new code on Android.", "needs_repair");
      return;
    }

    this.clearReconnectTimer();
    this.stopHeartbeatTimers();
    this.closeSocketOnly();
    this.manualDisconnect = false;
    this.aesKeyBytes = null;
    this.outboundCounter = 0;
    this.replayGuard = new ReplayCounterGuard(0);
    await this.saveDesiredConnected(true);

    this.setState({
      connectionState: this.state.reconnectAttempt > 0 ? "reconnecting" : "connecting",
      lastError: null,
      connectedSinceMs: null,
    });

    const url = `ws://${this.state.host}:${this.state.port}`;
    try {
      const socket = this.createSocket(url);
      this.ws = socket;
      socket.onopen = () => {
        if (!this.state.deviceId) return;
        const clientNonce = randomBase64(16);
        this.pendingResume = {
          deviceId: this.state.deviceId,
          clientNonce,
        };
        const helloPayload: ResumeHelloPayload = {
          deviceId: this.state.deviceId,
          clientNonce,
        };
        const frame: WireFrame = {
          protocolVersion: PROTOCOL_VERSION,
          type: "resume.hello",
          requestId: crypto.randomUUID(),
          timestampMs: Date.now(),
          deviceId: this.state.deviceId,
          payload: helloPayload as unknown as Record<string, unknown>,
        };
        socket.send(JSON.stringify(frame));
      };
      this.attachSocketHandlers(socket);
    } catch (err) {
      this.scheduleReconnect(err instanceof Error ? err.message : "Connection failed");
    }
  }

  async disconnect(): Promise<void> {
    this.manualDisconnect = true;
    this.clearReconnectTimer();
    this.stopHeartbeatTimers();
    this.pendingPair = null;
    this.pendingResume = null;
    await this.saveDesiredConnected(false);

    if (this.ws && this.ws.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
      await this.sendEncrypted(
        "session.status",
        { action: "disconnect" } satisfies SessionStatusPayload as unknown as Record<string, unknown>
      ).catch(() => undefined);
    }
    this.closeSocketOnly();
    this.aesKeyBytes = null;
    this.setState({
      connectionState: "disconnected",
      connectedSinceMs: null,
      reconnectAttempt: 0,
      nextRetryDelayMs: null,
      lastError: null,
    });
  }

  async forgetDevice(): Promise<void> {
    await this.disconnect();
    await this.clearStoredCredentials(null, "disconnected");
  }

  async unpairAndClear(): Promise<void> {
    await this.forgetDevice();
  }

  async wakeAndEnsureConnected(): Promise<void> {
    if (this.ws && this.ws.readyState === WebSocket.OPEN && this.aesKeyBytes) {
      await this.sendHeartbeat();
      return;
    }
    const meta = await loadCompanionMeta();
    if (meta?.desiredConnected && this.pairingSecretBytes && this.state.deviceId) {
      await this.connectExisting();
    }
  }

  async sendHeartbeat(): Promise<void> {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN || !this.aesKeyBytes || !this.state.deviceId) {
      const meta = await loadCompanionMeta();
      if (meta?.desiredConnected && this.pairingSecretBytes && !this.manualDisconnect) {
        if (this.state.connectionState !== "connecting" && this.state.connectionState !== "pairing") {
          await this.connectExisting();
        }
      }
      return;
    }
    const sent = await this.sendEncrypted("session.status", { action: "status" });
    if (sent) {
      this.armHeartbeatTimeout();
    }
  }

  async createTask(goal: string, maxRequests?: number, maxTokens?: number, maxDurationSec?: number): Promise<void> {
    const payload: TaskCreatePayload = {
      goal: goal.trim(),
      ...(maxRequests ? { maxRequests } : {}),
      ...(maxTokens ? { maxTokens } : {}),
      ...(maxDurationSec ? { maxDurationSec } : {}),
    };
    await this.sendEncrypted("task.create", payload as unknown as Record<string, unknown>);
  }

  async controlTask(action: TaskControlPayload["action"], taskId?: number): Promise<void> {
    const payload: TaskControlPayload = { action, ...(taskId ? { taskId } : {}) };
    await this.sendEncrypted("task.control", payload as unknown as Record<string, unknown>);
  }

  async respondConfirmation(confirmationId: string, taskId: number | undefined, approved: boolean): Promise<void> {
    const payload: ConfirmationResponsePayload = { confirmationId, taskId, approved };
    await this.sendEncrypted("confirmation.response", payload as unknown as Record<string, unknown>);
    this.setState({
      pendingConfirmations: this.state.pendingConfirmations.filter((c) => c.confirmationId !== confirmationId),
    });
  }

  async shareCurrentPageContext(): Promise<PageContextPayload | null> {
    const ctx = await this.browser.captureActivePageContext();
    if (!ctx) {
      this.setState({ lastError: "Unable to read active tab. Click extension icon or grant page access." });
      return null;
    }
    this.setState({ latestPageContext: ctx, lastError: null });
    if (this.ws?.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
      await this.sendEncrypted("page.context", ctx as unknown as Record<string, unknown>);
    }
    return ctx;
  }

  async manageTabsAction(
    action: "list_tabs" | "open_tab" | "switch_tab" | "close_tab",
    opts?: { url?: string; tabId?: number; confirmed?: boolean }
  ): Promise<void> {
    if (!this.state.grantedScopes.includes("manage_tabs")) {
      this.setState({ lastError: "Missing 'manage_tabs' scope on Android Paired Devices." });
      return;
    }
    if (action === "close_tab" && !opts?.confirmed) {
      this.setState({ lastError: "Closing a tab requires explicit confirmation." });
      return;
    }
    if (action === "open_tab" && opts?.url) {
      await this.browser.openTab(opts.url);
    } else if (action === "switch_tab" && opts?.tabId) {
      await this.browser.switchTab(opts.tabId);
    } else if (action === "close_tab" && opts?.tabId) {
      await this.browser.closeTab(opts.tabId);
    }
    const tabs = await this.browser.listTabs();
    const targetTab = this.browser.getTargetTabInfo
      ? await this.browser.getTargetTabInfo().catch(() => this.state.targetTab)
      : this.state.targetTab;
    this.setState({ tabs, targetTab, lastError: null });
    if (this.ws?.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
      await this.sendEncrypted("session.status", {
        action,
        targetUrl: opts?.url,
        tabId: opts?.tabId,
        confirmed: opts?.confirmed ?? false,
        tabs,
      } satisfies SessionStatusPayload as unknown as Record<string, unknown>);
    }
  }

  private attachSocketHandlers(socket: WebSocket) {
    socket.onmessage = async (event) => {
      try {
        await this.handleRawWireMessage(String(event.data));
      } catch (err) {
        this.setState({
          lastError: err instanceof Error ? err.message : "Invalid protocol frame",
        });
      }
    };

    socket.onclose = async (ev) => {
      if (this.ws === socket) {
        this.ws = null;
      }
      this.stopHeartbeatTimers();
      this.aesKeyBytes = null;
      this.pendingResume = null;
      const wasManual = this.manualDisconnect;
      const isRevokedOrExpired = ev.code === 4001;
      const isHardRejected = ev.code === 4002 || ev.code === 4003 || ev.code === 4004 || ev.code === 4005 || ev.code === 4006;

      if (isRevokedOrExpired) {
        await this.clearStoredCredentials(
          ev.reason || "Device revoked or session expired on Android.",
          "needs_repair"
        );
        return;
      }
      if (wasManual || isHardRejected || !this.pairingSecretBytes || !this.state.deviceId) {
        this.pendingPair = null;
        this.setState({
          connectionState: ev.code >= 4000 ? "needs_repair" : "disconnected",
          connectedSinceMs: null,
          reconnectAttempt: 0,
          nextRetryDelayMs: null,
          lastError: ev.reason || this.state.lastError,
        });
        return;
      }
      this.scheduleReconnect(ev.reason || `Connection closed (${ev.code})`);
    };

    socket.onerror = () => {
      // onclose handles backoff & reconnect cleanly
    };
  }

  private async handleRawWireMessage(raw: string): Promise<void> {
    const parsed = JSON.parse(raw) as unknown;
    if (!isValidProtocolFrame(parsed)) {
      throw new Error("Unsupported or malformed protocol frame");
    }

    if (parsed.type === "pair") {
      await this.handlePairResponse(parsed);
      return;
    }

    if (parsed.type === "resume.challenge") {
      await this.handleResumeChallenge(parsed);
      return;
    }

    if (parsed.type === "error") {
      const errPayload = (parsed.payload || {}) as unknown as ErrorPayload;
      this.setState({
        lastError: `${errPayload.code || "ERROR"}: ${errPayload.message || "Unknown server error"}`,
        ...(errPayload.fatal ? { connectionState: "error" as ConnectionState } : {}),
      });
      if (
        errPayload.code === "DEVICE_REVOKED" ||
        errPayload.code === "SESSION_EXPIRED" ||
        errPayload.code === "UNKNOWN_DEVICE"
      ) {
        await this.clearStoredCredentials(errPayload.message, "needs_repair");
      }
      return;
    }

    if (parsed.type === "encrypted") {
      await this.handleEncryptedEnvelope(parsed);
      return;
    }
  }

  private async handlePairResponse(frame: WireFrame): Promise<void> {
    const pending = this.pendingPair;
    if (!pending) return;
    this.pendingPair = null;

    const resp = frame.payload as unknown as PairResponsePayload | undefined;
    if (!resp?.paired || !resp.deviceId || !resp.serverPublicKeySpki || !resp.serverNonce || !resp.keyProof) {
      this.setState({ connectionState: "error", lastError: "Malformed pair response from Android." });
      return;
    }

    const peerPub = await importPeerPublicKeySpkiB64(resp.serverPublicKeySpki);
    const sharedSecret = await computeEcdhSharedSecret(pending.clientKeyPair.privateKey, peerPub);
    const derived = await deriveSessionKeys(
      sharedSecret,
      pending.code,
      pending.clientNonce,
      resp.serverNonce
    );
    const expectedProof = await computeKeyProof(
      derived.proofKeyBytes,
      pending.clientSpki,
      resp.serverPublicKeySpki
    );
    if (!constantTimeEqualStrings(expectedProof, resp.keyProof)) {
      this.closeSocketOnly();
      this.setState({
        connectionState: "error",
        lastError: "ECDH key confirmation failed! Possible MITM or wrong pairing session.",
      });
      return;
    }

    this.pairingSecretBytes = derived.aesKeyBytes;
    this.aesKeyBytes = derived.aesKeyBytes;
    this.outboundCounter = 0;
    this.replayGuard = new ReplayCounterGuard(0);

    const granted = (resp.grantedScopes || []).filter((s): s is CompanionScope =>
      (ALL_COMPANION_SCOPES as string[]).includes(s)
    );

    const meta: CompanionConfigMetadata = {
      host: pending.host,
      port: pending.port,
      deviceId: resp.deviceId,
      deviceName: resp.deviceName || pending.deviceName,
      pairingSecretB64: bytesToBase64(derived.aesKeyBytes),
      grantedScopes: granted,
      expiresAt: resp.expiresAt,
      desiredConnected: true,
    };
    await saveCompanionMeta(meta);

    this.setState({
      connectionState: "connected",
      deviceId: resp.deviceId,
      deviceName: meta.deviceName,
      grantedScopes: granted,
      expiresAt: resp.expiresAt,
      connectedSinceMs: Date.now(),
      reconnectAttempt: 0,
      nextRetryDelayMs: null,
      lastError: null,
    });
    this.startHeartbeatLoop();

    await this.sendEncrypted("hello", {
      clientName: meta.deviceName,
      clientVersion: "1.0.0",
    });
  }

  private async handleResumeChallenge(frame: WireFrame): Promise<void> {
    const pending = this.pendingResume;
    this.pendingResume = null;
    if (!pending || !this.pairingSecretBytes || !this.ws || this.ws.readyState !== WebSocket.OPEN) {
      return;
    }

    const challenge = frame.payload as unknown as ResumeChallengePayload | undefined;
    if (!challenge?.serverNonce || !challenge.serverProof) {
      this.closeSocketOnly();
      this.setState({ connectionState: "error", lastError: "Malformed resume.challenge from Android." });
      return;
    }

    const expectedServerProof = await computeResumeProof(
      this.pairingSecretBytes,
      "server",
      pending.deviceId,
      pending.clientNonce,
      challenge.serverNonce
    );
    if (!constantTimeEqualStrings(expectedServerProof, challenge.serverProof)) {
      this.closeSocketOnly();
      this.setState({
        connectionState: "needs_repair",
        lastError: "Server resume proof verification failed.",
      });
      return;
    }

    const clientProof = await computeResumeProof(
      this.pairingSecretBytes,
      "client",
      pending.deviceId,
      pending.clientNonce,
      challenge.serverNonce
    );
    const ephemeralKey = await derivePerConnectionSessionKey(
      this.pairingSecretBytes,
      pending.clientNonce,
      challenge.serverNonce
    );

    this.aesKeyBytes = ephemeralKey;
    this.outboundCounter = 0;
    this.replayGuard = new ReplayCounterGuard(0);

    const confirmPayload: ResumeConfirmPayload = { clientProof };
    const confirmFrame: WireFrame = {
      protocolVersion: PROTOCOL_VERSION,
      type: "resume.confirm",
      requestId: crypto.randomUUID(),
      timestampMs: Date.now(),
      deviceId: pending.deviceId,
      payload: confirmPayload as unknown as Record<string, unknown>,
    };
    this.ws.send(JSON.stringify(confirmFrame));
    this.startHeartbeatLoop();
  }

  private async handleEncryptedEnvelope(envelope: WireFrame): Promise<void> {
    if (!this.aesKeyBytes || !this.state.deviceId) {
      throw new Error("Received encrypted envelope without an active per-connection session key");
    }
    if (
      envelope.deviceId !== this.state.deviceId ||
      typeof envelope.counter !== "number" ||
      !envelope.iv ||
      !envelope.ciphertext
    ) {
      throw new Error("Invalid encrypted envelope fields");
    }

    if (!this.replayGuard.accept(envelope.counter)) {
      this.closeSocketOnly();
      throw new Error(`Rejected replayed server message counter ${envelope.counter}`);
    }

    const aad = buildAad(PROTOCOL_VERSION, envelope.deviceId, "s2c", envelope.counter);
    const plainJson = await decryptAesGcm(this.aesKeyBytes, envelope.iv, envelope.ciphertext, aad);
    this.clearHeartbeatTimeout();

    const inner = JSON.parse(plainJson) as unknown;
    if (!isValidProtocolFrame(inner)) {
      throw new Error("Malformed decrypted protocol frame");
    }

    await this.dispatchDecryptedMessage(inner);
  }

  private async dispatchDecryptedMessage(msg: WireFrame): Promise<void> {
    switch (msg.type) {
      case "hello": {
        const p = (msg.payload || {}) as unknown as HelloPayload;
        const granted = (p.grantedScopes || this.state.grantedScopes) as CompanionScope[];
        this.setState({
          connectionState: "connected",
          grantedScopes: granted,
          connectedSinceMs: this.state.connectedSinceMs ?? Date.now(),
          reconnectAttempt: 0,
          nextRetryDelayMs: null,
          lastError: null,
        });
        await this.updateStoredScopes(granted);
        break;
      }

      case "task.update": {
        const u = (msg.payload || {}) as unknown as TaskUpdatePayload;
        this.setState({
          activeTask: u.task ?? this.state.activeTask,
          steps: u.steps ?? this.state.steps,
          events: u.events ?? this.state.events,
          activeTasks: u.activeTasks ?? this.state.activeTasks,
          historyTasks: u.historyTasks ?? this.state.historyTasks,
          historyIncluded: u.historyIncluded ?? this.state.historyIncluded,
          historyDeniedReason: u.historyDeniedReason ?? null,
        });
        break;
      }

      case "confirmation.request": {
        const c = msg.payload as unknown as ConfirmationRequestPayload;
        if (c?.confirmationId) {
          const exists = this.state.pendingConfirmations.some((x) => x.confirmationId === c.confirmationId);
          if (!exists) {
            this.setState({
              pendingConfirmations: [...this.state.pendingConfirmations, c],
            });
          }
        }
        break;
      }

      case "session.status": {
        const s = (msg.payload || {}) as unknown as SessionStatusPayload;
        const granted = (s.grantedScopes || this.state.grantedScopes) as CompanionScope[];
        const tabs = await this.browser.listTabs().catch(() => this.state.tabs);
        this.setState({
          grantedScopes: granted,
          expiresAt: s.expiresAt ?? this.state.expiresAt,
          monitoredSessions: s.monitoredSessions ?? this.state.monitoredSessions,
          tabs,
        });
        await this.updateStoredScopes(granted);
        break;
      }

      case "tool.query": {
        const q = msg.payload as unknown as ToolQueryPayload | undefined;
        if (q?.callId) {
          const cached = this.completedToolResults.get(q.callId);
          if (cached) {
            const replayResp: ToolResultPayload = {
              ...cached,
              inFlight: false,
              status: "completed",
              replay: true,
              untrusted: true,
            };
            await this.sendEncrypted("tool.result", replayResp as unknown as Record<string, unknown>, q.callId);
          } else if (this.inFlightCalls.has(q.callId)) {
            const inFlightResp: ToolResultPayload = {
              callId: q.callId,
              toolName: this.inFlightCalls.get(q.callId) ?? "",
              success: false,
              failureReason: "IN_FLIGHT",
              observed: "Tool execution still in progress",
              inFlight: true,
              status: "in_progress",
              replay: false,
              untrusted: true,
            };
            await this.sendEncrypted("tool.result", inFlightResp as unknown as Record<string, unknown>, q.callId);
          } else {
            const missingResp: ToolResultPayload = {
              callId: q.callId,
              toolName: "",
              success: false,
              failureReason: "CALL_NOT_FOUND",
              observed: "Unknown tool call: no active or recent tool call found",
              inFlight: false,
              status: "unknown",
              replay: false,
              untrusted: true,
            };
            await this.sendEncrypted("tool.result", missingResp as unknown as Record<string, unknown>, q.callId);
          }
        }
        break;
      }

      case "tool.request": {
        const req = msg.payload as unknown as ToolRequestPayload;
        if (req?.callId && req?.toolName) {
          const cached = this.completedToolResults.get(req.callId);
          if (cached) {
            const replayResp: ToolResultPayload = {
              ...cached,
              inFlight: false,
              status: "completed",
              replay: true,
              untrusted: true,
            };
            await this.sendEncrypted("tool.result", replayResp as unknown as Record<string, unknown>, req.callId);
            break;
          }
          if (this.inFlightCalls.has(req.callId)) {
            break;
          }
          this.inFlightCalls.set(req.callId, req.toolName);
          try {
            const outcome = await this.browser.executeOnActiveTab(req.toolName, req.args || {});
            const result: ToolResultPayload = {
              callId: req.callId,
              toolName: req.toolName,
              ...outcome,
              inFlight: false,
              status: "completed",
              replay: false,
              untrusted: true,
            };
            this.cacheToolResult(req.callId, result);
            await this.sendEncrypted("tool.result", result as unknown as Record<string, unknown>, req.callId);
            const tabs = await this.browser.listTabs().catch(() => this.state.tabs);
            const targetTab = this.browser.getTargetTabInfo
              ? await this.browser.getTargetTabInfo().catch(() => this.state.targetTab)
              : this.state.targetTab;
            this.setState({ tabs, targetTab });
          } finally {
            this.inFlightCalls.delete(req.callId);
          }
        }
        break;
      }

      case "error": {
        const err = (msg.payload || {}) as unknown as ErrorPayload;
        this.setState({
          lastError: `${err.code}: ${err.message}`,
        });
        break;
      }

      default:
        break;
    }
  }

  private cacheToolResult(callId: string, result: ToolResultPayload) {
    if (this.completedToolResults.has(callId)) {
      this.completedToolResults.delete(callId);
    }
    this.completedToolResults.set(callId, result);
    while (this.completedToolResults.size > this.maxCachedToolResults) {
      const oldestKey = this.completedToolResults.keys().next().value;
      if (oldestKey === undefined) break;
      this.completedToolResults.delete(oldestKey);
    }
  }

  private async sendEncrypted(
    type: string,
    payload: Record<string, unknown>,
    requestId?: string
  ): Promise<boolean> {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN || !this.aesKeyBytes || !this.state.deviceId) {
      return false;
    }
    this.outboundCounter += 1;
    const counter = this.outboundCounter;
    const inner: WireFrame = {
      protocolVersion: PROTOCOL_VERSION,
      type,
      requestId: requestId || crypto.randomUUID(),
      timestampMs: Date.now(),
      payload,
    };
    const aad = buildAad(PROTOCOL_VERSION, this.state.deviceId, "c2s", counter);
    const { ivB64, ciphertextB64 } = await encryptAesGcm(this.aesKeyBytes, JSON.stringify(inner), aad);
    const envelope: WireFrame = {
      protocolVersion: PROTOCOL_VERSION,
      type: "encrypted",
      requestId: inner.requestId,
      timestampMs: Date.now(),
      deviceId: this.state.deviceId,
      counter,
      iv: ivB64,
      ciphertext: ciphertextB64,
    };
    this.ws.send(JSON.stringify(envelope));
    return true;
  }

  private startHeartbeatLoop() {
    this.stopHeartbeatTimers();
    if (this.heartbeatIntervalMs <= 0) return;
    this.heartbeatIntervalTimer = setInterval(() => {
      void this.sendHeartbeat();
    }, this.heartbeatIntervalMs);
  }

  private armHeartbeatTimeout() {
    this.clearHeartbeatTimeout();
    if (this.heartbeatTimeoutMs <= 0) return;
    this.heartbeatTimeoutTimer = setTimeout(() => {
      if (this.ws && !this.manualDisconnect) {
        this.closeSocketOnly();
        this.aesKeyBytes = null;
        this.scheduleReconnect("Heartbeat timed out");
      }
    }, this.heartbeatTimeoutMs);
  }

  private clearHeartbeatTimeout() {
    if (this.heartbeatTimeoutTimer !== null) {
      clearTimeout(this.heartbeatTimeoutTimer);
      this.heartbeatTimeoutTimer = null;
    }
  }

  private stopHeartbeatTimers() {
    if (this.heartbeatIntervalTimer !== null) {
      clearInterval(this.heartbeatIntervalTimer);
      this.heartbeatIntervalTimer = null;
    }
    this.clearHeartbeatTimeout();
  }

  private scheduleReconnect(reason: string) {
    this.clearReconnectTimer();
    const nextAttempt = this.state.reconnectAttempt + 1;
    const delayMs = computeReconnectDelayMs(nextAttempt, DEFAULT_RECONNECT_POLICY);
    this.setState({
      connectionState: "reconnecting",
      connectedSinceMs: null,
      reconnectAttempt: nextAttempt,
      nextRetryDelayMs: delayMs,
      lastError: `${reason}. Reconnecting (attempt ${nextAttempt}) in ${Math.round(delayMs / 1000)}s...`,
    });
    this.reconnectTimer = setTimeout(() => {
      void this.connectExisting();
    }, delayMs);
  }

  private clearReconnectTimer() {
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private closeSocketOnly() {
    if (this.ws) {
      try {
        this.ws.onopen = null;
        this.ws.onmessage = null;
        this.ws.onclose = null;
        this.ws.onerror = null;
        this.ws.close(1000, "Client closed");
      } catch {
        // ignore
      }
      this.ws = null;
    }
  }

  private async saveDesiredConnected(desired: boolean) {
    const meta = await loadCompanionMeta();
    if (meta) {
      await saveCompanionMeta({ ...meta, desiredConnected: desired });
    }
  }

  private async updateStoredScopes(scopes: CompanionScope[]) {
    const meta = await loadCompanionMeta();
    if (meta) {
      await saveCompanionMeta({ ...meta, grantedScopes: scopes });
    }
  }

  private async clearStoredCredentials(reason: string | null, nextState: ConnectionState) {
    this.stopHeartbeatTimers();
    this.clearReconnectTimer();
    this.pairingSecretBytes = null;
    this.aesKeyBytes = null;
    this.outboundCounter = 0;
    this.replayGuard = new ReplayCounterGuard(0);
    this.inFlightCalls.clear();
    this.completedToolResults.clear();
    await clearCompanionMeta();
    this.setState({
      connectionState: nextState,
      deviceId: null,
      grantedScopes: [],
      expiresAt: null,
      connectedSinceMs: null,
      reconnectAttempt: 0,
      nextRetryDelayMs: null,
      pendingConfirmations: [],
      lastError: reason,
    });
  }

  private setState(partial: Partial<SidePanelStateSnapshot>) {
    this.state = { ...this.state, ...partial };
    this.emit();
  }
}
