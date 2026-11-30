import { describe, expect, it } from "vitest";
import { isTargetablePageUrl, TargetTabCandidate, TargetTabTracker } from "../src/shared/targetTab";

describe("TargetTabTracker and non-extension fallback selection", () => {
  it("ignores chrome-extension:// and browser internal URLs", () => {
    expect(isTargetablePageUrl("https://news.ycombinator.com/")).toBe(true);
    expect(isTargetablePageUrl("http://127.0.0.1:8080/dashboard")).toBe(true);
    expect(isTargetablePageUrl("chrome-extension://abcdefg/sidepanel.html")).toBe(false);
    expect(isTargetablePageUrl("chrome://settings")).toBe(false);
    expect(isTargetablePageUrl("edge://flags")).toBe(false);
    expect(isTargetablePageUrl("about:blank")).toBe(false);
    expect(isTargetablePageUrl("")).toBe(false);
  });

  it("retains the most recently active non-extension tab when switching to full-tab extension UI", () => {
    const tracker = new TargetTabTracker();

    tracker.recordTabActivated({
      id: 11,
      url: "https://example.com/article",
      title: "Example Article",
      active: true,
    });
    // User taps the extension toolbar icon on Android Chromium; sidepanel.html tab activates
    tracker.recordTabActivated({
      id: 99,
      url: "chrome-extension://xyz/sidepanel.html",
      title: "NEMO AI Companion",
      active: true,
    });

    const tabs: TargetTabCandidate[] = [
      { id: 10, url: "https://wikipedia.org", title: "Wikipedia", active: false, lastAccessed: 100 },
      { id: 11, url: "https://example.com/article", title: "Example Article", active: false, lastAccessed: 200 },
      { id: 99, url: "chrome-extension://xyz/sidepanel.html", title: "NEMO AI Companion", active: true, lastAccessed: 300 },
    ];

    const selected = tracker.selectTargetTab(tabs, false);
    expect(selected?.id).toBe(11);
    expect(selected?.url).toBe("https://example.com/article");
  });

  it("tracks URL updates on active tabs and clears target if navigated to extension URL", () => {
    const tracker = new TargetTabTracker();

    tracker.recordTabUpdated({
      id: 21,
      url: "https://github.com/trending",
      active: true,
    });
    expect(tracker.getTrackedTabId()).toBe(21);

    tracker.recordTabUpdated({
      id: 21,
      url: "chrome-extension://xyz/sidepanel.html",
      active: true,
    });
    expect(tracker.getTrackedTabId()).toBeNull();
  });

  it("supports manual tab selection and falls back to most recently accessed non-extension tab if closed", () => {
    const tracker = new TargetTabTracker();
    const tabs: TargetTabCandidate[] = [
      { id: 5, url: "https://older.example.com", title: "Older", active: false, lastAccessed: 1000 },
      { id: 6, url: "https://newer.example.com", title: "Newer", active: false, lastAccessed: 2000 },
      { id: 7, url: "chrome-extension://xyz/sidepanel.html", title: "Extension", active: true, lastAccessed: 3000 },
    ];

    tracker.setManualTargetTab(5);
    expect(tracker.selectTargetTab(tabs, false)?.id).toBe(5);

    // Close manually picked tab -> falls back to most recently accessed non-extension tab (#6)
    tracker.recordTabRemoved(5);
    const remaining = tabs.filter((t) => t.id !== 5);
    expect(tracker.selectTargetTab(remaining, false)?.id).toBe(6);
  });

  it("preserves standard active tab selection when chrome.sidePanel is available", () => {
    const tracker = new TargetTabTracker(10);
    const tabs: TargetTabCandidate[] = [
      { id: 10, url: "https://old.example.com", active: false },
      { id: 20, url: "https://current.example.com", active: true },
    ];

    expect(tracker.selectTargetTab(tabs, true)?.id).toBe(20);
  });
});
