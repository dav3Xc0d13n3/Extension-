import { describe, expect, it } from "vitest";
import { computeReconnectDelayMs, DEFAULT_RECONNECT_POLICY } from "../src/shared/reconnect";
describe("Bounded exponential backoff reconnect policy", () => {
    it("scales exponentially within cap and stops cleanly after maxAttempts", () => {
        const d1 = computeReconnectDelayMs(1, DEFAULT_RECONNECT_POLICY, () => 0.5);
        const d2 = computeReconnectDelayMs(2, DEFAULT_RECONNECT_POLICY, () => 0.5);
        const d3 = computeReconnectDelayMs(3, DEFAULT_RECONNECT_POLICY, () => 0.5);
        expect(d1).toBe(1200);
        expect(d2).toBe(2400);
        expect(d3).toBe(4800);
        // Beyond maxAttempts must return null to avoid infinite retry loops
        expect(computeReconnectDelayMs(DEFAULT_RECONNECT_POLICY.maxAttempts + 1)).toBeNull();
        expect(computeReconnectDelayMs(0)).toBeNull();
    });
    it("applies jitter within configured jitterRatio", () => {
        const min = computeReconnectDelayMs(2, DEFAULT_RECONNECT_POLICY, () => 0);
        const max = computeReconnectDelayMs(2, DEFAULT_RECONNECT_POLICY, () => 1);
        expect(min).toBe(1800);
        expect(max).toBe(3000);
    });
});
