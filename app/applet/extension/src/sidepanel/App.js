import { jsx as _jsx, jsxs as _jsxs, Fragment as _Fragment } from "react/jsx-runtime";
import { useEffect, useMemo, useState } from "react";
import { ALL_COMPANION_SCOPES, parsePairingQrPayload, } from "../shared/protocol";
const INITIAL_SNAPSHOT = {
    connectionState: "disconnected",
    host: "127.0.0.1",
    port: 18790,
    deviceId: null,
    deviceName: "Chrome Companion",
    grantedScopes: [],
    expiresAt: null,
    reconnectAttempt: 0,
    maxReconnectAttempts: 5,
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
async function sendPanelCommand(msg) {
    if (typeof chrome === "undefined" || !chrome.runtime?.sendMessage)
        return null;
    const res = (await chrome.runtime.sendMessage(msg));
    return res?.snapshot ?? null;
}
export const App = () => {
    const [snap, setSnap] = useState(INITIAL_SNAPSHOT);
    const [view, setView] = useState("agent");
    // Pairing form state
    const [qrInput, setQrInput] = useState("");
    const [host, setHost] = useState("127.0.0.1");
    const [port, setPort] = useState("18790");
    const [code, setCode] = useState("");
    const [deviceName, setDeviceName] = useState("Chrome Companion");
    const [requestedScopes, setRequestedScopes] = useState(ALL_COMPANION_SCOPES);
    // Task creation & tab open inputs
    const [goalInput, setGoalInput] = useState("");
    const [newTabUrl, setNewTabUrl] = useState("https://example.com");
    const [tabPendingClose, setTabPendingClose] = useState(null);
    useEffect(() => {
        void sendPanelCommand({ kind: "PANEL_GET_STATE" }).then((s) => {
            if (s) {
                setSnap(s);
                setHost(s.host);
                setPort(String(s.port));
            }
        });
        if (typeof chrome !== "undefined" && chrome.runtime?.onMessage) {
            const listener = (message) => {
                if (message?.kind === "STATE_UPDATE" && message.snapshot) {
                    setSnap(message.snapshot);
                }
            };
            chrome.runtime.onMessage.addListener(listener);
            return () => chrome.runtime.onMessage.removeListener(listener);
        }
        return undefined;
    }, []);
    const isPaired = Boolean(snap.deviceId);
    const isConnected = snap.connectionState === "connected";
    const expiryLabel = useMemo(() => {
        if (!snap.expiresAt)
            return "None";
        const diffMin = Math.max(0, Math.round((snap.expiresAt - Date.now()) / 60000));
        if (diffMin >= 60)
            return `${Math.floor(diffMin / 60)}h ${diffMin % 60}m left`;
        return `${diffMin}m left`;
    }, [snap.expiresAt]);
    const handleQrPaste = (raw) => {
        setQrInput(raw);
        const parsed = parsePairingQrPayload(raw);
        if (parsed) {
            setHost(parsed.host);
            setPort(String(parsed.port));
            setCode(parsed.code);
        }
    };
    const toggleRequestedScope = (scope) => {
        setRequestedScopes((prev) => prev.includes(scope) ? prev.filter((s) => s !== scope) : [...prev, scope]);
    };
    const handlePair = async (e) => {
        e.preventDefault();
        const s = await sendPanelCommand({
            kind: "PANEL_PAIR",
            host,
            port: Number(port) || 18790,
            code,
            deviceName,
            requestedScopes,
        });
        if (s)
            setSnap(s);
    };
    const handleCreateTask = async (e) => {
        e.preventDefault();
        if (!goalInput.trim())
            return;
        const s = await sendPanelCommand({ kind: "PANEL_CREATE_TASK", goal: goalInput.trim() });
        if (s) {
            setSnap(s);
            setGoalInput("");
        }
    };
    return (_jsxs("div", { className: "app-shell", children: [_jsxs("header", { className: "header-bar", children: [_jsxs("div", { className: "brand-group", children: [_jsx("div", { className: "brand-title", children: "NEMO AI COMPANION" }), _jsx("div", { className: "brand-sub", children: isPaired ? `${snap.host}:${snap.port} • ${expiryLabel}` : "Localhost encrypted bridge" })] }), _jsxs("span", { className: `status-pill status-${snap.connectionState}`, children: [_jsx("span", { className: "status-dot" }), snap.connectionState.toUpperCase()] })] }), isPaired && (_jsxs("div", { className: "row-between card", style: { padding: "8px 10px" }, children: [_jsxs("div", { style: { display: "flex", flexDirection: "column", gap: 2 }, children: [_jsx("span", { style: { fontWeight: 600, fontSize: 12 }, children: snap.deviceName }), _jsxs("span", { className: "muted", children: ["Scopes: ", snap.grantedScopes.length, "/6 \u2022 AES-GCM E2EE"] })] }), _jsxs("div", { className: "row", children: [isConnected ? (_jsx("button", { className: "btn btn-danger", onClick: () => void sendPanelCommand({ kind: "PANEL_DISCONNECT" }).then((s) => s && setSnap(s)), children: "Disconnect" })) : (_jsx("button", { className: "btn btn-primary", onClick: () => void sendPanelCommand({ kind: "PANEL_RECONNECT" }).then((s) => s && setSnap(s)), children: "Connect" })), _jsx("button", { className: "btn", title: "Forget stored session key and return to pairing screen", onClick: () => void sendPanelCommand({ kind: "PANEL_UNPAIR" }).then((s) => s && setSnap(s)), children: "Unpair" })] })] })), snap.lastError && _jsx("div", { className: "banner-error", children: snap.lastError }), snap.pendingConfirmations.map((conf) => (_jsxs("div", { className: "card card-accent", children: [_jsxs("div", { className: "row-between", children: [_jsxs("span", { className: "section-title", style: { color: "var(--warning)" }, children: ["Confirmation Required (", conf.riskLevel, ")"] }), conf.taskId && _jsxs("span", { className: "muted", children: ["Task #", conf.taskId] })] }), _jsx("div", { style: { fontWeight: 600 }, children: conf.prompt }), conf.actionSummary && _jsx("div", { className: "muted", children: conf.actionSummary }), _jsxs("div", { className: "row", children: [_jsx("button", { className: "btn btn-danger", style: { flex: 1 }, onClick: () => void sendPanelCommand({
                                    kind: "PANEL_CONFIRMATION_RESPONSE",
                                    confirmationId: conf.confirmationId,
                                    taskId: conf.taskId,
                                    approved: false,
                                }).then((s) => s && setSnap(s)), children: "Deny" }), _jsx("button", { className: "btn btn-primary", style: { flex: 1 }, onClick: () => void sendPanelCommand({
                                    kind: "PANEL_CONFIRMATION_RESPONSE",
                                    confirmationId: conf.confirmationId,
                                    taskId: conf.taskId,
                                    approved: true,
                                }).then((s) => s && setSnap(s)), children: "Approve" })] })] }, conf.confirmationId))), !isPaired ? (_jsxs("form", { className: "card card-accent", onSubmit: (e) => void handlePair(e), children: [_jsx("div", { className: "section-title", children: "Pair with NEMO AI Android" }), _jsx("div", { className: "banner-info", children: "Your NVIDIA API key never leaves the Android app. Pairing derives a 24h AES-256-GCM key via ECDH P-256 + HKDF." }), _jsxs("label", { className: "field-label", children: ["Paste QR-style Pairing Payload (optional)", _jsx("input", { type: "text", placeholder: "nemo://pair?v=1&host=127.0.0.1&port=18790&code=...", value: qrInput, onChange: (e) => handleQrPaste(e.target.value) })] }), _jsxs("div", { className: "row", children: [_jsxs("label", { className: "field-label", style: { flex: 2 }, children: ["Host", _jsx("input", { type: "text", value: host, onChange: (e) => setHost(e.target.value) })] }), _jsxs("label", { className: "field-label", style: { flex: 1 }, children: ["Port", _jsx("input", { type: "number", value: port, onChange: (e) => setPort(e.target.value) })] })] }), _jsxs("div", { className: "row", children: [_jsxs("label", { className: "field-label", style: { flex: 1 }, children: ["1-Time 8-Digit Code (2 min)", _jsx("input", { type: "text", className: "mono", maxLength: 8, placeholder: "12345678", value: code, onChange: (e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 8)) })] }), _jsxs("label", { className: "field-label", style: { flex: 1 }, children: ["Device Label", _jsx("input", { type: "text", value: deviceName, onChange: (e) => setDeviceName(e.target.value) })] })] }), _jsxs("div", { className: "field-label", children: ["Requested Scopes", _jsx("div", { className: "scope-grid", children: ALL_COMPANION_SCOPES.map((sc) => (_jsx("button", { type: "button", className: `scope-chip ${requestedScopes.includes(sc) ? "active" : ""}`, onClick: () => toggleRequestedScope(sc), children: sc }, sc))) })] }), _jsx("button", { type: "submit", className: "btn btn-primary", disabled: code.length !== 8 || snap.connectionState === "pairing", children: snap.connectionState === "pairing" ? "Exchanging ECDH Keys..." : "Pair & Connect" }), _jsx("div", { className: "muted", children: "Compatibility: Works on same-phone Kiwi Browser (127.0.0.1) or Desktop Chrome via adb port-forward / LAN toggle. Chrome on Android does not support extensions." })] })) : (_jsxs(_Fragment, { children: [_jsx("nav", { className: "nav-tabs", children: ["agent", "history", "tabs", "monitor"].map((t) => (_jsx("button", { className: `nav-tab ${view === t ? "active" : ""}`, onClick: () => {
                                setView(t);
                                if (t === "history") {
                                    void sendPanelCommand({ kind: "PANEL_TASK_CONTROL", action: "history" }).then((s) => s && setSnap(s));
                                }
                                else if (t === "tabs") {
                                    void sendPanelCommand({ kind: "PANEL_TAB_ACTION", action: "list_tabs" }).then((s) => s && setSnap(s));
                                }
                            }, children: t.toUpperCase() }, t))) }), view === "agent" && (_jsxs(_Fragment, { children: [_jsxs("form", { className: "card", onSubmit: (e) => void handleCreateTask(e), children: [_jsxs("div", { className: "row-between", children: [_jsx("span", { className: "section-title", children: "Run AI Task on Android" }), _jsx("button", { type: "button", className: "btn btn-violet", disabled: !snap.grantedScopes.includes("read_page_context"), onClick: () => void sendPanelCommand({ kind: "PANEL_SHARE_PAGE_CONTEXT" }).then((s) => s && setSnap(s)), children: "Share Active Tab" })] }), snap.latestPageContext && (_jsxs("div", { className: "banner-info", children: [_jsxs("div", { style: { fontWeight: 600 }, children: ["Context Attached: ", snap.latestPageContext.title || snap.latestPageContext.url] }), _jsxs("div", { className: "muted", style: { color: "#a5f3fc" }, children: ["Marked untrusted passive data \u2022 ", snap.latestPageContext.inputsJson?.length ?? 0, " inputs", snap.latestPageContext.captchaDetected ? " • CAPTCHA DETECTED (paused)" : ""] })] })), _jsx("textarea", { rows: 3, placeholder: "Tell NEMO AI what to inspect or automate...", value: goalInput, onChange: (e) => setGoalInput(e.target.value) }), _jsx("button", { type: "submit", className: "btn btn-primary", disabled: !isConnected || !goalInput.trim() || !snap.grantedScopes.includes("run_tasks"), children: snap.grantedScopes.includes("run_tasks") ? "Start Agent Task" : "Missing 'run_tasks' Scope" })] }), snap.activeTask ? (_jsxs("div", { className: "card card-accent", children: [_jsxs("div", { className: "row-between", children: [_jsxs("span", { className: "section-title", children: ["Task #", snap.activeTask.id, " \u2022 ", snap.activeTask.status] }), _jsxs("span", { className: "muted", children: ["Phase: ", snap.activeTask.phase] })] }), _jsx("div", { style: { fontWeight: 600 }, children: snap.activeTask.goal }), _jsx("div", { className: "progress-track", children: _jsx("div", { className: "progress-fill", style: {
                                                width: `${Math.min(100, Math.round(((snap.activeTask.currentStepIndex + 1) / Math.max(1, snap.activeTask.totalSteps)) * 100))}%`,
                                            } }) }), _jsxs("div", { className: "row-between muted", children: [_jsxs("span", { children: ["Req: ", snap.activeTask.usedRequests, "/", snap.activeTask.maxRequests] }), _jsxs("span", { children: ["Tok: ", snap.activeTask.usedTokens, "/", snap.activeTask.maxTokens] }), _jsxs("span", { children: [Math.round(snap.activeTask.elapsedDurationMs / 1000), "s"] })] }), snap.activeTask.resultSummary && (_jsx("div", { className: "banner-info", children: snap.activeTask.resultSummary })), snap.activeTask.errorMessage && (_jsx("div", { className: "banner-error", children: snap.activeTask.errorMessage })), _jsxs("div", { className: "row", children: [snap.activeTask.status === "PAUSED" ? (_jsx("button", { className: "btn btn-primary", style: { flex: 1 }, onClick: () => void sendPanelCommand({
                                                    kind: "PANEL_TASK_CONTROL",
                                                    action: "resume",
                                                    taskId: snap.activeTask?.id,
                                                }).then((s) => s && setSnap(s)), children: "Resume" })) : (_jsx("button", { className: "btn", style: { flex: 1 }, onClick: () => void sendPanelCommand({
                                                    kind: "PANEL_TASK_CONTROL",
                                                    action: "pause",
                                                    taskId: snap.activeTask?.id,
                                                }).then((s) => s && setSnap(s)), children: "Pause" })), _jsx("button", { className: "btn btn-danger", style: { flex: 1 }, onClick: () => void sendPanelCommand({
                                                    kind: "PANEL_TASK_CONTROL",
                                                    action: "stop",
                                                    taskId: snap.activeTask?.id,
                                                }).then((s) => s && setSnap(s)), children: "Stop" })] }), snap.steps.length > 0 && (_jsxs("div", { style: { display: "flex", flexDirection: "column", gap: 4 }, children: [_jsx("span", { className: "muted", children: "Plan Steps" }), snap.steps.map((st) => (_jsx("div", { className: "list-item", children: _jsxs("div", { className: "row-between", children: [_jsxs("span", { children: ["#", st.stepIndex + 1, " ", st.title] }), _jsx("span", { className: "muted", children: st.status })] }) }, st.stepIndex)))] })), snap.events.length > 0 && (_jsxs("div", { style: { display: "flex", flexDirection: "column", gap: 4 }, children: [_jsx("span", { className: "muted", children: "Live Log" }), snap.events.slice(-6).reverse().map((ev, idx) => (_jsxs("div", { className: "list-item", children: [_jsx("div", { style: { fontWeight: 600, fontSize: 11.5 }, children: ev.title }), _jsx("div", { className: "muted", children: ev.detail })] }, `${ev.timestamp}-${idx}`)))] }))] })) : (_jsx("div", { className: "card muted", children: "No active task running on Android. Enter a goal above or start one from the Android app." }))] })), view === "history" && (_jsxs("div", { className: "card", children: [_jsxs("div", { className: "row-between", children: [_jsx("span", { className: "section-title", children: "Task History" }), _jsx("button", { className: "btn", onClick: () => void sendPanelCommand({ kind: "PANEL_TASK_CONTROL", action: "history" }).then((s) => s && setSnap(s)), children: "Refresh" })] }), !snap.historyIncluded ? (_jsx("div", { className: "banner-warn", children: snap.historyDeniedReason || "Missing 'view_history' scope on Android." })) : snap.historyTasks.length === 0 ? (_jsx("div", { className: "muted", children: "No completed or failed tasks recorded yet." })) : (snap.historyTasks.map((t) => (_jsxs("div", { className: "list-item", children: [_jsxs("div", { className: "row-between", children: [_jsxs("strong", { children: ["#", t.id, " ", t.status] }), _jsxs("span", { className: "muted", children: [t.usedRequests, " req \u2022 ", t.usedTokens, " tok"] })] }), _jsx("div", { children: t.goal }), t.resultSummary && _jsx("div", { className: "muted", children: t.resultSummary }), t.errorMessage && _jsx("div", { style: { color: "var(--error)", fontSize: 11.5 }, children: t.errorMessage })] }, t.id))))] })), view === "tabs" && (_jsxs("div", { className: "card", children: [_jsxs("div", { className: "row-between", children: [_jsx("span", { className: "section-title", children: "Tab Manager" }), _jsx("button", { className: "btn", onClick: () => void sendPanelCommand({ kind: "PANEL_TAB_ACTION", action: "list_tabs" }).then((s) => s && setSnap(s)), children: "Refresh" })] }), tabPendingClose && (_jsxs("div", { className: "banner-warn", children: [_jsxs("div", { style: { fontWeight: 600 }, children: ["Confirm closing tab #", tabPendingClose.tabId, "?"] }), _jsx("div", { className: "muted", style: { color: "#fde68a" }, children: tabPendingClose.title || tabPendingClose.url }), _jsxs("div", { className: "row", style: { marginTop: 6 }, children: [_jsx("button", { className: "btn", style: { flex: 1 }, onClick: () => setTabPendingClose(null), children: "Cancel" }), _jsx("button", { className: "btn btn-danger", style: { flex: 1 }, onClick: () => {
                                                    const id = tabPendingClose.tabId;
                                                    setTabPendingClose(null);
                                                    void sendPanelCommand({
                                                        kind: "PANEL_TAB_ACTION",
                                                        action: "close_tab",
                                                        tabId: id,
                                                        confirmed: true,
                                                    }).then((s) => s && setSnap(s));
                                                }, children: "Confirm Close" })] })] })), _jsxs("div", { className: "row", children: [_jsx("input", { type: "text", placeholder: "https://...", value: newTabUrl, onChange: (e) => setNewTabUrl(e.target.value) }), _jsx("button", { className: "btn btn-primary", disabled: !snap.grantedScopes.includes("manage_tabs"), onClick: () => void sendPanelCommand({
                                            kind: "PANEL_TAB_ACTION",
                                            action: "open_tab",
                                            url: newTabUrl,
                                        }).then((s) => s && setSnap(s)), children: "Open" })] }), snap.tabs.map((tab) => (_jsxs("div", { className: "list-item", children: [_jsxs("div", { className: "row-between", children: [_jsxs("span", { style: { fontWeight: tab.active ? 700 : 500 }, children: [tab.active ? "● " : "", tab.title || "(Untitled)"] }), _jsxs("span", { className: "muted", children: ["#", tab.tabId] })] }), _jsx("div", { className: "muted", style: { wordBreak: "break-all" }, children: tab.url }), _jsxs("div", { className: "row", children: [_jsx("button", { className: "btn", style: { flex: 1 }, disabled: tab.active || !snap.grantedScopes.includes("manage_tabs"), onClick: () => void sendPanelCommand({
                                                    kind: "PANEL_TAB_ACTION",
                                                    action: "switch_tab",
                                                    tabId: tab.tabId,
                                                }).then((s) => s && setSnap(s)), children: tab.active ? "Active" : "Switch" }), _jsx("button", { className: "btn btn-danger", disabled: !snap.grantedScopes.includes("manage_tabs"), onClick: () => setTabPendingClose(tab), children: "Close" })] })] }, tab.tabId)))] })), view === "monitor" && (_jsxs("div", { className: "card", children: [_jsx("div", { className: "section-title", children: "Session Monitor & Permissions" }), _jsx("div", { className: "list-item", children: _jsxs("div", { className: "row-between", children: [_jsxs("div", { children: [_jsx("div", { style: { fontWeight: 600 }, children: "All-URLs Automation Access" }), _jsx("div", { className: "muted", children: snap.hasAllUrlsPermission
                                                        ? "Granted at runtime for background tabs."
                                                        : "Using least-privilege activeTab only. Grant optional host access if Android drives background tabs." })] }), !snap.hasAllUrlsPermission && (_jsx("button", { className: "btn btn-violet", onClick: () => void sendPanelCommand({ kind: "PANEL_REQUEST_ALL_URLS" }).then((s) => s && setSnap(s)), children: "Grant" }))] }) }), _jsx("div", { className: "section-title", style: { marginTop: 4 }, children: "Granted Scopes (Server-Enforced)" }), _jsx("div", { className: "scope-grid", children: snap.grantedScopes.length === 0 ? (_jsx("span", { className: "muted", children: "No scopes granted." })) : (snap.grantedScopes.map((s) => (_jsx("span", { className: "scope-chip active", children: s }, s)))) }), _jsx("div", { className: "section-title", style: { marginTop: 4 }, children: "Android Monitored Sessions" }), snap.monitoredSessions.length === 0 ? (_jsx("div", { className: "muted", children: "No monitored sessions configured on Android." })) : (snap.monitoredSessions.map((ms) => (_jsxs("div", { className: "list-item", children: [_jsxs("div", { className: "row-between", children: [_jsx("strong", { children: ms.name }), _jsx("span", { className: "muted", children: ms.healthState })] }), _jsx("div", { className: "muted", children: ms.url }), _jsxs("div", { className: "muted", children: ["Status: ", ms.status, " \u2022 Reconnects: ", ms.reconnectAttempts, "/", ms.maxReconnectAttempts] })] }, ms.id))))] }))] }))] }));
};
