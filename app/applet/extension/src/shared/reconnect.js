export const DEFAULT_RECONNECT_POLICY = {
    baseDelayMs: 1200,
    maxDelayMs: 30_000,
    maxAttempts: 5,
    jitterRatio: 0.25,
};
/**
 * Computes capped exponential backoff with symmetric jitter.
 * Never loops indefinitely: once attempt > maxAttempts, returns null so the
 * client transitions cleanly to an explicit "disconnected" state.
 */
export function computeReconnectDelayMs(attempt, policy = DEFAULT_RECONNECT_POLICY, randomFn = Math.random) {
    if (!Number.isInteger(attempt) || attempt < 1 || attempt > policy.maxAttempts) {
        return null;
    }
    const exp = Math.min(policy.maxDelayMs, policy.baseDelayMs * Math.pow(2, attempt - 1));
    const jitterWindow = exp * Math.max(0, Math.min(0.5, policy.jitterRatio));
    const delta = (randomFn() * 2 - 1) * jitterWindow;
    return Math.max(250, Math.round(exp + delta));
}
