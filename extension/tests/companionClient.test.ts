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
  ToolRequestPayload,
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

  attachSocket = (url: string): WebSocket => {
    const ws = new FakeWebSocket(url, (sock, raw) => {
      void this.handleClientMessage(sock, raw);
    });
    this.activeWs = ws;
    this.sockets.push(ws);
    queueMicrotask(() => ws.openNow());
    return ws as unknown as WebSocket;
  };

  dropCurrentSocket(code = 1006, reason = "Network drop") {
    this.activeWs?.close(code, reason);
  }

  async sendEncryptedToolRequest(callId: string, toolName: string, args: Record<string, unknown>) {
    if (!this.activeWs) throw new Error("No active socket");
    await this.sendEncrypted(this.activeWs, "tool.request", { callId, toolName, args }, callId);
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

  public onDecryptedClientFrame: ((ws: FakeWebSocket, inner: WireFrame) => void) | null = null;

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

async function flushMicrotasks(rounds = 8) {
  for (let i = 0; i < rounds; i++) {
    await Promise.resolve();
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
    const server = new FakeAndroidCompanionServer();
    const client = new CompanionClient(createBridge(), {
      heartbeatIntervalMs: 0,
      heartbeatTimeoutMs: 0,
      webSocketFactory: server.attachSocket,
    });

    await client.pair({ host: "127.0.0.1", port: 18790, code: "12345678", deviceName: "Test Kiwi" });
    await vi.waitFor(() => expect(client.getSnapshot().connectionState).toBe("connected"));

    // Pairing metadata + pairingSecret persisted in chrome.storage.local
    const stored = storageBacked.localMap.get("nemo_companion_meta_v2") as { pairingSecretB64?: string } | undefined;
    expect(stored?.pairingSecretB64).toBeTruthy();

    // Run 20 reconnect cycles using connectExisting() -> B1 resume handshake resets per-socket counters cleanly
    for (let i = 0; i < 20; i++) {
      await client.connectExisting();
      await vi.waitFor(() => expect(server.resumeCount).toBe(i + 1));
      await vi.waitFor(() => expect(client.getSnapshot().connectionState).toBe("connected"));
    }
    expect(server.resumeCount).toBe(20);

    // forgetDevice wipes stored credentials completely
    await client.forgetDevice();
    expect(storageBacked.localMap.has("nemo_companion_meta_v2")).toBe(false);
    expect(client.getSnapshot().deviceId).toBeNull();
  });

  it("rejects tampered server resume proof and transitions to needs_repair", async () => {
    const server = new FakeAndroidCompanionServer();
    const client = new CompanionClient(createBridge(), {
      heartbeatIntervalMs: 0,
      heartbeatTimeoutMs: 0,
      webSocketFactory: server.attachSocket,
    });

    await client.pair({ host: "127.0.0.1", port: 18790, code: "87654321" });
    await vi.waitFor(() => expect(client.getSnapshot().connectionState).toBe("connected"));

    server.tamperServerProof = true;
    await client.connectExisting();
    await vi.waitFor(() => expect(client.getSnapshot().connectionState).toBe("needs_repair"));
    expect(client.getSnapshot().lastError).toContain("Server resume proof verification failed");
  });

  it("heartbeat timeout triggers reconnect without manual interaction and deduplicates in-flight/completed tool calls on tool.query", async () => {
    const server = new FakeAndroidCompanionServer();
    let execCount = 0;
    const client = new CompanionClient(
      createBridge(async (toolName) => {
        execCount += 1;
        return { success: true, observed: `executed-${toolName}-${execCount}`, untrusted: true };
      }),
      {
        heartbeatIntervalMs: 60,
        heartbeatTimeoutMs: 40,
        webSocketFactory: server.attachSocket,
      }
    );

    const resultsFromClient: ToolResultPayload[] = [];
    server.onDecryptedClientFrame = (_ws, inner) => {
      if (inner.type === "tool.result") {
        resultsFromClient.push(inner.payload as unknown as ToolResultPayload);
      }
      // Deliberately do NOT reply to heartbeat session.status so heartbeat timeout fires!
    };

    await client.pair({ host: "127.0.0.1", port: 18790, code: "11223344" });
    await vi.waitFor(() => expect(client.getSnapshot().connectionState).toBe("connected"));

    // Send a tool.request -> executes once and caches result for call-dedupe-1
    await server.sendEncryptedToolRequest("call-dedupe-1", "inspect_webpage", {});
    await vi.waitFor(() => expect(execCount).toBe(1));
    await vi.waitFor(() =>
      expect(resultsFromClient.some((r) => r.callId === "call-dedupe-1" && r.observed === "executed-inspect_webpage-1")).toBe(true)
    );

    // Duplicate tool.query returns cached result WITHOUT re-executing tool!
    const lastSocket = server.sockets.at(-1)!;
    await server.sendEncrypted(
      lastSocket,
      "tool.query",
      { callId: "call-dedupe-1" } satisfies ToolQueryPayload as unknown as Record<string, unknown>,
      "call-dedupe-1"
    );
    await vi.waitFor(() =>
      expect(resultsFromClient.filter((r) => r.callId === "call-dedupe-1").length).toBe(2)
    );
    expect(execCount).toBe(1);

    // Heartbeat (60ms) + unanswered timeout (40ms) -> triggers automatic resume handshake!
    await vi.waitFor(() => expect(server.resumeCount).toBeGreaterThanOrEqual(1), { timeout: 2000 });
    await client.forgetDevice();
  });

  it("manifest.json omits sidePanel permission and side_panel entry for Android browser compatibility", () => {
    const parsed = manifestJson as { permissions?: string[]; side_panel?: unknown };
    expect(parsed.permissions ?? []).not.toContain("sidePanel");
    expect(parsed.side_panel).toBeUndefined();
  });
});
