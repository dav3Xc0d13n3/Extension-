export interface BackoffPolicy {
  baseDelayMs: number;
  maxDelayMs: number;
  jitterRatio: number;
}

export const DEFAULT_RECONNECT_POLICY: BackoffPolicy = {
  baseDelayMs: 1000,
  maxDelayMs: 15_000,
  jitterRatio: 0.25,
};

/**
 * Computes capped exponential backoff with symmetric jitter for indefinite retries
 * while pairing remains valid.
 * - Attempt 1 retries immediately (0ms).
 * - Attempt >= 2 backs off exponentially from 1s up to 15s max with +/-25% jitter.
 */
export function computeReconnectDelayMs(
  attempt: number,
  policy: BackoffPolicy = DEFAULT_RECONNECT_POLICY,
  randomFn: () => number = Math.random
): number {
  if (!Number.isInteger(attempt) || attempt < 1) {
    return 0;
  }
  if (attempt === 1) {
    return 0;
  }
  const exp = Math.min(policy.maxDelayMs, policy.baseDelayMs * Math.pow(2, attempt - 2));
  const jitterWindow = exp * Math.max(0, Math.min(0.5, policy.jitterRatio));
  const delta = (randomFn() * 2 - 1) * jitterWindow;
  return Math.max(250, Math.round(exp + delta));
}
