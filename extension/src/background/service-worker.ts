import type { CompanionScope, CompanionTabInfo, PageContextPayload, ToolResultPayload } from "../shared/protocol";
import { isTargetablePageUrl, TargetTabTracker } from "../shared/targetTab";
import { BrowserBridge, CompanionClient } from "./companionClient";

const KEEPALIVE_ALARM = "nemo-companion-keepalive";
const hasSidePanelApi =
  typeof chrome !== "undefined" &&
  typeof chrome.sidePanel !== "undefined" &&
  typeof chrome.sidePanel?.setPanelBehavior === "function";

const targetTabTracker = new TargetTabTracker();

function toCompanionTabInfo(t: chrome.tabs.Tab): CompanionTabInfo {
  return {
    tabId: t.id ?? 0,
    windowId: t.windowId ?? 0,
    title: (t.title || "").slice(0, 120),
    url: (t.url || t.pendingUrl || "").slice(0, 260),
    active: Boolean(t.active),
  };
}

async function ensureContentScript(tabId: number): Promise<void> {
  try {
    await chrome.tabs.sendMessage(tabId, { kind: "PING" });
  } catch {
    await chrome.scripting.executeScript({
      target: { tabId },
      files: ["content-script.js"],
    });
  }
}

async function getActiveTab(): Promise<chrome.tabs.Tab | null> {
  const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
  return tabs[0] ?? null;
}

async function getTargetTab(): Promise<chrome.tabs.Tab | null> {
  if (hasSidePanelApi) {
    return getActiveTab();
  }
  const allTabs = await chrome.tabs.query({});
  const selected = targetTabTracker.selectTargetTab(allTabs, false);
  return (selected as chrome.tabs.Tab | null) ?? null;
}

async function openOrFocusFullTabUi(clickedTab?: chrome.tabs.Tab): Promise<void> {
  if (clickedTab) {
    targetTabTracker.recordTabActivated(clickedTab);
  }
  const panelUrl = chrome.runtime.getURL("sidepanel.html");
  const allTabs = await chrome.tabs.query({});
  const existing = allTabs.find(
    (t) =>
      typeof t.id === "number" &&
      typeof t.url === "string" &&
      (t.url === panelUrl || t.url.startsWith(`${panelUrl}#`) || t.url.startsWith(`${panelUrl}?`))
  );

  if (existing?.id !== undefined) {
    await chrome.tabs.update(existing.id, { active: true });
    if (existing.windowId !== undefined && chrome.windows?.update) {
      await chrome.windows.update(existing.windowId, { focused: true }).catch(() => undefined);
    }
    return;
  }

  await chrome.tabs.create({ url: panelUrl, active: true });
}

