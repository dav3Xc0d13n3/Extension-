import type { CompanionScope } from "./protocol";

export interface CompanionConfigMetadata {
  host: string;
  port: number;
  deviceId: string;
  deviceName: string;
  pairingSecretB64: string;
  grantedScopes: CompanionScope[];
  expiresAt: number;
  desiredConnected: boolean;
}

const META_STORAGE_KEY = "nemo_companion_meta_v2";
const LEGACY_META_KEY = "nemo_companion_meta_v1";
const LEGACY_SECRET_KEY = "nemo_companion_session_secrets_v1";

/**
 * Long-term pairing secret & pairing metadata are stored in `chrome.storage.local`
 * so Android browser restarts / worker unloads never lose the pairing.
 * Ephemeral per-connection AES keys and counters live strictly in memory per socket.
 */
export async function loadCompanionMeta(): Promise<CompanionConfigMetadata | null> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return null;
  const res = await chrome.storage.local.get([META_STORAGE_KEY, LEGACY_META_KEY]);
  const val = res[META_STORAGE_KEY];
  if (val && typeof val === "object" && typeof (val as CompanionConfigMetadata).pairingSecretB64 === "string") {
    return val as CompanionConfigMetadata;
  }
  return null;
}

export async function saveCompanionMeta(meta: CompanionConfigMetadata): Promise<void> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return;
  await chrome.storage.local.set({ [META_STORAGE_KEY]: meta });
}

export async function clearCompanionMeta(): Promise<void> {
  if (typeof chrome !== "undefined" && chrome.storage?.local) {
    await chrome.storage.local.remove([META_STORAGE_KEY, LEGACY_META_KEY]);
  }
  if (typeof chrome !== "undefined" && chrome.storage?.session) {
    await chrome.storage.session.remove(LEGACY_SECRET_KEY).catch(() => undefined);
  }
}
