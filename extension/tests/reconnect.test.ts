import { describe, expect, it } from "vitest";
import { computeReconnectDelayMs, DEFAULT_RECONNECT_POLICY } from "../src/shared/reconnect";

describe("Infinite exponential backoff reconnect policy", () => {
  it("retries immediately on attempt 1, backs off cleanly up to 15s cap, and never terminates", () => {
    const d1 = computeReconnectDelayMs(1, DEFAULT_RECONNECT_POLICY, () => 0.5);
    const d2 = computeReconnectDelayMs(2, DEFAULT_RECONNECT_POLICY, () => 0.5);
    const d3 = computeReconnectDelayMs(3, DEFAULT_RECONNECT_POLICY, () => 0.5);
    const d4 = computeReconnectDelayMs(4, DEFAULT_RECONNECT_POLICY, () => 0.5);
    const d50 = computeReconnectDelayMs(50, DEFAULT_RECONNECT_POLICY, () => 0.5);
    const d100 = computeReconnectDelayMs(100, DEFAULT_RECONNECT_POLICY, () => 1);
    expect(d1).toBe(0);
    expect(d2).toBe(1000);
    expect(d3).toBe(2000);
    expect(d4).toBe(4000);
    expect(d50).toBe(15000);
    expect(d100).not.toBeNull();
    expect(d100).toBeLessThanOrEqual(18750);
  });

  it("applies jitter within configured jitterRatio", () => {
    const min = computeReconnectDelayMs(3, DEFAULT_RECONNECT_POLICY, () => 0);
    const max = computeReconnectDelayMs(3, DEFAULT_RECONNECT_POLICY, () => 1);
    expect(min).toBe(1500);
    expect(max).toBe(2500);
  });
});