const chromeBrowserBridge: BrowserBridge = {
  getUiMode(): "sidepanel" | "tab" {
    return hasSidePanelApi ? "sidepanel" : "tab";
  },

  async getTargetTabInfo(): Promise<CompanionTabInfo | null> {
    const tab = await getTargetTab();
    if (!tab?.id || !isTargetablePageUrl(tab.url || tab.pendingUrl)) {
      return null;
    }
    return toCompanionTabInfo(tab);
  },

  async setTargetTab(tabId: number): Promise<void> {
    const tab = await chrome.tabs.get(tabId).catch(() => null);
    if (tab && isTargetablePageUrl(tab.url || tab.pendingUrl)) {
      targetTabTracker.setManualTargetTab(tabId);
    }
  },

  async getAllUrlsGranted(): Promise<boolean> {
    if (!chrome.permissions?.contains) return false;
    return chrome.permissions.contains({ origins: ["<all_urls>"] });
  },

  async requestAllUrlsPermission(): Promise<boolean> {
    if (!chrome.permissions?.request) return false;
    return chrome.permissions.request({ origins: ["<all_urls>"] });
  },

  async listTabs(): Promise<CompanionTabInfo[]> {
    const tabs = await chrome.tabs.query({});
    return tabs
      .filter((t) => typeof t.id === "number")
      .slice(0, 30)
      .map(toCompanionTabInfo);
  },

  async openTab(url: string): Promise<CompanionTabInfo> {
    const normalized = url.startsWith("http://") || url.startsWith("https://") ? url : `https://${url}`;
    const tab = await chrome.tabs.create({ url: normalized, active: true });
    if (!hasSidePanelApi && tab.id !== undefined) {
      targetTabTracker.recordTabActivated({ id: tab.id, url: tab.url || tab.pendingUrl || normalized });
    }
    return {
      tabId: tab.id ?? 0,
      windowId: tab.windowId ?? 0,
      title: tab.title || normalized,
      url: tab.url || normalized,
      active: Boolean(tab.active),
    };
  },

  async switchTab(tabId: number): Promise<void> {
    const updated = await chrome.tabs.update(tabId, { active: true });
    if (!hasSidePanelApi && updated) {
      targetTabTracker.recordTabActivated(updated);
    }
  },

  async closeTab(tabId: number): Promise<void> {
    await chrome.tabs.remove(tabId);
    targetTabTracker.recordTabRemoved(tabId);
  },

  async captureActivePageContext(): Promise<PageContextPayload | null> {
    const tab = await getTargetTab();
    const tabUrl = tab?.url || tab?.pendingUrl;
    if (!tab?.id || !isTargetablePageUrl(tabUrl)) {
      return null;
    }
    try {
      await ensureContentScript(tab.id);
      const resp = (await chrome.tabs.sendMessage(tab.id, {
        kind: "GET_PAGE_CONTEXT",
        maxTextChars: 2500,
        tabId: tab.id,
      })) as { ok?: boolean; pageContext?: PageContextPayload } | undefined;
      return resp?.pageContext ?? null;
    } catch {
      return null;
    }
  },

  async executeOnActiveTab(
    toolName: string,
    args: Record<string, unknown>
  ): Promise<Omit<ToolResultPayload, "callId" | "toolName">> {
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
          const target = await getTargetTab();
          const updated = target?.id
            ? await chrome.tabs.update(target.id, { url, active: hasSidePanelApi })
            : await chrome.tabs.create({ url, active: true });
          if (!hasSidePanelApi && updated?.id !== undefined) {
            targetTabTracker.setManualTargetTab(updated.id);
          }
          return {
            success: true,
            observed: `Navigated tab #${updated.id ?? ""} to ${url}`,
            untrusted: true,
          };
        }

        default:
          break;
      }

      const tab = await getTargetTab();
      const tabUrl = tab?.url || tab?.pendingUrl;
      if (!tab?.id || !isTargetablePageUrl(tabUrl)) {
        return {
          success: false,
          failureReason: "TAB_NOT_ACCESSIBLE",
          observed: hasSidePanelApi
            ? "Active browser tab is restricted (chrome://) or unavailable."
            : "No accessible webpage tab targeted. Open a webpage or pick a target tab in NEMO AI.",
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
        })) as { pageContext?: PageContextPayload } | undefined;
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
          query: args.query as string | undefined,
          selector: args.selector as string | undefined,
        })) as { ok?: boolean; matches?: ToolResultPayload["matches"]; observed?: string } | undefined;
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
          selector: args.selector as string | undefined,
          query: args.query as string | undefined,
        })) as Omit<ToolResultPayload, "callId" | "toolName"> | undefined;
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
          selector: args.selector as string | undefined,
          query: args.query as string | undefined,
        })) as Omit<ToolResultPayload, "callId" | "toolName"> | undefined;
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
          selector: args.selector as string | undefined,
          query: args.query as string | undefined,
        })) as Omit<ToolResultPayload, "callId" | "toolName"> | undefined;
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
        })) as Omit<ToolResultPayload, "callId" | "toolName"> | undefined;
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
    } catch (err) {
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

// Push live state snapshots to open Side Panel / Full-Tab UI pages
client.subscribe((snapshot) => {
  chrome.runtime.sendMessage({ kind: "STATE_UPDATE", snapshot }).catch(() => undefined);
});

if (!hasSidePanelApi && chrome.action?.onClicked) {
  chrome.action.onClicked.addListener((tab) => {
    void openOrFocusFullTabUi(tab);
  });
}

if (chrome.tabs?.onActivated) {
  chrome.tabs.onActivated.addListener((activeInfo) => {
    void (async () => {
      const tab = await chrome.tabs.get(activeInfo.tabId).catch(() => null);
      if (tab) {
        targetTabTracker.recordTabActivated(tab);
      }
      await readyPromise;
      await client.refreshPermissionsAndTabs();
    })();
  });
}

if (chrome.tabs?.onUpdated) {
  chrome.tabs.onUpdated.addListener((_tabId, changeInfo, tab) => {
    if (changeInfo.url || changeInfo.title || changeInfo.status === "complete") {
      targetTabTracker.recordTabUpdated(tab);
      void readyPromise.then(() => client.refreshPermissionsAndTabs());
    }
  });
}

if (chrome.tabs?.onRemoved) {
  chrome.tabs.onRemoved.addListener((tabId) => {
    targetTabTracker.recordTabRemoved(tabId);
    void readyPromise.then(() => client.refreshPermissionsAndTabs());
  });
}

const readyPromise = (async () => {
  if (hasSidePanelApi && chrome.sidePanel?.setPanelBehavior) {
    await chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(() => undefined);
  } else if (chrome.tabs?.query) {
    const initialTabs = await chrome.tabs.query({}).catch(() => []);
    targetTabTracker.selectTargetTab(initialTabs, false);
  }
  await client.initializeFromStorage();
  if (chrome.alarms?.create) {
    chrome.alarms.create(KEEPALIVE_ALARM, { periodInMinutes: 0.5 });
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

export type SidePanelRequest =
  | { kind: "PANEL_GET_STATE" }
  | {
      kind: "PANEL_PAIR";
      host: string;
      port: number;
      code: string;
      deviceName?: string;
      requestedScopes?: CompanionScope[];
    }
  | { kind: "PANEL_RECONNECT" }
  | { kind: "PANEL_DISCONNECT" }
  | { kind: "PANEL_UNPAIR" }
  | { kind: "PANEL_CREATE_TASK"; goal: string; maxRequests?: number; maxTokens?: number; maxDurationSec?: number }
  | { kind: "PANEL_TASK_CONTROL"; action: "pause" | "resume" | "stop" | "list" | "history" | "select"; taskId?: number }
  | { kind: "PANEL_CONFIRMATION_RESPONSE"; confirmationId: string; taskId?: number; approved: boolean }
  | { kind: "PANEL_SHARE_PAGE_CONTEXT" }
  | { kind: "PANEL_TAB_ACTION"; action: "list_tabs" | "open_tab" | "switch_tab" | "close_tab"; url?: string; tabId?: number; confirmed?: boolean }
  | { kind: "PANEL_SELECT_TARGET_TAB"; tabId: number }
  | { kind: "PANEL_REQUEST_ALL_URLS" }
  | { kind: "PANEL_WAKE" };

let lastWakeMs = 0;

chrome.runtime.onMessage.addListener((msg: SidePanelRequest, _sender, sendResponse) => {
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
      case "PANEL_SELECT_TARGET_TAB":
        await client.selectTargetTab(msg.tabId);
        sendResponse({ ok: true, snapshot: client.getSnapshot() });
        break;
      case "PANEL_REQUEST_ALL_URLS":
        await chromeBrowserBridge.requestAllUrlsPermission();
        await client.refreshPermissionsAndTabs();
        sendResponse({ ok: true, snapshot: client.getSnapshot() });
        break;
      case "PANEL_WAKE": {
        const now = Date.now();
        if (now - lastWakeMs >= 1000) {
          lastWakeMs = now;
          await client.wakeAndEnsureConnected();
        }
        sendResponse({ ok: true, snapshot: client.getSnapshot() });
        break;
      }
    }
  })();
  return true;
});
