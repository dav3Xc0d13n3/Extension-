// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import manifestJson from "../public/manifest.json";
import { BrowserBridge, CompanionClient } from "../src/background/companionClient";
import {
  buildAad,
  computeEcdhSharedSecret,
  computeKeyProof,
  computeResumeProof,
  decryptAesGcm,
  derivePerConnectionSessionKey,
  deriveSessionKeys,
  encryptAesGcm,
  exportPublicKeySpkiB64,
  generateEcKeyPair,
  importPeerPublicKeySpkiB64,
  randomBase64,
  ReplayCounterGuard,
} from "../src/shared/crypto";
import {
  PROTOCOL_VERSION,
  PairRequestPayload,
  PairResponsePayload,
  ResumeChallengePayload,
  ResumeConfirmPayload,
  ResumeHelloPayload,
  ToolQueryPayload,
  ToolResultPayload,
  WireFrame,
} from "../src/shared/protocol";

class FakeWebSocket {
  static OPEN = 1;
  static CLOSED = 3;
  readyState = 0;
  onopen: ((ev: unknown) => void) | null = null;
  onmessage: ((ev: { data: string }) => void) | null = null;
  onclose: ((ev: { code: number; reason: string }) => void) | null = null;
  onerror: ((ev: unknown) => void) | null = null;
  sent: string[] = [];

  constructor(
    public readonly url: string,
    private readonly onClientSend: (ws: FakeWebSocket, raw: string) => void
  ) {}

  openNow() {
    this.readyState = FakeWebSocket.OPEN;
    this.onopen?.({});
  }

  send(data: string) {
    this.sent.push(data);
    this.onClientSend(this, data);
  }

  receiveServerText(data: string) {
    this.onmessage?.({ data });
  }

  close(code = 1000, reason = "closed") {
    if (this.readyState === FakeWebSocket.CLOSED) return;
    this.readyState = FakeWebSocket.CLOSED;
    this.onclose?.({ code, reason });
  }
}

class FakeAndroidCompanionServer {
  private deviceId = "dev-test-123";
  private pairingSecret: Uint8Array | null = null;
  private ephemeralKey: Uint8Array | null = null;
  private serverCounter = 0;
  private clientGuard = new ReplayCounterGuard(0);
  private pendingResume: { clientNonce: string; serverNonce: string } | null = null;
  private activeWs: FakeWebSocket | null = null;
  public tamperServerProof = false;
  public resumeCount = 0;
  public sockets: FakeWebSocket[] = [];
  public seenC2sCounters: number[] = [];
  public onDecryptedClientFrame: ((ws: FakeWebSocket, inner: WireFrame) => void) | null = null;
  public onResumeCompleted: ((resumeCount: number, ws: FakeWebSocket) => void) | null = null;

  attachSocket = (url: string): WebSocket => {
    const ws = new FakeWebSocket(url, (sock, raw) => {
      void this.handleClientMessage(sock, raw);
    });
    this.activeWs = ws;
    this.sockets.push(ws);
    queueMicrotask(() => ws.openNow());
    return ws as unknown as WebSocket;
  };

  get currentSocket(): FakeWebSocket {
    if (!this.activeWs) throw new Error("No active socket");
    return this.activeWs;
  }

  dropCurrentSocket(code = 1006, reason = "Network drop") {
    this.activeWs?.close(code, reason);
  }

  async sendEncryptedToolRequest(callId: string, toolName: string, args: Record<string, unknown>) {
    await this.sendEncrypted(this.currentSocket, "tool.request", { callId, toolName, args }, callId);
  }

  async sendEncryptedToolQuery(callId: string, ws: FakeWebSocket = this.currentSocket) {
    await this.sendEncrypted(
      ws,
      "tool.query",
      { callId } satisfies ToolQueryPayload as unknown as Record<string, unknown>,
      callId
    );
  }

