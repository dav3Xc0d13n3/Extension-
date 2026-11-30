import { describe, expect, it } from "vitest";
import { JSDOM } from "jsdom";
import { clickElementSafely, extractCompactPageContext, fillInputSafely, } from "../src/content/domExtractor";
describe("Content script DOM extractor and safe interactions", () => {
    it("masks password values, caps visible text, detects login, and marks page data untrusted", () => {
        const longParagraph = "Public telemetry summary ".repeat(80);
        const dom = new JSDOM(`
      <html>
        <head><title>Portal Sign In</title></head>
        <body>
          <script>window.__secret = "should-not-appear";</script>
          <h1>Sign In</h1>
          <form>
            <label for="user">Username</label>
            <input id="user" name="username" type="text" value="alice" />
            <label for="pw">Password</label>
            <input id="pw" name="password" type="password" value="SuperSecretPassword123!" />
            <button type="submit">Submit</button>
          </form>
          <p>${longParagraph}</p>
          <a href="https://example.org/docs">Docs</a>
        </body>
      </html>
    `);
        const ctx = extractCompactPageContext(dom.window.document, "https://portal.example/login", 300, 7);
        expect(ctx.untrusted).toBe(true);
        expect(ctx.untrustedNotice).toContain("UNTRUSTED_PAGE_DATA");
        expect(ctx.loginRequiredHeuristic).toBe(true);
        expect(ctx.visibleTextSummary).not.toContain("should-not-appear");
        expect(ctx.snapshot?.truncated).toBe(true);
        expect(ctx.visibleTextSummary.length).toBeLessThanOrEqual(305);
        const pwInput = ctx.inputsJson?.find((i) => i.name === "password");
        expect(pwInput?.isPassword).toBe(true);
        expect(pwInput?.valuePreview).toBe("********");
        expect(JSON.stringify(ctx)).not.toContain("SuperSecretPassword123!");
    });
    it("fills normal inputs without auto-submitting and refuses password inputs", () => {
        const dom = new JSDOM(`
      <form id="f">
        <input id="search" type="text" />
        <input id="pw" type="password" />
      </form>
    `);
        let submitted = false;
        dom.window.document.getElementById("f").addEventListener("submit", () => {
            submitted = true;
        });
        const ok = fillInputSafely(dom.window.document, "https://example.com", "android agent", "#search");
        expect(ok.success).toBe(true);
        expect(dom.window.document.getElementById("search").value).toBe("android agent");
        expect(submitted).toBe(false);
        const blocked = fillInputSafely(dom.window.document, "https://example.com", "secret", "#pw");
        expect(blocked.success).toBe(false);
        expect(blocked.failureReason).toBe("PASSWORD_FIELD_PROTECTED");
        expect(blocked.requiresUserManualAction).toBe(true);
    });
    it("pauses when CAPTCHA is detected on the page", () => {
        const dom = new JSDOM(`
      <div class="g-recaptcha" data-sitekey="abc"></div>
      <button id="go">Continue</button>
    `);
        const res = clickElementSafely(dom.window.document, "#go");
        expect(res.success).toBe(false);
        expect(res.failureReason).toBe("CAPTCHA_DETECTED");
        expect(res.requiresUserManualAction).toBe(true);
    });
});
