import type { CompanionScope } from "./protocol";

export interface CompanionConfigMetadata {
  host: string;
  port: number;
  deviceId: string;
  deviceName: string;
  grantedScopes: CompanionScope[];
  expiresAt: number;
  desiredConnected: boolean;
}

export interface CompanionSessionSecrets {
  deviceId: string;
  aesKeyB64: string;
  outboundCounter: number;
  lastInboundCounter: number;
}

const META_STORAGE_KEY = "nemo_companion_meta_v1";
const SECRET_STORAGE_KEY = "nemo_companion_session_secrets_v1";

export async function loadCompanionMeta(): Promise<CompanionConfigMetadata | null> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return null;
  const res = await chrome.storage.local.get(META_STORAGE_KEY);
  const val = res[META_STORAGE_KEY];
  return val && typeof val === "object" ? (val as CompanionConfigMetadata) : null;
}

export async function saveCompanionMeta(meta: CompanionConfigMetadata): Promise<void> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return;
  await chrome.storage.local.set({ [META_STORAGE_KEY]: meta });
}

export async function clearCompanionMeta(): Promise<void> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return;
  await chrome.storage.local.remove(META_STORAGE_KEY);
}

/**
 * Session encryption keys and replay counters are stored strictly in
 * `chrome.storage.session` (never `localStorage`, never page context).
 */
export async function loadSessionSecrets(): Promise<CompanionSessionSecrets | null> {
  if (typeof chrome === "undefined" || !chrome.storage?.session) return null;
  const res = await chrome.storage.session.get(SECRET_STORAGE_KEY);
  const val = res[SECRET_STORAGE_KEY];
  return val && typeof val === "object" ? (val as CompanionSessionSecrets) : null;
}

export async function saveSessionSecrets(secrets: CompanionSessionSecrets): Promise<void> {
  if (typeof chrome === "undefined" || !chrome.storage?.session) return;
  await chrome.storage.session.set({ [SECRET_STORAGE_KEY]: secrets });
}

export async function clearSessionSecrets(): Promise<void> {
  if (typeof chrome === "undefined" || !chrome.storage?.session) return;
  await chrome.storage.session.remove(SECRET_STORAGE_KEY);
}