  private async handleClientMessage(ws: FakeWebSocket, raw: string) {
    const frame = JSON.parse(raw) as WireFrame;
    if (frame.type === "pair") {
      const req = frame.payload as unknown as PairRequestPayload;
      const serverKp = await generateEcKeyPair();
      const serverSpki = await exportPublicKeySpkiB64(serverKp.publicKey);
      const clientPub = await importPeerPublicKeySpkiB64(req.clientPublicKeySpki);
      const secret = await computeEcdhSharedSecret(serverKp.privateKey, clientPub);
      const serverNonce = randomBase64(16);
      const derived = await deriveSessionKeys(secret, req.pairingCode, req.clientNonce, serverNonce);
      const keyProof = await computeKeyProof(derived.proofKeyBytes, req.clientPublicKeySpki, serverSpki);
      this.pairingSecret = derived.aesKeyBytes;
      this.ephemeralKey = derived.aesKeyBytes;
      this.serverCounter = 0;
      this.clientGuard = new ReplayCounterGuard(0);

      const resp: PairResponsePayload = {
        paired: true,
        deviceId: this.deviceId,
        deviceName: req.deviceName,
        serverPublicKeySpki: serverSpki,
        serverNonce,
        keyProof,
        grantedScopes: req.requestedScopes,
        expiresAt: Date.now() + 3_600_000,
      };
      ws.receiveServerText(
        JSON.stringify({
          protocolVersion: PROTOCOL_VERSION,
          type: "pair",
          requestId: frame.requestId,
          timestampMs: Date.now(),
          deviceId: this.deviceId,
          payload: resp as unknown as Record<string, unknown>,
        } satisfies WireFrame)
      );
      return;
    }

    if (frame.type === "resume.hello") {
      const req = frame.payload as unknown as ResumeHelloPayload;
      if (!this.pairingSecret) return;
      const serverNonce = randomBase64(16);
      this.pendingResume = { clientNonce: req.clientNonce, serverNonce };
      let serverProof = await computeResumeProof(
        this.pairingSecret,
        "server",
        this.deviceId,
        req.clientNonce,
        serverNonce
      );
      if (this.tamperServerProof) {
        serverProof = "tampered-invalid-proof";
      }
      const ch: ResumeChallengePayload = { serverNonce, serverProof };
      ws.receiveServerText(
        JSON.stringify({
          protocolVersion: PROTOCOL_VERSION,
          type: "resume.challenge",
          requestId: frame.requestId,
          timestampMs: Date.now(),
          deviceId: this.deviceId,
          payload: ch as unknown as Record<string, unknown>,
        } satisfies WireFrame)
      );
      return;
    }

    if (frame.type === "resume.confirm") {
      const req = frame.payload as unknown as ResumeConfirmPayload;
      if (!this.pairingSecret || !this.pendingResume) return;
      const expected = await computeResumeProof(
        this.pairingSecret,
        "client",
        this.deviceId,
        this.pendingResume.clientNonce,
        this.pendingResume.serverNonce
      );
      if (req.clientProof !== expected) {
        ws.close(4003, "Invalid client proof");
        return;
      }
      this.ephemeralKey = await derivePerConnectionSessionKey(
        this.pairingSecret,
        this.pendingResume.clientNonce,
        this.pendingResume.serverNonce
      );
      this.pendingResume = null;
      this.serverCounter = 0;
      this.clientGuard = new ReplayCounterGuard(0);
      this.resumeCount += 1;

      await this.sendEncrypted(ws, "hello", {
        clientName: "Chrome",
        serverName: "NEMO AI",
        pairedDeviceId: this.deviceId,
        authenticated: true,
        grantedScopes: ["run_tasks", "read_page_context", "interact", "manage_tabs", "navigate", "view_history"],
      });
      this.onResumeCompleted?.(this.resumeCount, ws);
      return;
    }

    if (frame.type === "encrypted") {
      if (!this.ephemeralKey || !frame.iv || !frame.ciphertext || typeof frame.counter !== "number") {
        throw new Error("Bad encrypted envelope");
      }
      this.seenC2sCounters.push(frame.counter);
      if (!this.clientGuard.accept(frame.counter)) {
        ws.close(4006, "REPLAY_REJECTED");
        return;
      }
      const aad = buildAad(PROTOCOL_VERSION, this.deviceId, "c2s", frame.counter);
      const plain = await decryptAesGcm(this.ephemeralKey, frame.iv, frame.ciphertext, aad);
      const inner = JSON.parse(plain) as WireFrame;
      this.onDecryptedClientFrame?.(ws, inner);
    }
  }

