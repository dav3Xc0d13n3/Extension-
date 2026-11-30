import { describe, expect, it } from "vitest";
import { isValidProtocolFrame, parsePairingQrPayload } from "../src/shared/protocol";
describe("Companion protocol v1 parser and validation", () => {
    it("parses valid nemo://pair QR payloads and rejects malformed inputs", () => {
        const parsed = parsePairingQrPayload("nemo://pair?v=1&host=127.0.0.1&port=18790&code=01234567&exp=1700000120000");
        expect(parsed).toEqual({
            host: "127.0.0.1",
            port: 18790,
            code: "01234567",
            expiresAt: 1700000120000,
        });
        expect(parsePairingQrPayload("https://evil.com/pair?code=12345678")).toBeNull();
        expect(parsePairingQrPayload("nemo://pair?host=127.0.0.1&port=18790&code=123")).toBeNull();
    });
    it("enforces protocolVersion === 1", () => {
        expect(isValidProtocolFrame({ protocolVersion: 1, type: "hello", timestampMs: 1 })).toBe(true);
        expect(isValidProtocolFrame({ protocolVersion: 2, type: "hello", timestampMs: 1 })).toBe(false);
        expect(isValidProtocolFrame({ protocolVersion: 1 })).toBe(false);
    });
});
