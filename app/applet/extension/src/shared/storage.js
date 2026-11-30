const META_STORAGE_KEY = "nemo_companion_meta_v1";
const SECRET_STORAGE_KEY = "nemo_companion_session_secrets_v1";
export async function loadCompanionMeta() {
    if (typeof chrome === "undefined" || !chrome.storage?.local)
        return null;
    const res = await chrome.storage.local.get(META_STORAGE_KEY);
    const val = res[META_STORAGE_KEY];
    return val && typeof val === "object" ? val : null;
}
export async function saveCompanionMeta(meta) {
    if (typeof chrome === "undefined" || !chrome.storage?.local)
        return;
    await chrome.storage.local.set({ [META_STORAGE_KEY]: meta });
}
export async function clearCompanionMeta() {
    if (typeof chrome === "undefined" || !chrome.storage?.local)
        return;
    await chrome.storage.local.remove(META_STORAGE_KEY);
}
/**
 * Session encryption keys and replay counters are stored strictly in
 * `chrome.storage.session` (never `localStorage`, never page context).
 */
export async function loadSessionSecrets() {
    if (typeof chrome === "undefined" || !chrome.storage?.session)
        return null;
    const res = await chrome.storage.session.get(SECRET_STORAGE_KEY);
    const val = res[SECRET_STORAGE_KEY];
    return val && typeof val === "object" ? val : null;
}
export async function saveSessionSecrets(secrets) {
    if (typeof chrome === "undefined" || !chrome.storage?.session)
        return;
    await chrome.storage.session.set({ [SECRET_STORAGE_KEY]: secrets });
}
export async function clearSessionSecrets() {
    if (typeof chrome === "undefined" || !chrome.storage?.session)
        return;
    await chrome.storage.session.remove(SECRET_STORAGE_KEY);
}
