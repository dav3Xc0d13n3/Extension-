import React, { useEffect, useMemo, useState } from "react";
import {
  ALL_COMPANION_SCOPES,
  CompanionScope,
  CompanionTabInfo,
  parsePairingQrPayload,
  SidePanelStateSnapshot,
} from "../shared/protocol";
import { isTargetablePageUrl } from "../shared/targetTab";

type ActiveTabView = "agent" | "history" | "tabs" | "monitor";

const INITIAL_SNAPSHOT: SidePanelStateSnapshot = {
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
  uiMode: typeof chrome !== "undefined" && !chrome.sidePanel ? "tab" : "sidepanel",
  targetTab: null,
};

async function sendPanelCommand(msg: Record<string, unknown>): Promise<SidePanelStateSnapshot | null> {
  if (typeof chrome === "undefined" || !chrome.runtime?.sendMessage) return null;
  const res = (await chrome.runtime.sendMessage(msg)) as
    | { ok?: boolean; snapshot?: SidePanelStateSnapshot }
    | undefined;
  return res?.snapshot ?? null;
}

export const App: React.FC = () => {
  const [snap, setSnap] = useState<SidePanelStateSnapshot>(INITIAL_SNAPSHOT);
  const [view, setView] = useState<ActiveTabView>("agent");

  // Pairing form state
  const [qrInput, setQrInput] = useState("");
  const [host, setHost] = useState("127.0.0.1");
  const [port, setPort] = useState("18790");
  const [code, setCode] = useState("");
  const [deviceName, setDeviceName] = useState("Chrome Companion");
  const [requestedScopes, setRequestedScopes] = useState<CompanionScope[]>(ALL_COMPANION_SCOPES);

  // Task creation & tab open inputs
  const [goalInput, setGoalInput] = useState("");
  const [newTabUrl, setNewTabUrl] = useState("https://example.com");
  const [tabPendingClose, setTabPendingClose] = useState<CompanionTabInfo | null>(null);
  const [showTabPicker, setShowTabPicker] = useState(false);

  useEffect(() => {
    void sendPanelCommand({ kind: "PANEL_GET_STATE" }).then((s) => {
      if (s) {
        setSnap(s);
        setHost(s.host);
        setPort(String(s.port));
      }
    });

    let lastWake = 0;
    const triggerWake = () => {
      const now = Date.now();
      if (now - lastWake < 1200) return;
      lastWake = now;
      void sendPanelCommand({ kind: "PANEL_WAKE" }).then((s) => s && setSnap(s));
    };

    const onVisibility = () => {
      if (document.visibilityState === "visible") triggerWake();
    };
    window.addEventListener("focus", triggerWake);
    document.addEventListener("visibilitychange", onVisibility);

    let removeListener: (() => void) | undefined;
    if (typeof chrome !== "undefined" && chrome.runtime?.onMessage) {
      const listener = (message: { kind?: string; snapshot?: SidePanelStateSnapshot }) => {
        if (message?.kind === "STATE_UPDATE" && message.snapshot) {
          setSnap(message.snapshot);
        }
      };
      chrome.runtime.onMessage.addListener(listener);
      removeListener = () => chrome.runtime.onMessage.removeListener(listener);
    }

    return () => {
      window.removeEventListener("focus", triggerWake);
      document.removeEventListener("visibilitychange", onVisibility);
      removeListener?.();
    };
  }, []);

  const isPaired = Boolean(snap.deviceId);
  const isConnected = snap.connectionState === "connected";
  const isFullTabMode = snap.uiMode === "tab" || (typeof chrome !== "undefined" && !chrome.sidePanel);

  const targetableTabs = useMemo(
    () => snap.tabs.filter((t) => isTargetablePageUrl(t.url)),
    [snap.tabs]
  );

  const expiryLabel = useMemo(() => {
    if (!snap.expiresAt) return "None";
    const diffMin = Math.max(0, Math.round((snap.expiresAt - Date.now()) / 60000));
    if (diffMin >= 60) return `${Math.floor(diffMin / 60)}h ${diffMin % 60}m left`;
    return `${diffMin}m left`;
  }, [snap.expiresAt]);

  const handleQrPaste = (raw: string) => {
    setQrInput(raw);
    const parsed = parsePairingQrPayload(raw);
    if (parsed) {
      setHost(parsed.host);
      setPort(String(parsed.port));
      setCode(parsed.code);
    }
  };

  const toggleRequestedScope = (scope: CompanionScope) => {
    setRequestedScopes((prev) =>
      prev.includes(scope) ? prev.filter((s) => s !== scope) : [...prev, scope]
    );
  };

  const handlePair = async (e: React.FormEvent) => {
    e.preventDefault();
    const s = await sendPanelCommand({
      kind: "PANEL_PAIR",
      host,
      port: Number(port) || 18790,
      code,
      deviceName,
      requestedScopes,
    });
    if (s) setSnap(s);
  };

  const handleCreateTask = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!goalInput.trim()) return;
    const s = await sendPanelCommand({ kind: "PANEL_CREATE_TASK", goal: goalInput.trim() });
    if (s) {
      setSnap(s);
      setGoalInput("");
    }
  };

  const statusLabel = useMemo(() => {
    switch (snap.connectionState) {
      case "connected": {
        if (snap.connectedSinceMs) {
          const t = new Date(snap.connectedSinceMs).toLocaleTimeString([], {
            hour: "2-digit",
            minute: "2-digit",
          });
          return `Connected since ${t}`;
        }
        return "Connected";
      }
      case "reconnecting": {
        const secs = Math.max(0, Math.round((snap.nextRetryDelayMs ?? 0) / 1000));
        return `Reconnecting (#${snap.reconnectAttempt}, ${secs}s)`;
      }
      case "paused":
        return "Browser paused";
      case "needs_repair":
        return "Needs re-pairing";
      case "connecting":
        return "Connecting...";
      case "pairing":
        return "Pairing...";
      case "error":
        return "Error";
      default:
        return "Disconnected";
    }
  }, [snap.connectionState, snap.connectedSinceMs, snap.reconnectAttempt, snap.nextRetryDelayMs]);

  return (
    <div className="app-shell">
      {/* Header + Connection Bar */}
      <header className="header-bar">
        <div className="brand-group">
          <div className="brand-title">NEMO AI COMPANION</div>
          <div className="brand-sub">
            {isPaired ? `${snap.host}:${snap.port} • ${expiryLabel}` : "Localhost encrypted bridge"}
          </div>
        </div>
        <span className={`status-pill status-${snap.connectionState}`}>
          <span className="status-dot" />
          {statusLabel}
        </span>
      </header>

      {/* Connection action strip when paired */}
      {isPaired && (
        <div className="row-between card" style={{ padding: "8px 10px" }}>
          <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
            <span style={{ fontWeight: 600, fontSize: 12 }}>{snap.deviceName}</span>
            <span className="muted">Scopes: {snap.grantedScopes.length}/6 • AES-GCM E2EE</span>
          </div>
          <div className="row">
            {isConnected ? (
              <button
                className="btn btn-danger"
                onClick={() => void sendPanelCommand({ kind: "PANEL_DISCONNECT" }).then((s) => s && setSnap(s))}
              >
                Disconnect
              </button>
            ) : (
              <button
                className="btn btn-primary"
                onClick={() => void sendPanelCommand({ kind: "PANEL_RECONNECT" }).then((s) => s && setSnap(s))}
              >
                Connect
              </button>
            )}
            <button
              className="btn"
              title="Forget stored pairing credentials and return to pairing screen"
              onClick={() => void sendPanelCommand({ kind: "PANEL_UNPAIR" }).then((s) => s && setSnap(s))}
            >
              Forget this device
            </button>
          </div>
        </div>
      )}

      {isPaired && !isConnected && (
        <div className="banner-info">
          Android may pause background browsers after ~10-60s. Bring this browser forward or use Android split-screen during live tasks.
        </div>
      )}

      {isFullTabMode && (
        <div className="card" style={{ padding: "9px 11px" }}>
          <div className="row-between">
            <span className="section-title">Target Tab (Full-Tab Mode)</span>
            <button
              type="button"
              className="btn btn-violet"
              onClick={() => {
                const next = !showTabPicker;
                setShowTabPicker(next);
                if (next) {
                  void sendPanelCommand({ kind: "PANEL_GET_STATE" }).then((s) => s && setSnap(s));
                }
              }}
            >
              {showTabPicker ? "Close Picker" : "Pick Different Tab"}
            </button>
          </div>
          {snap.targetTab ? (
            <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
              <div style={{ fontWeight: 600, fontSize: 12.5 }}>
                {snap.targetTab.title || "(Untitled webpage)"}
              </div>
              <div className="muted mono" style={{ wordBreak: "break-all" }}>
                {snap.targetTab.url}
              </div>
            </div>
          ) : (
            <div className="muted">
              No active non-extension webpage tab selected yet. Open a webpage tab or pick one.
            </div>
          )}

          {showTabPicker && (
            <div style={{ display: "flex", flexDirection: "column", gap: 6, marginTop: 4 }}>
              {targetableTabs.length === 0 ? (
                <div className="muted">No open HTTP/HTTPS webpage tabs available.</div>
              ) : (
                targetableTabs.map((tab) => {
                  const isSelected = snap.targetTab?.tabId === tab.tabId;
                  return (
                    <div key={tab.tabId} className="list-item">
                      <div className="row-between">
                        <span style={{ fontWeight: isSelected ? 700 : 500 }}>
                          {isSelected ? "● " : ""}
                          {tab.title || "(Untitled)"}
                        </span>
                        <button
                          type="button"
                          className={`btn ${isSelected ? "btn-primary" : ""}`}
                          disabled={isSelected}
                          onClick={() => {
                            void sendPanelCommand({
                              kind: "PANEL_SELECT_TARGET_TAB",
                              tabId: tab.tabId,
                            }).then((s) => {
                              if (s) setSnap(s);
                              setShowTabPicker(false);
                            });
                          }}
                        >
                          {isSelected ? "Selected" : "Target"}
                        </button>
                      </div>
                      <div className="muted mono" style={{ wordBreak: "break-all" }}>
                        {tab.url}
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          )}
        </div>
      )}

      {snap.lastError && <div className="banner-error">{snap.lastError}</div>}

      {/* Pending Risky Action Confirmations */}
      {snap.pendingConfirmations.map((conf) => (
        <div key={conf.confirmationId} className="card card-accent">
          <div className="row-between">
            <span className="section-title" style={{ color: "var(--warning)" }}>
              Confirmation Required ({conf.riskLevel})
            </span>
            {conf.taskId && <span className="muted">Task #{conf.taskId}</span>}
          </div>
          <div style={{ fontWeight: 600 }}>{conf.prompt}</div>
          {conf.actionSummary && <div className="muted">{conf.actionSummary}</div>}
          <div className="row">
            <button
              className="btn btn-danger"
              style={{ flex: 1 }}
              onClick={() =>
                void sendPanelCommand({
                  kind: "PANEL_CONFIRMATION_RESPONSE",
                  confirmationId: conf.confirmationId,
                  taskId: conf.taskId,
                  approved: false,
                }).then((s) => s && setSnap(s))
              }
            >
              Deny
            </button>
            <button
              className="btn btn-primary"
              style={{ flex: 1 }}
              onClick={() =>
                void sendPanelCommand({
                  kind: "PANEL_CONFIRMATION_RESPONSE",
                  confirmationId: conf.confirmationId,
                  taskId: conf.taskId,
                  approved: true,
                }).then((s) => s && setSnap(s))
              }
            >
              Approve
            </button>
          </div>
        </div>
      ))}

      {/* If unpaired, show Pairing Screen */}
      {!isPaired ? (
        <form className="card card-accent" onSubmit={(e) => void handlePair(e)}>
          <div className="section-title">Pair with NEMO AI Android</div>
          <div className="banner-info">
            Your NVIDIA API key never leaves the Android app. Pairing derives a 24h AES-256-GCM key via ECDH P-256 + HKDF.
          </div>

          <label className="field-label">
            Paste QR-style Pairing Payload (optional)
            <input
              type="text"
              placeholder="nemo://pair?v=1&host=127.0.0.1&port=18790&code=..."
              value={qrInput}
              onChange={(e) => handleQrPaste(e.target.value)}
            />
          </label>

          <div className="row">
            <label className="field-label" style={{ flex: 2 }}>
              Host
              <input type="text" value={host} onChange={(e) => setHost(e.target.value)} />
            </label>
            <label className="field-label" style={{ flex: 1 }}>
              Port
              <input type="number" value={port} onChange={(e) => setPort(e.target.value)} />
            </label>
          </div>

          <div className="row">
            <label className="field-label" style={{ flex: 1 }}>
              1-Time 8-Digit Code (2 min)
              <input
                type="text"
                className="mono"
                maxLength={8}
                placeholder="12345678"
                value={code}
                onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 8))}
              />
            </label>
            <label className="field-label" style={{ flex: 1 }}>
              Device Label
              <input type="text" value={deviceName} onChange={(e) => setDeviceName(e.target.value)} />
            </label>
          </div>

          <div className="field-label">
            Requested Scopes
            <div className="scope-grid">
              {ALL_COMPANION_SCOPES.map((sc) => (
                <button
                  type="button"
                  key={sc}
                  className={`scope-chip ${requestedScopes.includes(sc) ? "active" : ""}`}
                  onClick={() => toggleRequestedScope(sc)}
                >
                  {sc}
                </button>
              ))}
            </div>
          </div>

          <button
            type="submit"
            className="btn btn-primary"
            disabled={code.length !== 8 || snap.connectionState === "pairing"}
          >
            {snap.connectionState === "pairing" ? "Exchanging ECDH Keys..." : "Pair & Connect"}
          </button>

          <div className="muted">
            Compatibility: Works on same-phone Kiwi Browser (127.0.0.1) or Desktop Chrome via adb port-forward / LAN toggle. Chrome on Android does not support extensions.
          </div>
        </form>
      ) : (
        <>
          {/* Navigation Tabs */}
          <nav className="nav-tabs">
            {(["agent", "history", "tabs", "monitor"] as ActiveTabView[]).map((t) => (
              <button
                key={t}
                className={`nav-tab ${view === t ? "active" : ""}`}
                onClick={() => {
                  setView(t);
                  if (t === "history") {
                    void sendPanelCommand({ kind: "PANEL_TASK_CONTROL", action: "history" }).then((s) => s && setSnap(s));
                  } else if (t === "tabs") {
                    void sendPanelCommand({ kind: "PANEL_TAB_ACTION", action: "list_tabs" }).then((s) => s && setSnap(s));
                  }
                }}
              >
                {t.toUpperCase()}
              </button>
            ))}
          </nav>

          {/* AGENT TAB */}
          {view === "agent" && (
            <>
              <form className="card" onSubmit={(e) => void handleCreateTask(e)}>
                <div className="row-between">
                  <span className="section-title">Run AI Task on Android</span>
                  <button
                    type="button"
                    className="btn btn-violet"
                    disabled={!snap.grantedScopes.includes("read_page_context")}
                    onClick={() => void sendPanelCommand({ kind: "PANEL_SHARE_PAGE_CONTEXT" }).then((s) => s && setSnap(s))}
                  >
                    Share Active Tab
                  </button>
                </div>

                {snap.latestPageContext && (
                  <div className="banner-info">
                    <div style={{ fontWeight: 600 }}>Context Attached: {snap.latestPageContext.title || snap.latestPageContext.url}</div>
                    <div className="muted" style={{ color: "#a5f3fc" }}>
                      Marked untrusted passive data • {snap.latestPageContext.inputsJson?.length ?? 0} inputs
                      {snap.latestPageContext.captchaDetected ? " • CAPTCHA DETECTED (paused)" : ""}
                    </div>
                  </div>
                )}

                <textarea
                  rows={3}
                  placeholder="Tell NEMO AI what to inspect or automate..."
                  value={goalInput}
                  onChange={(e) => setGoalInput(e.target.value)}
                />
                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={!isConnected || !goalInput.trim() || !snap.grantedScopes.includes("run_tasks")}
                >
                  {snap.grantedScopes.includes("run_tasks") ? "Start Agent Task" : "Missing 'run_tasks' Scope"}
                </button>
              </form>

              {snap.activeTask ? (
                <div className="card card-accent">
                  <div className="row-between">
                    <span className="section-title">Task #{snap.activeTask.id} • {snap.activeTask.status}</span>
                    <span className="muted">Phase: {snap.activeTask.phase}</span>
                  </div>
                  <div style={{ fontWeight: 600 }}>{snap.activeTask.goal}</div>

                  <div className="progress-track">
                    <div
                      className="progress-fill"
                      style={{
                        width: `${Math.min(
                          100,
                          Math.round(
                            ((snap.activeTask.currentStepIndex + 1) / Math.max(1, snap.activeTask.totalSteps)) * 100
                          )
                        )}%`,
                      }}
                    />
                  </div>
                  <div className="row-between muted">
                    <span>Req: {snap.activeTask.usedRequests}/{snap.activeTask.maxRequests}</span>
                    <span>Tok: {snap.activeTask.usedTokens}/{snap.activeTask.maxTokens}</span>
                    <span>{Math.round(snap.activeTask.elapsedDurationMs / 1000)}s</span>
                  </div>

                  {snap.activeTask.resultSummary && (
                    <div className="banner-info">{snap.activeTask.resultSummary}</div>
                  )}
                  {snap.activeTask.errorMessage && (
                    <div className="banner-error">{snap.activeTask.errorMessage}</div>
                  )}

                  <div className="row">
                    {snap.activeTask.status === "PAUSED" ? (
                      <button
                        className="btn btn-primary"
                        style={{ flex: 1 }}
                        onClick={() =>
                          void sendPanelCommand({
                            kind: "PANEL_TASK_CONTROL",
                            action: "resume",
                            taskId: snap.activeTask?.id,
                          }).then((s) => s && setSnap(s))
                        }
                      >
                        Resume
                      </button>
                    ) : (
                      <button
                        className="btn"
                        style={{ flex: 1 }}
                        onClick={() =>
                          void sendPanelCommand({
                            kind: "PANEL_TASK_CONTROL",
                            action: "pause",
                            taskId: snap.activeTask?.id,
                          }).then((s) => s && setSnap(s))
                        }
                      >
                        Pause
                      </button>
                    )}
                    <button
                      className="btn btn-danger"
                      style={{ flex: 1 }}
                      onClick={() =>
                        void sendPanelCommand({
                          kind: "PANEL_TASK_CONTROL",
                          action: "stop",
                          taskId: snap.activeTask?.id,
                        }).then((s) => s && setSnap(s))
                      }
                    >
                      Stop
                    </button>
                  </div>

                  {snap.steps.length > 0 && (
                    <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                      <span className="muted">Plan Steps</span>
                      {snap.steps.map((st) => (
                        <div key={st.stepIndex} className="list-item">
                          <div className="row-between">
                            <span>#{st.stepIndex + 1} {st.title}</span>
                            <span className="muted">{st.status}</span>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}

                  {snap.events.length > 0 && (
                    <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                      <span className="muted">Live Log</span>
                      {snap.events.slice(-6).reverse().map((ev, idx) => (
                        <div key={`${ev.timestamp}-${idx}`} className="list-item">
                          <div style={{ fontWeight: 600, fontSize: 11.5 }}>{ev.title}</div>
                          <div className="muted">{ev.detail}</div>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              ) : (
                <div className="card muted">
                  No active task running on Android. Enter a goal above or start one from the Android app.
                </div>
              )}
            </>
          )}

          {/* HISTORY TAB */}
          {view === "history" && (
            <div className="card">
              <div className="row-between">
                <span className="section-title">Task History</span>
                <button
                  className="btn"
                  onClick={() => void sendPanelCommand({ kind: "PANEL_TASK_CONTROL", action: "history" }).then((s) => s && setSnap(s))}
                >
                  Refresh
                </button>
              </div>
              {!snap.historyIncluded ? (
                <div className="banner-warn">{snap.historyDeniedReason || "Missing 'view_history' scope on Android."}</div>
              ) : snap.historyTasks.length === 0 ? (
                <div className="muted">No completed or failed tasks recorded yet.</div>
              ) : (
                snap.historyTasks.map((t) => (
                  <div key={t.id} className="list-item">
                    <div className="row-between">
                      <strong>#{t.id} {t.status}</strong>
                      <span className="muted">{t.usedRequests} req • {t.usedTokens} tok</span>
                    </div>
                    <div>{t.goal}</div>
                    {t.resultSummary && <div className="muted">{t.resultSummary}</div>}
                    {t.errorMessage && <div style={{ color: "var(--error)", fontSize: 11.5 }}>{t.errorMessage}</div>}
                  </div>
                ))
              )}
            </div>
          )}

          {/* TABS MANAGER TAB */}
          {view === "tabs" && (
            <div className="card">
              <div className="row-between">
                <span className="section-title">Tab Manager</span>
                <button
                  className="btn"
                  onClick={() => void sendPanelCommand({ kind: "PANEL_TAB_ACTION", action: "list_tabs" }).then((s) => s && setSnap(s))}
                >
                  Refresh
                </button>
              </div>

              {tabPendingClose && (
                <div className="banner-warn">
                  <div style={{ fontWeight: 600 }}>Confirm closing tab #{tabPendingClose.tabId}?</div>
                  <div className="muted" style={{ color: "#fde68a" }}>{tabPendingClose.title || tabPendingClose.url}</div>
                  <div className="row" style={{ marginTop: 6 }}>
                    <button className="btn" style={{ flex: 1 }} onClick={() => setTabPendingClose(null)}>
                      Cancel
                    </button>
                    <button
                      className="btn btn-danger"
                      style={{ flex: 1 }}
                      onClick={() => {
                        const id = tabPendingClose.tabId;
                        setTabPendingClose(null);
                        void sendPanelCommand({
                          kind: "PANEL_TAB_ACTION",
                          action: "close_tab",
                          tabId: id,
                          confirmed: true,
                        }).then((s) => s && setSnap(s));
                      }}
                    >
                      Confirm Close
                    </button>
                  </div>
                </div>
              )}

              <div className="row">
                <input
                  type="text"
                  placeholder="https://..."
                  value={newTabUrl}
                  onChange={(e) => setNewTabUrl(e.target.value)}
                />
                <button
                  className="btn btn-primary"
                  disabled={!snap.grantedScopes.includes("manage_tabs")}
                  onClick={() =>
                    void sendPanelCommand({
                      kind: "PANEL_TAB_ACTION",
                      action: "open_tab",
                      url: newTabUrl,
                    }).then((s) => s && setSnap(s))
                  }
                >
                  Open
                </button>
              </div>

              {snap.tabs.map((tab) => (
                <div key={tab.tabId} className="list-item">
                  <div className="row-between">
                    <span style={{ fontWeight: tab.active ? 700 : 500 }}>
                      {tab.active ? "● " : ""}
                      {tab.title || "(Untitled)"}
                    </span>
                    <span className="muted">#{tab.tabId}</span>
                  </div>
                  <div className="muted" style={{ wordBreak: "break-all" }}>{tab.url}</div>
                  <div className="row">
                    <button
                      className="btn"
                      style={{ flex: 1 }}
                      disabled={tab.active || !snap.grantedScopes.includes("manage_tabs")}
                      onClick={() =>
                        void sendPanelCommand({
                          kind: "PANEL_TAB_ACTION",
                          action: "switch_tab",
                          tabId: tab.tabId,
                        }).then((s) => s && setSnap(s))
                      }
                    >
                      {tab.active ? "Active" : "Switch"}
                    </button>
                    <button
                      className="btn btn-danger"
                      disabled={!snap.grantedScopes.includes("manage_tabs")}
                      onClick={() => setTabPendingClose(tab)}
                    >
                      Close
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}

          {/* MONITOR & PERMISSIONS TAB */}
          {view === "monitor" && (
            <div className="card">
              <div className="section-title">Session Monitor & Permissions</div>

              <div className="list-item">
                <div className="row-between">
                  <div>
                    <div style={{ fontWeight: 600 }}>All-URLs Automation Access</div>
                    <div className="muted">
                      {snap.hasAllUrlsPermission
                        ? "Granted at runtime for background tabs."
                        : "Using least-privilege activeTab only. Grant optional host access if Android drives background tabs."}
                    </div>
                  </div>
                  {!snap.hasAllUrlsPermission && (
                    <button
                      className="btn btn-violet"
                      onClick={() => void sendPanelCommand({ kind: "PANEL_REQUEST_ALL_URLS" }).then((s) => s && setSnap(s))}
                    >
                      Grant
                    </button>
                  )}
                </div>
              </div>

              <div className="section-title" style={{ marginTop: 4 }}>Granted Scopes (Server-Enforced)</div>
              <div className="scope-grid">
                {snap.grantedScopes.length === 0 ? (
                  <span className="muted">No scopes granted.</span>
                ) : (
                  snap.grantedScopes.map((s) => (
                    <span key={s} className="scope-chip active">
                      {s}
                    </span>
                  ))
                )}
              </div>

              <div className="section-title" style={{ marginTop: 4 }}>Android Monitored Sessions</div>
              {snap.monitoredSessions.length === 0 ? (
                <div className="muted">No monitored sessions configured on Android.</div>
              ) : (
                snap.monitoredSessions.map((ms) => (
                  <div key={ms.id} className="list-item">
                    <div className="row-between">
                      <strong>{ms.name}</strong>
                      <span className="muted">{ms.healthState}</span>
                    </div>
                    <div className="muted">{ms.url}</div>
                    <div className="muted">
                      Status: {ms.status} • Reconnects: {ms.reconnectAttempts}/{ms.maxReconnectAttempts}
                    </div>
                  </div>
                ))
              )}
            </div>
          )}
        </>
      )}
    </div>
  );
};
