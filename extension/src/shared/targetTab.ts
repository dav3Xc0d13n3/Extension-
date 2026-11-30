export interface TargetTabCandidate {
  id?: number;
  windowId?: number;
  title?: string;
  url?: string;
  pendingUrl?: string;
  active?: boolean;
  lastAccessed?: number;
}

const RESTRICTED_PREFIXES = [
  "chrome-extension://",
  "moz-extension://",
  "extension://",
  "chrome://",
  "chrome-search://",
  "edge://",
  "devtools://",
  "view-source:",
  "about:",
];

export function isExtensionUrl(url?: string | null): boolean {
  if (!url) return false;
  const lower = url.trim().toLowerCase();
  return (
    lower.startsWith("chrome-extension://") ||
    lower.startsWith("moz-extension://") ||
    lower.startsWith("extension://")
  );
}

export function isTargetablePageUrl(url?: string | null): boolean {
  if (!url) return false;
  const lower = url.trim().toLowerCase();
  if (!lower) return false;
  for (const prefix of RESTRICTED_PREFIXES) {
    if (lower.startsWith(prefix)) {
      return false;
    }
  }
  return lower.startsWith("http://") || lower.startsWith("https://");
}

export class TargetTabTracker {
  private lastNonExtensionTabId: number | null = null;
  private manualTargetTabId: number | null = null;

  constructor(initialTabId: number | null = null) {
    this.lastNonExtensionTabId = initialTabId;
  }

  getTrackedTabId(): number | null {
    return this.manualTargetTabId ?? this.lastNonExtensionTabId;
  }

  setManualTargetTab(tabId: number | null): void {
    this.manualTargetTabId = tabId;
    if (tabId !== null) {
      this.lastNonExtensionTabId = tabId;
    }
  }

  recordTabActivated(tab: TargetTabCandidate | null | undefined): void {
    if (!tab || typeof tab.id !== "number") return;
    const effectiveUrl = tab.url || tab.pendingUrl;
    if (isExtensionUrl(effectiveUrl)) {
      // Never overwrite the target tab with an extension page (e.g. sidepanel.html in tab mode)
      return;
    }
    if (isTargetablePageUrl(effectiveUrl)) {
      this.lastNonExtensionTabId = tab.id;
      this.manualTargetTabId = null;
    }
  }

  recordTabUpdated(tab: TargetTabCandidate | null | undefined): void {
    if (!tab || typeof tab.id !== "number") return;
    const effectiveUrl = tab.url || tab.pendingUrl;
    if (isExtensionUrl(effectiveUrl)) {
      if (this.lastNonExtensionTabId === tab.id) {
        this.lastNonExtensionTabId = null;
      }
      if (this.manualTargetTabId === tab.id) {
        this.manualTargetTabId = null;
      }
      return;
    }
    if (isTargetablePageUrl(effectiveUrl)) {
      if (tab.active || this.lastNonExtensionTabId === null || this.lastNonExtensionTabId === tab.id) {
        this.lastNonExtensionTabId = tab.id;
      }
    }
  }

  recordTabRemoved(tabId: number): void {
    if (this.lastNonExtensionTabId === tabId) {
      this.lastNonExtensionTabId = null;
    }
    if (this.manualTargetTabId === tabId) {
      this.manualTargetTabId = null;
    }
  }

  selectTargetTab(
    tabs: TargetTabCandidate[],
    sidePanelAvailable: boolean
  ): TargetTabCandidate | null {
    if (sidePanelAvailable) {
      return tabs.find((t) => t.active) ?? tabs[0] ?? null;
    }

    // Full-tab fallback mode: prefer manually chosen tab, then most recently active non-extension tab
    const preferredId = this.manualTargetTabId ?? this.lastNonExtensionTabId;
    if (preferredId !== null) {
      const preferred = tabs.find(
        (t) => t.id === preferredId && isTargetablePageUrl(t.url || t.pendingUrl)
      );
      if (preferred) {
        return preferred;
      }
    }

    const candidates = tabs.filter(
      (t) => typeof t.id === "number" && isTargetablePageUrl(t.url || t.pendingUrl)
    );
    if (candidates.length === 0) {
      return null;
    }

    // Prefer an active non-extension tab if one is currently active (e.g. in another window)
    const activeNonExt = candidates.find((t) => t.active);
    if (activeNonExt) {
      this.lastNonExtensionTabId = activeNonExt.id ?? null;
      return activeNonExt;
    }

    // Otherwise fall back to the most recently accessed non-extension tab
    const sorted = [...candidates].sort((a, b) => (b.lastAccessed ?? 0) - (a.lastAccessed ?? 0));
    const best = sorted[0] ?? null;
    if (best?.id !== undefined) {
      this.lastNonExtensionTabId = best.id;
    }
    return best;
  }
}
