export const PROTOCOL_VERSION = 1;
export const ALL_COMPANION_SCOPES = [
    "read_page_context",
    "navigate",
    "interact",
    "manage_tabs",
    "run_tasks",
    "view_history",
];
/**
 * Parses `nemo://pair?v=1&host=127.0.0.1&port=18790&code=12345678&exp=...`
 */
export function parsePairingQrPayload(raw) {
    const trimmed = raw.trim();
    if (!trimmed.startsWith("nemo://pair"))
        return null;
    try {
        const normalized = trimmed.replace(/^nemo:\/\/pair/, "https://nemo.local/pair");
        const parsed = new URL(normalized);
        const host = parsed.searchParams.get("host")?.trim() || "127.0.0.1";
        const portRaw = Number(parsed.searchParams.get("port") || "18790");
        const code = (parsed.searchParams.get("code") || "").trim();
        const expRaw = parsed.searchParams.get("exp");
        if (!/^\d{8}$/.test(code))
            return null;
        if (!Number.isInteger(portRaw) || portRaw < 1 || portRaw > 65535)
            return null;
        const expiresAt = expRaw && /^\d+$/.test(expRaw) ? Number(expRaw) : null;
        return { host, port: portRaw, code, expiresAt };
    }
    catch {
        return null;
    }
}
export function isValidProtocolFrame(obj) {
    if (!obj || typeof obj !== "object")
        return false;
    const f = obj;
    return (typeof f.protocolVersion === "number" &&
        f.protocolVersion === PROTOCOL_VERSION &&
        typeof f.type === "string" &&
        f.type.length > 0);
}
