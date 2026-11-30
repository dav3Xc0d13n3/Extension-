import { clickElementSafely, extractCompactPageContext, fillInputSafely, findElementsInDocument, scrollPageSafely, selectOptionSafely, } from "./domExtractor";
if (typeof window !== "undefined" && !window.__nemoContentScriptInstalled) {
    window.__nemoContentScriptInstalled = true;
    if (typeof chrome !== "undefined" && chrome.runtime?.onMessage) {
        chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
            try {
                switch (message?.kind) {
                    case "PING":
                        sendResponse({ ok: true });
                        return false;
                    case "GET_PAGE_CONTEXT": {
                        const ctx = extractCompactPageContext(document, window.location.href, message.maxTextChars, message.tabId);
                        sendResponse({ ok: true, pageContext: ctx });
                        return false;
                    }
                    case "FIND_ELEMENT": {
                        const matches = findElementsInDocument(document, message.query, message.selector);
                        sendResponse({
                            ok: matches.length > 0,
                            matches,
                            observed: matches.length > 0
                                ? `Found ${matches.length} matching element(s).`
                                : "No matching web elements found.",
                        });
                        return false;
                    }
                    case "FILL_INPUT": {
                        const res = fillInputSafely(document, window.location.href, message.value || "", message.selector, message.query);
                        sendResponse(res);
                        return false;
                    }
                    case "SELECT_OPTION": {
                        const res = selectOptionSafely(document, message.option || "", message.selector, message.query);
                        sendResponse(res);
                        return false;
                    }
                    case "CLICK_ELEMENT": {
                        const res = clickElementSafely(document, message.selector, message.query);
                        sendResponse(res);
                        return false;
                    }
                    case "SCROLL_PAGE": {
                        const res = scrollPageSafely(window, message.direction || "down", message.pixels || 600);
                        sendResponse(res);
                        return false;
                    }
                    default:
                        return false;
                }
            }
            catch (err) {
                sendResponse({
                    success: false,
                    failureReason: "CONTENT_SCRIPT_ERROR",
                    observed: err instanceof Error ? err.message : "Unexpected content script error",
                });
                return false;
            }
        });
    }
}