  async sendEncrypted(
    ws: FakeWebSocket,
    type: string,
    payload: Record<string, unknown>,
    requestId = "srv-1"
  ) {
    if (!this.ephemeralKey) throw new Error("No ephemeral key");
    this.serverCounter += 1;
    const inner: WireFrame = {
      protocolVersion: PROTOCOL_VERSION,
      type,
      requestId,
      timestampMs: Date.now(),
      payload,
    };
    const aad = buildAad(PROTOCOL_VERSION, this.deviceId, "s2c", this.serverCounter);
    const { ivB64, ciphertextB64 } = await encryptAesGcm(this.ephemeralKey, JSON.stringify(inner), aad);
    ws.receiveServerText(
      JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        type: "encrypted",
        requestId,
        timestampMs: Date.now(),
        deviceId: this.deviceId,
        counter: this.serverCounter,
        iv: ivB64,
        ciphertext: ciphertextB64,
      } satisfies WireFrame)
    );
  }
}

function createMemoryChromeStorage() {
  const localMap = new Map<string, unknown>();
  const sessionMap = new Map<string, unknown>();
  (globalThis as unknown as { chrome: unknown }).chrome = {
    storage: {
      local: {
        get: async (keys: string[]) => {
          const out: Record<string, unknown> = {};
          for (const k of keys) out[k] = localMap.get(k);
          return out;
        },
        set: async (obj: Record<string, unknown>) => {
          for (const [k, v] of Object.entries(obj)) localMap.set(k, v);
        },
        remove: async (keys: string | string[]) => {
          const arr = Array.isArray(keys) ? keys : [keys];
          for (const k of arr) localMap.delete(k);
        },
      },
      session: {
        remove: async (keys: string | string[]) => {
          const arr = Array.isArray(keys) ? keys : [keys];
          for (const k of arr) sessionMap.delete(k);
        },
      },
    },
  };
  return { localMap, sessionMap };
}

function createBridge(
  execImpl: (
    toolName: string,
    args: Record<string, unknown>
  ) => Promise<Omit<ToolResultPayload, "callId" | "toolName">> = async (toolName) => ({
    success: true,
    observed: `ran:${toolName}`,
    untrusted: true,
  })
): BrowserBridge {
  return {
    getAllUrlsGranted: async () => true,
    requestAllUrlsPermission: async () => true,
    listTabs: async () => [{ tabId: 1, windowId: 1, title: "Example", url: "https://example.com", active: true }],
    openTab: async (url) => ({ tabId: 2, windowId: 1, title: url, url, active: true }),
    switchTab: async () => {},
    closeTab: async () => {},
    executeOnActiveTab: execImpl,
    captureActivePageContext: async () => null,
  };
}

/**
 * Deterministic event-driven waiter: resolves synchronously when notified by
 * client state updates or server frame callbacks (no timer polling or sleeps).
 */
class SignalHub {
  private waiters = new Set<() => void>();

  notify = () => {
    for (const check of Array.from(this.waiters)) {
      check();
    }
  };

  waitFor(predicate: () => boolean): Promise<void> {
    if (predicate()) return Promise.resolve();
    return new Promise<void>((resolve) => {
      const check = () => {
        if (predicate()) {
          this.waiters.delete(check);
          resolve();
        }
      };
      this.waiters.add(check);
    });
  }
}

