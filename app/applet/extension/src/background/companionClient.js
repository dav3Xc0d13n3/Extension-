import { buildAad, bytesToBase64, base64ToBytes, computeEcdhSharedSecret, computeKeyProof, constantTimeEqualStrings, decryptAesGcm, deriveSessionKeys, encryptAesGcm, exportPublicKeySpkiB64, generateEcKeyPair, importPeerPublicKeySpkiB64, randomBase64, ReplayCounterGuard, } from "../shared/crypto";
import { ALL_COMPANION_SCOPES, isValidProtocolFrame, PROTOCOL_VERSION, } from "../shared/protocol";
import { computeReconnectDelayMs, DEFAULT_RECONNECT_POLICY } from "../shared/reconnect";
import { clearCompanionMeta, clearSessionSecrets, loadCompanionMeta, loadSessionSecrets, saveCompanionMeta, saveSessionSecrets, } from "../shared/storage";
export class CompanionClient {
    browser;
    ws = null;
    aesKeyBytes = null;
    outboundCounter = 0;
    replayGuard = new ReplayCounterGuard(0);
    reconnectTimer = null;
    manualDisconnect = false;
    pendingPair = null;
    state = {
        connectionState: "disconnected",
        host: "127.0.0.1",
        port: 18790,
        deviceId: null,
        deviceName: "Chrome Companion",
        grantedScopes: [],
        expiresAt: null,
        reconnectAttempt: 0,
        maxReconnectAttempts: DEFAULT_RECONNECT_POLICY.maxAttempts,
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
    };
    listeners = new Set();
    constructor(browser) {
        this.browser = browser;
    }
    subscribe(listener) {
        this.listeners.add(listener);
        return () => this.listeners.delete(listener);
    }
    getSnapshot() {
        return { ...this.state };
    }
    emit() {
        const snap = this.getSnapshot();
        for (const l of this.listeners) {
            l(snap);
        }
    }
    async initializeFromStorage() {
        const hasPerms = await this.browser.getAllUrlsGranted();
        const meta = await loadCompanionMeta();
        const secrets = await loadSessionSecrets();
        const tabs = await this.browser.listTabs().catch(() => []);
        this.state = {
            ...this.state,
            hasAllUrlsPermission: hasPerms,
            tabs,
        };
        if (meta && secrets && secrets.deviceId === meta.deviceId) {
            if (Date.now() > meta.expiresAt) {
                await this.clearStoredCredentials("Paired session expired (24h TTL). Pair again on Android.");
                return;
            }
            this.aesKeyBytes = base64ToBytes(secrets.aesKeyB64);
            this.outboundCounter = secrets.outboundCounter;
            this.replayGuard = new ReplayCounterGuard(secrets.lastInboundCounter);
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
        }
        else {
            this.emit();
        }
    }
    async refreshPermissionsAndTabs() {
        const hasPerms = await this.browser.getAllUrlsGranted();
        const tabs = await this.browser.listTabs().catch(() => []);
        this.state = { ...this.state, hasAllUrlsPermission: hasPerms, tabs };
        this.emit();
    }
    async pair(params) {
        const cleanHost = params.host.trim() || "127.0.0.1";
        const cleanCode = params.code.trim();
        if (!/^\d{8}$/.test(cleanCode)) {
            this.setState({ lastError: "Pairing code must be exactly 8 digits.", connectionState: "error" });
            return;
        }
        this.clearReconnectTimer();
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
        });
        const url = `ws://${cleanHost}:${params.port}`;
        try {
            const socket = new WebSocket(url);
            this.ws = socket;
            socket.onopen = () => {
                const pairPayload = {
                    pairingCode: cleanCode,
                    deviceName,
                    clientPublicKeySpki: clientSpki,
                    clientNonce,
                    requestedScopes: scopes,
                };
                const frame = {
                    protocolVersion: PROTOCOL_VERSION,
                    type: "pair",
                    requestId: crypto.randomUUID(),
                    timestampMs: Date.now(),
                    payload: pairPayload,
                };
                socket.send(JSON.stringify(frame));
            };
            this.attachSocketHandlers(socket);
        }
        catch (err) {
            this.pendingPair = null;
            this.setState({
                connectionState: "error",
                lastError: err instanceof Error ? err.message : "Failed to open WebSocket connection",
            });
        }
    }
    async connectExisting() {
        if (!this.aesKeyBytes || !this.state.deviceId) {
            this.setState({
                connectionState: "disconnected",
                lastError: "Not paired yet. Enter an 8-digit pairing code from Android.",
            });
            return;
        }
        if (this.state.expiresAt && Date.now() > this.state.expiresAt) {
            await this.clearStoredCredentials("Paired session expired. Generate a new code on Android.");
            return;
        }
        this.clearReconnectTimer();
        this.closeSocketOnly();
        this.manualDisconnect = false;
        await this.saveDesiredConnected(true);
        this.setState({
            connectionState: this.state.reconnectAttempt > 0 ? "reconnecting" : "connecting",
            lastError: null,
        });
        const url = `ws://${this.state.host}:${this.state.port}`;
        try {
            const socket = new WebSocket(url);
            this.ws = socket;
            socket.onopen = async () => {
                await this.sendEncrypted("hello", {
                    clientName: this.state.deviceName,
                    clientVersion: "1.0.0",
                });
            };
            this.attachSocketHandlers(socket);
        }
        catch (err) {
            this.scheduleReconnect(err instanceof Error ? err.message : "Connection failed");
        }
    }
    async disconnect() {
        this.manualDisconnect = true;
        this.clearReconnectTimer();
        this.pendingPair = null;
        await this.saveDesiredConnected(false);
        if (this.ws && this.ws.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
            await this.sendEncrypted("session.status", { action: "disconnect" }).catch(() => undefined);
        }
        this.closeSocketOnly();
        this.setState({
            connectionState: "disconnected",
            reconnectAttempt: 0,
            lastError: null,
        });
    }
    async unpairAndClear() {
        await this.disconnect();
        await this.clearStoredCredentials(null);
    }
    async sendHeartbeat() {
        if (this.ws?.readyState !== WebSocket.OPEN || !this.aesKeyBytes || !this.state.deviceId) {
            const meta = await loadCompanionMeta();
            if (meta?.desiredConnected && this.state.connectionState === "reconnecting") {
                await this.connectExisting();
            }
            return;
        }
        await this.sendEncrypted("session.status", { action: "status" });
    }
    async createTask(goal, maxRequests, maxTokens, maxDurationSec) {
        const payload = {
            goal: goal.trim(),
            ...(maxRequests ? { maxRequests } : {}),
            ...(maxTokens ? { maxTokens } : {}),
            ...(maxDurationSec ? { maxDurationSec } : {}),
        };
        await this.sendEncrypted("task.create", payload);
    }
    async controlTask(action, taskId) {
        const payload = { action, ...(taskId ? { taskId } : {}) };
        await this.sendEncrypted("task.control", payload);
    }
    async respondConfirmation(confirmationId, taskId, approved) {
        const payload = { confirmationId, taskId, approved };
        await this.sendEncrypted("confirmation.response", payload);
        this.setState({
            pendingConfirmations: this.state.pendingConfirmations.filter((c) => c.confirmationId !== confirmationId),
        });
    }
    async shareCurrentPageContext() {
        const ctx = await this.browser.captureActivePageContext();
        if (!ctx) {
            this.setState({ lastError: "Unable to read active tab. Click extension icon or grant page access." });
            return null;
        }
        this.setState({ latestPageContext: ctx, lastError: null });
        if (this.ws?.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
            await this.sendEncrypted("page.context", ctx);
        }
        return ctx;
    }
    async manageTabsAction(action, opts) {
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
        }
        else if (action === "switch_tab" && opts?.tabId) {
            await this.browser.switchTab(opts.tabId);
        }
        else if (action === "close_tab" && opts?.tabId) {
            await this.browser.closeTab(opts.tabId);
        }
        const tabs = await this.browser.listTabs();
        this.setState({ tabs, lastError: null });
        if (this.ws?.readyState === WebSocket.OPEN && this.aesKeyBytes && this.state.deviceId) {
            await this.sendEncrypted("session.status", {
                action,
                targetUrl: opts?.url,
                tabId: opts?.tabId,
                confirmed: opts?.confirmed ?? false,
                tabs,
            });
        }
    }
    attachSocketHandlers(socket) {
        socket.onmessage = async (event) => {
            try {
                await this.handleRawWireMessage(String(event.data));
            }
            catch (err) {
                this.setState({
                    lastError: err instanceof Error ? err.message : "Invalid protocol frame",
                });
            }
        };
        socket.onclose = async (ev) => {
            this.ws = null;
            const wasManual = this.manualDisconnect;
            const isFatalAuthClose = ev.code === 4001 || ev.code === 4002 || ev.code === 4003 || ev.code === 4005 || ev.code === 4006;
            if (ev.code === 4001) {
                await this.clearStoredCredentials(ev.reason || "Device revoked or session expired on Android.");
                return;
            }
            if (wasManual || isFatalAuthClose || !this.aesKeyBytes || !this.state.deviceId) {
                this.pendingPair = null;
                this.setState({
                    connectionState: ev.code >= 4000 ? "error" : "disconnected",
                    reconnectAttempt: 0,
                    lastError: ev.reason || this.state.lastError,
                });
                return;
            }
            this.scheduleReconnect(ev.reason || `Connection closed (${ev.code})`);
        };
        socket.onerror = () => {
            // onclose handles transition and backoff cleanly
        };
    }
    async handleRawWireMessage(raw) {
        const parsed = JSON.parse(raw);
        if (!isValidProtocolFrame(parsed)) {
            throw new Error("Unsupported or malformed protocol frame");
        }
        if (parsed.type === "pair") {
            await this.handlePairResponse(parsed);
            return;
        }
        if (parsed.type === "error") {
            const errPayload = (parsed.payload || {});
            this.setState({
                lastError: `${errPayload.code || "ERROR"}: ${errPayload.message || "Unknown server error"}`,
                ...(errPayload.fatal ? { connectionState: "error" } : {}),
            });
            if (errPayload.code === "DEVICE_REVOKED" || errPayload.code === "SESSION_EXPIRED") {
                await this.clearStoredCredentials(errPayload.message);
            }
            return;
        }
        if (parsed.type === "encrypted") {
            await this.handleEncryptedEnvelope(parsed);
            return;
        }
    }
    async handlePairResponse(frame) {
        const pending = this.pendingPair;
        if (!pending)
            return;
        this.pendingPair = null;
        const resp = frame.payload;
        if (!resp?.paired || !resp.deviceId || !resp.serverPublicKeySpki || !resp.serverNonce || !resp.keyProof) {
            this.setState({ connectionState: "error", lastError: "Malformed pair response from Android." });
            return;
        }
        const peerPub = await importPeerPublicKeySpkiB64(resp.serverPublicKeySpki);
        const sharedSecret = await computeEcdhSharedSecret(pending.clientKeyPair.privateKey, peerPub);
        const derived = await deriveSessionKeys(sharedSecret, pending.code, pending.clientNonce, resp.serverNonce);
        const expectedProof = await computeKeyProof(derived.proofKeyBytes, pending.clientSpki, resp.serverPublicKeySpki);
        if (!constantTimeEqualStrings(expectedProof, resp.keyProof)) {
            this.closeSocketOnly();
            this.setState({
                connectionState: "error",
                lastError: "ECDH key confirmation failed! Possible MITM or wrong pairing session.",
            });
            return;
        }
        this.aesKeyBytes = derived.aesKeyBytes;
        this.outboundCounter = 0;
        this.replayGuard = new ReplayCounterGuard(0);
        const granted = (resp.grantedScopes || []).filter((s) => ALL_COMPANION_SCOPES.includes(s));
        const meta = {
            host: pending.host,
            port: pending.port,
            deviceId: resp.deviceId,
            deviceName: resp.deviceName || pending.deviceName,
            grantedScopes: granted,
            expiresAt: resp.expiresAt,
            desiredConnected: true,
        };
        await saveCompanionMeta(meta);
        await saveSessionSecrets({
            deviceId: resp.deviceId,
            aesKeyB64: bytesToBase64(derived.aesKeyBytes),
            outboundCounter: 0,
            lastInboundCounter: 0,
        });
        this.setState({
            connectionState: "connected",
            deviceId: resp.deviceId,
            deviceName: meta.deviceName,
            grantedScopes: granted,
            expiresAt: resp.expiresAt,
            reconnectAttempt: 0,
            lastError: null,
        });
        // Request initial task + session snapshot over encrypted channel
        await this.sendEncrypted("hello", {
            clientName: meta.deviceName,
            clientVersion: "1.0.0",
        });
    }
    async handleEncryptedEnvelope(envelope) {
        if (!this.aesKeyBytes || !this.state.deviceId) {
            throw new Error("Received encrypted envelope without an active session key");
        }
        if (envelope.deviceId !== this.state.deviceId ||
            typeof envelope.counter !== "number" ||
            !envelope.iv ||
            !envelope.ciphertext) {
            throw new Error("Invalid encrypted envelope fields");
        }
        if (!this.replayGuard.accept(envelope.counter)) {
            this.closeSocketOnly();
            throw new Error(`Rejected replayed server message counter ${envelope.counter}`);
        }
        const aad = buildAad(PROTOCOL_VERSION, envelope.deviceId, "s2c", envelope.counter);
        const plainJson = await decryptAesGcm(this.aesKeyBytes, envelope.iv, envelope.ciphertext, aad);
        await saveSessionSecrets({
            deviceId: this.state.deviceId,
            aesKeyB64: bytesToBase64(this.aesKeyBytes),
            outboundCounter: this.outboundCounter,
            lastInboundCounter: this.replayGuard.current(),
        });
        const inner = JSON.parse(plainJson);
        if (!isValidProtocolFrame(inner)) {
            throw new Error("Malformed decrypted protocol frame");
        }
        await this.dispatchDecryptedMessage(inner);
    }
    async dispatchDecryptedMessage(msg) {
        switch (msg.type) {
            case "hello": {
                const p = (msg.payload || {});
                const granted = (p.grantedScopes || this.state.grantedScopes);
                this.setState({
                    connectionState: "connected",
                    grantedScopes: granted,
                    reconnectAttempt: 0,
                    lastError: null,
                });
                await this.updateStoredScopes(granted);
                break;
            }
            case "task.update": {
                const u = (msg.payload || {});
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
                const c = msg.payload;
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
                const s = (msg.payload || {});
                const granted = (s.grantedScopes || this.state.grantedScopes);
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
            case "tool.request": {
                const req = msg.payload;
                if (req?.callId && req?.toolName) {
                    const outcome = await this.browser.executeOnActiveTab(req.toolName, req.args || {});
                    const result = {
                        callId: req.callId,
                        toolName: req.toolName,
                        ...outcome,
                        untrusted: true,
                    };
                    await this.sendEncrypted("tool.result", result, req.callId);
                    const tabs = await this.browser.listTabs().catch(() => this.state.tabs);
                    this.setState({ tabs });
                }
                break;
            }
            case "error": {
                const err = (msg.payload || {});
                this.setState({
                    lastError: `${err.code}: ${err.message}`,
                });
                break;
            }
            default:
                break;
        }
    }
    async sendEncrypted(type, payload, requestId) {
        if (!this.ws || this.ws.readyState !== WebSocket.OPEN || !this.aesKeyBytes || !this.state.deviceId) {
            return false;
        }
        this.outboundCounter += 1;
        const counter = this.outboundCounter;
        const inner = {
            protocolVersion: PROTOCOL_VERSION,
            type,
            requestId: requestId || crypto.randomUUID(),
            timestampMs: Date.now(),
            payload,
        };
        const aad = buildAad(PROTOCOL_VERSION, this.state.deviceId, "c2s", counter);
        const { ivB64, ciphertextB64 } = await encryptAesGcm(this.aesKeyBytes, JSON.stringify(inner), aad);
        const envelope = {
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
        await saveSessionSecrets({
            deviceId: this.state.deviceId,
            aesKeyB64: bytesToBase64(this.aesKeyBytes),
            outboundCounter: this.outboundCounter,
            lastInboundCounter: this.replayGuard.current(),
        });
        return true;
    }
    scheduleReconnect(reason) {
        this.clearReconnectTimer();
        const nextAttempt = this.state.reconnectAttempt + 1;
        const delayMs = computeReconnectDelayMs(nextAttempt, DEFAULT_RECONNECT_POLICY);
        if (delayMs === null) {
            this.setState({
                connectionState: "disconnected",
                reconnectAttempt: 0,
                lastError: `Disconnected after ${DEFAULT_RECONNECT_POLICY.maxAttempts} reconnect attempts (${reason}).`,
            });
            return;
        }
        this.setState({
            connectionState: "reconnecting",
            reconnectAttempt: nextAttempt,
            lastError: `${reason}. Reconnecting (${nextAttempt}/${DEFAULT_RECONNECT_POLICY.maxAttempts}) in ${Math.round(delayMs / 1000)}s...`,
        });
        this.reconnectTimer = setTimeout(() => {
            void this.connectExisting();
        }, delayMs);
    }
    clearReconnectTimer() {
        if (this.reconnectTimer !== null) {
            clearTimeout(this.reconnectTimer);
            this.reconnectTimer = null;
        }
    }
    closeSocketOnly() {
        if (this.ws) {
            try {
                this.ws.onopen = null;
                this.ws.onmessage = null;
                this.ws.onclose = null;
                this.ws.onerror = null;
                this.ws.close(1000, "Client closed");
            }
            catch {
                // ignore
            }
            this.ws = null;
        }
    }
    async saveDesiredConnected(desired) {
        const meta = await loadCompanionMeta();
        if (meta) {
            await saveCompanionMeta({ ...meta, desiredConnected: desired });
        }
    }
    async updateStoredScopes(scopes) {
        const meta = await loadCompanionMeta();
        if (meta) {
            await saveCompanionMeta({ ...meta, grantedScopes: scopes });
        }
    }
    async clearStoredCredentials(reason) {
        this.aesKeyBytes = null;
        this.outboundCounter = 0;
        this.replayGuard = new ReplayCounterGuard(0);
        await clearSessionSecrets();
        await clearCompanionMeta();
        this.setState({
            connectionState: "disconnected",
            deviceId: null,
            grantedScopes: [],
            expiresAt: null,
            reconnectAttempt: 0,
            pendingConfirmations: [],
            lastError: reason,
        });
    }
    setState(partial) {
        this.state = { ...this.state, ...partial };
        this.emit();
    }
}
