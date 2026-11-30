import { CompanionClient } from "./companionClient";
const KEEPALIVE_ALARM = "nemo-companion-keepalive";
async function ensureContentScript(tabId) {
    try {
        await chrome.tabs.sendMessage(tabId, { kind: "PING" });
    }
    catch {
        await chrome.scripting.executeScript({
            target: { tabId },
            files: ["content-script.js"],
        });
    }
}
async function getActiveTab() {
    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    return tabs[0] ?? null;
}
const chromeBrowserBridge = {
    async getAllUrlsGranted() {
        if (!chrome.permissions?.contains)
            return false;
        return chrome.permissions.contains({ origins: ["<all_urls>"] });
    },
    async requestAllUrlsPermission() {
        if (!chrome.permissions?.request)
            return false;
        return chrome.permissions.request({ origins: ["<all_urls>"] });
    },
    async listTabs() {
        const tabs = await chrome.tabs.query({});
        return tabs
            .filter((t) => typeof t.id === "number")
            .slice(0, 30)
            .map((t) => ({
            tabId: t.id,
            windowId: t.windowId ?? 0,
            title: (t.title || "").slice(0, 120),
            url: (t.url || "").slice(0, 260),
            active: Boolean(t.active),
        }));
    },
    async openTab(url) {
        const normalized = url.startsWith("http://") || url.startsWith("https://") ? url : `https://${url}`;
        const tab = await chrome.tabs.create({ url: normalized, active: true });
        return {
            tabId: tab.id ?? 0,
            windowId: tab.windowId ?? 0,
            title: tab.title || normalized,
            url: tab.url || normalized,
            active: Boolean(tab.active),
        };
    },
    async switchTab(tabId) {
        await chrome.tabs.update(tabId, { active: true });
    },
    async closeTab(tabId) {
        await chrome.tabs.remove(tabId);
    },
    async captureActivePageContext() {
        const tab = await getActiveTab();
        if (!tab?.id || !tab.url || tab.url.startsWith("chrome://") || tab.url.startsWith("chrome-extension://")) {
            return null;
        }
        try {
            await ensureContentScript(tab.id);
            const resp = (await chrome.tabs.sendMessage(tab.id, {
                kind: "GET_PAGE_CONTEXT",
                maxTextChars: 2500,
                tabId: tab.id,
            }));
            return resp?.pageContext ?? null;
        }
        catch {
            return null;
        }
    },
    async executeOnActiveTab(toolName, args) {
        try {
            switch (toolName) {
                case "list_browser_tabs": {
                    const tabs = await chromeBrowserBridge.listTabs();
                    return {
                        success: true,
                        observed: `Listed ${tabs.length} open browser tab(s).`,
                        tabs,
                        untrusted: true,
                    };
                }
                case "switch_browser_tab": {
                    const tabId = Number(args.tabId);
                    if (!Number.isInteger(tabId) || tabId <= 0) {
                        return { success: false, failureReason: "INVALID_ARGS", observed: "Invalid tabId", untrusted: true };
                    }
                    await chromeBrowserBridge.switchTab(tabId);
                    return { success: true, observed: `Switched focus to tab #${tabId}.`, untrusted: true };
                }
                case "close_browser_tab": {
                    const tabId = Number(args.tabId);
                    if (!Number.isInteger(tabId) || tabId <= 0) {
                        return { success: false, failureReason: "INVALID_ARGS", observed: "Invalid tabId", untrusted: true };
                    }
                    await chromeBrowserBridge.closeTab(tabId);
                    return { success: true, observed: `Closed tab #${tabId} after Android RiskPolicy approval.`, untrusted: true };
                }
                case "navigate_browser": {
                    const rawUrl = String(args.url || "").trim();
                    if (!rawUrl) {
                        return { success: false, failureReason: "INVALID_ARGS", observed: "Missing url", untrusted: true };
                    }
                    const url = rawUrl.startsWith("http://") || rawUrl.startsWith("https://") ? rawUrl : `https://${rawUrl}`;
                    const active = await getActiveTab();
                    const updated = active?.id
                        ? await chrome.tabs.update(active.id, { url, active: true })
                        : await chrome.tabs.create({ url, active: true });
                    return {
                        success: true,
                        observed: `Navigated tab #${updated.id ?? ""} to ${url}`,
                        untrusted: true,
                    };
                }
                default:
                    break;
            }
            const tab = await getActiveTab();
            if (!tab?.id || !tab.url || tab.url.startsWith("chrome://") || tab.url.startsWith("chrome-extension://")) {
                return {
                    success: false,
                    failureReason: "TAB_NOT_ACCESSIBLE",
                    observed: "Active browser tab is restricted (chrome://) or unavailable.",
                    requiresUserManualAction: true,
                    untrusted: true,
                };
            }
            await ensureContentScript(tab.id);
            if (toolName === "inspect_webpage") {
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "GET_PAGE_CONTEXT",
                    maxTextChars: Number(args.maxTextChars || 2500),
                    tabId: tab.id,
                }));
                const ctx = resp?.pageContext;
                if (!ctx) {
                    return {
                        success: false,
                        failureReason: "INSPECT_FAILED",
                        observed: "Failed to read page DOM snapshot.",
                        untrusted: true,
                    };
                }
                return {
                    success: true,
                    observed: `${ctx.untrustedNotice}\nTitle: ${ctx.title}\nURL: ${ctx.url}\nText: ${ctx.visibleTextSummary}`,
                    snapshot: ctx.snapshot,
                    requiresUserManualAction: ctx.captchaDetected || ctx.loginRequiredHeuristic,
                    untrusted: true,
                };
            }
            if (toolName === "find_web_element") {
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "FIND_ELEMENT",
                    query: args.query,
                    selector: args.selector,
                }));
                return {
                    success: Boolean(resp?.ok),
                    observed: resp?.observed || "No matches",
                    matches: resp?.matches || [],
                    untrusted: true,
                };
            }
            if (toolName === "fill_web_input") {
                // Never auto-submit forms from extension content script
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "FILL_INPUT",
                    value: String(args.value || ""),
                    selector: args.selector,
                    query: args.query,
                }));
                return {
                    success: Boolean(resp?.success),
                    failureReason: resp?.failureReason,
                    observed: resp?.observed || "Fill failed",
                    requiresUserManualAction: resp?.requiresUserManualAction,
                    untrusted: true,
                };
            }
            if (toolName === "select_web_option") {
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "SELECT_OPTION",
                    option: String(args.option || ""),
                    selector: args.selector,
                    query: args.query,
                }));
                return {
                    success: Boolean(resp?.success),
                    failureReason: resp?.failureReason,
                    observed: resp?.observed || "Select option failed",
                    untrusted: true,
                };
            }
            if (toolName === "click_web_element") {
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "CLICK_ELEMENT",
                    selector: args.selector,
                    query: args.query,
                }));
                return {
                    success: Boolean(resp?.success),
                    failureReason: resp?.failureReason,
                    observed: resp?.observed || "Click failed",
                    requiresUserManualAction: resp?.requiresUserManualAction,
                    untrusted: true,
                };
            }
            if (toolName === "scroll_web_page") {
                const resp = (await chrome.tabs.sendMessage(tab.id, {
                    kind: "SCROLL_PAGE",
                    direction: String(args.direction || "down"),
                    pixels: Number(args.pixels || 600),
                }));
                return {
                    success: Boolean(resp?.success),
                    observed: resp?.observed || "Scroll completed",
                    untrusted: true,
                };
            }
            return {
                success: false,
                failureReason: "UNSUPPORTED_TOOL",
                observed: `Tool '${toolName}' is not implemented in companion extension.`,
                untrusted: true,
            };
        }
        catch (err) {
            return {
                success: false,
                failureReason: "BROWSER_TOOL_ERROR",
                observed: err instanceof Error ? err.message : "Failed executing browser tool",
                untrusted: true,
            };
        }
    },
};
const client = new CompanionClient(chromeBrowserBridge);
// Push live state snapshots to open Side Panel pages
client.subscribe((snapshot) => {
    chrome.runtime.sendMessage({ kind: "STATE_UPDATE", snapshot }).catch(() => undefined);
});
const readyPromise = (async () => {
    if (chrome.sidePanel?.setPanelBehavior) {
        await chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(() => undefined);
    }
    await client.initializeFromStorage();
    if (chrome.alarms?.create) {
        chrome.alarms.create(KEEPALIVE_ALARM, { periodInMinutes: 1 });
    }
})();
if (chrome.alarms?.onAlarm) {
    chrome.alarms.onAlarm.addListener(async (alarm) => {
        if (alarm.name === KEEPALIVE_ALARM) {
            await readyPromise;
            await client.sendHeartbeat();
        }
    });
}
chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (!msg || typeof msg.kind !== "string" || !msg.kind.startsWith("PANEL_")) {
        return false;
    }
    void (async () => {
        await readyPromise;
        switch (msg.kind) {
            case "PANEL_GET_STATE":
                await client.refreshPermissionsAndTabs();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_PAIR":
                await client.pair(msg);
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_RECONNECT":
                await client.connectExisting();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_DISCONNECT":
                await client.disconnect();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_UNPAIR":
                await client.unpairAndClear();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_CREATE_TASK":
                await client.createTask(msg.goal, msg.maxRequests, msg.maxTokens, msg.maxDurationSec);
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_TASK_CONTROL":
                await client.controlTask(msg.action, msg.taskId);
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_CONFIRMATION_RESPONSE":
                await client.respondConfirmation(msg.confirmationId, msg.taskId, msg.approved);
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_SHARE_PAGE_CONTEXT":
                await client.shareCurrentPageContext();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_TAB_ACTION":
                await client.manageTabsAction(msg.action, {
                    url: msg.url,
                    tabId: msg.tabId,
                    confirmed: msg.confirmed,
                });
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
            case "PANEL_REQUEST_ALL_URLS":
                await chromeBrowserBridge.requestAllUrlsPermission();
                await client.refreshPermissionsAndTabs();
                sendResponse({ ok: true, snapshot: client.getSnapshot() });
                break;
        }
    })();
    return true;
});