describe("CompanionClient B1/B2 hardening & manifest constraints", () => {
  let storageBacked: { localMap: Map<string, unknown>; sessionMap: Map<string, unknown> };

  beforeEach(() => {
    vi.stubGlobal("WebSocket", { OPEN: 1, CLOSED: 3 });
    storageBacked = createMemoryChromeStorage();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("pairs cleanly, survives 20 consecutive reconnect resume handshakes with counter reset, and persists pairing in chrome.storage.local", async () => {
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    server.onResumeCompleted = () => hub.notify();
    const client = new CompanionClient(createBridge(), {
      heartbeatIntervalMs: 0,
      heartbeatTimeoutMs: 0,
      webSocketFactory: server.attachSocket,
    });
    client.subscribe(() => hub.notify());

    await client.pair({ host: "127.0.0.1", port: 18790, code: "12345678", deviceName: "Test Kiwi" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");

    const stored = storageBacked.localMap.get("nemo_companion_meta_v2") as { pairingSecretB64?: string } | undefined;
    expect(stored?.pairingSecretB64).toBeTruthy();

    for (let i = 0; i < 20; i++) {
      await client.connectExisting();
      await hub.waitFor(() => server.resumeCount === i + 1 && client.getSnapshot().connectionState === "connected");
    }
    expect(server.resumeCount).toBe(20);

    await client.forgetDevice();
    expect(storageBacked.localMap.has("nemo_companion_meta_v2")).toBe(false);
    expect(client.getSnapshot().deviceId).toBeNull();
  });

  it("rejects tampered server resume proof and transitions to needs_repair", async () => {
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    const client = new CompanionClient(createBridge(), {
      heartbeatIntervalMs: 0,
      heartbeatTimeoutMs: 0,
      webSocketFactory: server.attachSocket,
    });
    client.subscribe(() => hub.notify());

    await client.pair({ host: "127.0.0.1", port: 18790, code: "87654321" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");

    server.tamperServerProof = true;
    await client.connectExisting();
    await hub.waitFor(() => client.getSnapshot().connectionState === "needs_repair");
    expect(client.getSnapshot().lastError).toContain("Server resume proof verification failed");
  });

  it("heartbeat timeout triggers reconnect without manual interaction and deduplicates completed tool calls on tool.query", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"] });
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    let execCount = 0;
    const client = new CompanionClient(
      createBridge(async (toolName) => {
        execCount += 1;
        hub.notify();
        return { success: true, observed: `executed-${toolName}-${execCount}`, untrusted: true };
      }),
      {
        heartbeatIntervalMs: 60,
        heartbeatTimeoutMs: 40,
        webSocketFactory: server.attachSocket,
      }
    );
    let seenReconnecting = false;
    client.subscribe((snap) => {
      if (snap.connectionState === "reconnecting") seenReconnecting = true;
      hub.notify();
    });
    server.onResumeCompleted = () => hub.notify();

    let heartbeatFrames = 0;
    const resultsFromClient: ToolResultPayload[] = [];
    server.onDecryptedClientFrame = (_ws, inner) => {
      if (inner.type === "tool.result") {
        resultsFromClient.push(inner.payload as unknown as ToolResultPayload);
      }
      if (inner.type === "session.status") {
        heartbeatFrames += 1;
      }
      hub.notify();
      // Deliberately do NOT reply to heartbeat session.status so heartbeat timeout fires on timer advance.
    };

    await client.pair({ host: "127.0.0.1", port: 18790, code: "11223344" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");
    const firstSocket = server.currentSocket;

    // 1. Send tool.request -> executes once and returns original non-replay result
    await server.sendEncryptedToolRequest("call-dedupe-1", "inspect_webpage", {});
    await hub.waitFor(
      () =>
        execCount === 1 &&
        resultsFromClient.some(
          (r) =>
            r.callId === "call-dedupe-1" &&
            r.observed === "executed-inspect_webpage-1" &&
            !r.replay
        )
    );

    // 2. Advance 60ms heartbeat interval -> wait for session.status frame & armHeartbeatTimeout microtask
    const priorHeartbeats = heartbeatFrames;
    await vi.advanceTimersByTimeAsync(60);
    await hub.waitFor(() => heartbeatFrames > priorHeartbeats);
    await Promise.resolve();

    // Advance 40ms heartbeat timeout + 1ms to trigger 0ms attempt-1 reconnect timer -> wait until NEW resumed session is connected
    await vi.advanceTimersByTimeAsync(40);
    await vi.advanceTimersByTimeAsync(1);
    await hub.waitFor(
      () =>
        seenReconnecting &&
        server.resumeCount >= 1 &&
        server.currentSocket !== firstSocket &&
        client.getSnapshot().connectionState === "connected"
    );

    // 3. Query completed callId on NEW resumed socket -> returns cached result marked replay: true, execCount stays 1
    await server.sendEncryptedToolQuery("call-dedupe-1", server.currentSocket);
    await hub.waitFor(() => resultsFromClient.filter((r) => r.callId === "call-dedupe-1").length === 2);

    const matching = resultsFromClient.filter((r) => r.callId === "call-dedupe-1");
    expect(matching).toHaveLength(2);
    expect(matching[0].replay).toBe(false);
    expect(matching[1].replay).toBe(true);
    expect(matching[1].status).toBe("completed");
    expect(matching[1].observed).toBe("executed-inspect_webpage-1");
    expect(execCount).toBe(1);

    await client.forgetDevice();
  });

  it("completed call + reconnect + tool.query returns cached result once with replay=true and zero re-execution", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"] });
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    let execCount = 0;
    const client = new CompanionClient(
      createBridge(async (toolName) => {
        execCount += 1;
        hub.notify();
        return { success: true, observed: `cached-${toolName}-${execCount}`, untrusted: true };
      }),
      {
        heartbeatIntervalMs: 0,
        heartbeatTimeoutMs: 0,
        webSocketFactory: server.attachSocket,
      }
    );
    client.subscribe(() => hub.notify());
    server.onResumeCompleted = () => hub.notify();

    const resultsFromClient: ToolResultPayload[] = [];
    server.onDecryptedClientFrame = (_ws, inner) => {
      if (inner.type === "tool.result") {
        resultsFromClient.push(inner.payload as unknown as ToolResultPayload);
      }
      hub.notify();
    };

    await client.pair({ host: "127.0.0.1", port: 18790, code: "22334455" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");

    await server.sendEncryptedToolRequest("call-completed-1", "click_web_element", { selector: "#go" });
    await hub.waitFor(() => resultsFromClient.some((r) => r.callId === "call-completed-1"));
    expect(execCount).toBe(1);

    // Drop socket, advance attempt 1 reconnect delay (0ms), wait for resumed session ready
    const oldSocket = server.currentSocket;
    server.dropCurrentSocket(1006, "Transient drop");
    await hub.waitFor(() => client.getSnapshot().connectionState === "reconnecting");
    await vi.advanceTimersByTimeAsync(1);
    await hub.waitFor(
      () =>
        server.resumeCount === 1 &&
        server.currentSocket !== oldSocket &&
        client.getSnapshot().connectionState === "connected"
    );

    await server.sendEncryptedToolQuery("call-completed-1", server.currentSocket);
    await hub.waitFor(() => resultsFromClient.filter((r) => r.callId === "call-completed-1").length === 2);

    const matching = resultsFromClient.filter((r) => r.callId === "call-completed-1");
    expect(matching).toHaveLength(2);
    expect(matching[1]).toMatchObject({
      callId: "call-completed-1",
      toolName: "click_web_element",
      success: true,
      observed: "cached-click_web_element-1",
      inFlight: false,
      status: "completed",
      replay: true,
    });
    expect(execCount).toBe(1);

    await client.forgetDevice();
  });

  it("in-flight call + reconnect + tool.query returns in_progress status and sends final result once upon completion", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"] });
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    let execCount = 0;
    let resolveInFlight!: (val: Omit<ToolResultPayload, "callId" | "toolName">) => void;
    const inFlightGate = new Promise<Omit<ToolResultPayload, "callId" | "toolName">>((resolve) => {
      resolveInFlight = resolve;
    });

    const client = new CompanionClient(
      createBridge(async () => {
        execCount += 1;
        hub.notify();
        return inFlightGate;
      }),
      {
        heartbeatIntervalMs: 0,
        heartbeatTimeoutMs: 0,
        webSocketFactory: server.attachSocket,
      }
    );
    client.subscribe(() => hub.notify());
    server.onResumeCompleted = () => hub.notify();

    const resultsFromClient: ToolResultPayload[] = [];
    server.onDecryptedClientFrame = (_ws, inner) => {
      if (inner.type === "tool.result") {
        resultsFromClient.push(inner.payload as unknown as ToolResultPayload);
      }
      hub.notify();
    };

    await client.pair({ host: "127.0.0.1", port: 18790, code: "33445566" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");

    // Start in-flight tool call
    await server.sendEncryptedToolRequest("call-inflight-1", "inspect_webpage", {});
    await hub.waitFor(() => execCount === 1);
    expect(resultsFromClient.filter((r) => r.callId === "call-inflight-1")).toHaveLength(0);

    // Drop socket while tool is still running, reconnect cleanly
    const firstSocket = server.currentSocket;
    server.dropCurrentSocket(1006, "Drop mid-flight");
    await hub.waitFor(() => client.getSnapshot().connectionState === "reconnecting");
    await vi.advanceTimersByTimeAsync(1);
    await hub.waitFor(
      () =>
        server.resumeCount === 1 &&
        server.currentSocket !== firstSocket &&
        client.getSnapshot().connectionState === "connected"
    );

    // Query in-flight callId -> returns in_progress status response
    await server.sendEncryptedToolQuery("call-inflight-1", server.currentSocket);
    await hub.waitFor(() => resultsFromClient.some((r) => r.callId === "call-inflight-1" && r.inFlight === true));

    const statusResp = resultsFromClient.find((r) => r.callId === "call-inflight-1")!;
    expect(statusResp).toMatchObject({
      callId: "call-inflight-1",
      toolName: "inspect_webpage",
      success: false,
      failureReason: "IN_FLIGHT",
      inFlight: true,
      status: "in_progress",
      replay: false,
    });

    // Complete tool execution -> delivers final result exactly once on the resumed socket
    resolveInFlight({ success: true, observed: "inflight-complete", untrusted: true });
    await hub.waitFor(() => resultsFromClient.some((r) => r.callId === "call-inflight-1" && r.inFlight === false));

    const finalResults = resultsFromClient.filter(
      (r) => r.callId === "call-inflight-1" && r.inFlight === false
    );
    expect(finalResults).toHaveLength(1);
    expect(finalResults[0]).toMatchObject({
      callId: "call-inflight-1",
      toolName: "inspect_webpage",
      success: true,
      observed: "inflight-complete",
      inFlight: false,
      status: "completed",
      replay: false,
    });
    expect(execCount).toBe(1);

    await client.forgetDevice();
  });

  it("unknown callId on tool.query returns status unknown and does not execute any tool", async () => {
    const hub = new SignalHub();
    const server = new FakeAndroidCompanionServer();
    let execCount = 0;
    const client = new CompanionClient(
      createBridge(async () => {
        execCount += 1;
        return { success: true, observed: "should-not-run", untrusted: true };
      }),
      {
        heartbeatIntervalMs: 0,
        heartbeatTimeoutMs: 0,
        webSocketFactory: server.attachSocket,
      }
    );
    client.subscribe(() => hub.notify());

    const resultsFromClient: ToolResultPayload[] = [];
    server.onDecryptedClientFrame = (_ws, inner) => {
      if (inner.type === "tool.result") {
        resultsFromClient.push(inner.payload as unknown as ToolResultPayload);
      }
      hub.notify();
    };

    await client.pair({ host: "127.0.0.1", port: 18790, code: "44556677" });
    await hub.waitFor(() => client.getSnapshot().connectionState === "connected");

    await server.sendEncryptedToolQuery("call-unknown-999", server.currentSocket);
    await hub.waitFor(() => resultsFromClient.some((r) => r.callId === "call-unknown-999"));

    const resp = resultsFromClient.find((r) => r.callId === "call-unknown-999")!;
    expect(resp).toMatchObject({
      callId: "call-unknown-999",
      success: false,
      failureReason: "CALL_NOT_FOUND",
      inFlight: false,
      status: "unknown",
      replay: false,
    });
    expect(execCount).toBe(0);

    await client.forgetDevice();
  });

  it("manifest.json omits sidePanel permission and side_panel entry for Android browser compatibility", () => {
    const parsed = manifestJson as { permissions?: string[]; side_panel?: unknown };
    expect(parsed.permissions ?? []).not.toContain("sidePanel");
    expect(parsed.side_panel).toBeUndefined();
  });
});
