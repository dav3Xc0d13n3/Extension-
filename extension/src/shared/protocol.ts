export const PROTOCOL_VERSION = 1;

export type CompanionScope =
  | "read_page_context"
  | "navigate"
  | "interact"
  | "manage_tabs"
  | "run_tasks"
  | "view_history";

export const ALL_COMPANION_SCOPES: CompanionScope[] = [
  "read_page_context",
  "navigate",
  "interact",
  "manage_tabs",
  "run_tasks",
  "view_history",
];

export interface WireFrame {
  protocolVersion: number;
  type: string;
  requestId?: string;
  timestampMs: number;
  deviceId?: string;
  counter?: number;
  iv?: string;
  ciphertext?: string;
  payload?: Record<string, unknown>;
}

export interface HelloPayload {
  clientName?: string;
  clientVersion?: string;
  serverName?: string;
  pairedDeviceId?: string | null;
  authenticated?: boolean;
  challengeNonce?: string;
  supportedScopes?: string[];
  grantedScopes?: string[];
}

export interface PairRequestPayload {
  pairingCode: string;
  deviceName: string;
  clientPublicKeySpki: string;
  clientNonce: string;
  requestedScopes: string[];
}

export interface PairResponsePayload {
  paired: boolean;
  deviceId: string;
  deviceName: string;
  serverPublicKeySpki: string;
  serverNonce: string;
  keyProof: string;
  grantedScopes: string[];
  expiresAt: number;
}

export interface ResumeHelloPayload {
  deviceId: string;
  clientNonce: string;
}

export interface ResumeChallengePayload {
  serverNonce: string;
  serverProof: string;
}

export interface ResumeConfirmPayload {
  clientProof: string;
}

export interface TaskCreatePayload {
  goal: string;
  maxRequests?: number;
  maxTokens?: number;
  maxDurationSec?: number;
}

export interface TaskControlPayload {
  action: "pause" | "resume" | "stop" | "list" | "history" | "select";
  taskId?: number;
}

export interface CompanionTaskSummary {
  id: number;
  goal: string;
  status: string;
  phase: string;
  currentStepIndex: number;
  totalSteps: number;
  usedRequests: number;
  maxRequests: number;
  usedTokens: number;
  maxTokens: number;
  elapsedDurationMs: number;
  maxDurationMs: number;
  resultSummary?: string | null;
  errorMessage?: string | null;
  pendingConfirmationPrompt?: string | null;
  updatedAt: number;
}

export interface CompanionStepInfo {
  stepIndex: number;
  title: string;
  status: string;
  toolName?: string | null;
}

export interface CompanionEventInfo {
  eventType: string;
  title: string;
  detail: string;
  timestamp: number;
}

export interface TaskUpdatePayload {
  task?: CompanionTaskSummary | null;
  steps?: CompanionStepInfo[];
  events?: CompanionEventInfo[];
  activeTasks?: CompanionTaskSummary[];
  historyTasks?: CompanionTaskSummary[];
  streamingText?: string | null;
  historyIncluded?: boolean;
  historyDeniedReason?: string | null;
}

export interface WebInputInfo {
  index: number;
  tag: string;
  type: string;
  id: string;
  name: string;
  label: string;
  placeholder: string;
  valuePreview: string;
  isPassword: boolean;
  isDirty: boolean;
  options: string[];
}

export interface WebLinkInfo {
  text: string;
  href: string;
}

export interface WebPageSnapshot {
  url: string;
  title: string;
  visibleTextSummary: string;
  inputs: WebInputInfo[];
  links: WebLinkInfo[];
  loginRequiredHeuristic: boolean;
  captchaDetected: boolean;
  truncated: boolean;
}

export interface WebElementMatch {
  selector: string;
  tag: string;
  type: string;
  text: string;
  id: string;
  name: string;
  isPassword: boolean;
  clickable: boolean;
}

export interface PageContextPayload {
  tabId?: number;
  url: string;
  title: string;
  visibleTextSummary: string;
  inputsJson?: WebInputInfo[];
  linksJson?: WebLinkInfo[];
  snapshot?: WebPageSnapshot;
  captchaDetected: boolean;
  loginRequiredHeuristic: boolean;
  untrusted: true;
  untrustedNotice: string;
}

export interface CompanionTabInfo {
  tabId: number;
  windowId: number;
  title: string;
  url: string;
  active: boolean;
}

export interface ToolRequestPayload {
  callId: string;
  toolName: string;
  args: Record<string, unknown>;
}

export interface ToolQueryPayload {
  callId: string;
}

export interface ToolResultPayload {
  callId: string;
  toolName: string;
  success: boolean;
  failureReason?: string | null;
  observed: string;
  snapshot?: WebPageSnapshot | null;
  matches?: WebElementMatch[];
  tabs?: CompanionTabInfo[];
  requiresUserManualAction?: boolean;
  inFlight?: boolean;
  status?: "completed" | "in_progress" | "unknown";
  replay?: boolean;
  untrusted: true;
}

export interface ConfirmationRequestPayload {
  confirmationId: string;
  taskId?: number;
  prompt: string;
  actionSummary: string;
  riskLevel: string;
  actionKey: string;
}

export interface ConfirmationResponsePayload {
  confirmationId: string;
  taskId?: number;
  approved: boolean;
}

export interface MonitoredSessionSummary {
  id: number;
  name: string;
  url: string;
  status: string;
  healthState: string;
  reconnectAttempts: number;
  maxReconnectAttempts: number;
  lastError?: string | null;
}

export interface SessionStatusPayload {
  action?: string;
  targetUrl?: string;
  tabId?: number;
  confirmed?: boolean;
  connected?: boolean;
  serverBindHost?: string;
  serverPort?: number;
  deviceId?: string | null;
  grantedScopes?: string[];
  expiresAt?: number | null;
  monitoredSessions?: MonitoredSessionSummary[];
  tabs?: CompanionTabInfo[];
  detail?: string | null;
}

export interface ErrorPayload {
  code: string;
  message: string;
  fatal?: boolean;
  requiredScope?: string;
}

export type ConnectionState =
  | "disconnected"
  | "connecting"
  | "pairing"
  | "connected"
  | "reconnecting"
  | "paused"
  | "needs_repair"
  | "error";

export interface SidePanelStateSnapshot {
  connectionState: ConnectionState;
  host: string;
  port: number;
  deviceId: string | null;
  deviceName: string;
  grantedScopes: CompanionScope[];
  expiresAt: number | null;
  connectedSinceMs: number | null;
  reconnectAttempt: number;
  nextRetryDelayMs: number | null;
  maxReconnectAttempts: number;
  lastError: string | null;
  hasAllUrlsPermission: boolean;
  activeTask: CompanionTaskSummary | null;
  steps: CompanionStepInfo[];
  events: CompanionEventInfo[];
  activeTasks: CompanionTaskSummary[];
  historyTasks: CompanionTaskSummary[];
  historyIncluded: boolean;
  historyDeniedReason: string | null;
  pendingConfirmations: ConfirmationRequestPayload[];
  monitoredSessions: MonitoredSessionSummary[];
  tabs: CompanionTabInfo[];
  latestPageContext: PageContextPayload | null;
  uiMode: "sidepanel" | "tab";
  targetTab: CompanionTabInfo | null;
}

export interface ParsedPairingQr {
  host: string;
  port: number;
  code: string;
  expiresAt: number | null;
}

/**
 * Parses `nemo://pair?v=1&host=127.0.0.1&port=18790&code=12345678&exp=...`
 */
export function parsePairingQrPayload(raw: string): ParsedPairingQr | null {
  const trimmed = raw.trim();
  if (!trimmed.startsWith("nemo://pair")) return null;
  try {
    const normalized = trimmed.replace(/^nemo:\/\/pair/, "https://nemo.local/pair");
    const parsed = new URL(normalized);
    const host = parsed.searchParams.get("host")?.trim() || "127.0.0.1";
    const portRaw = Number(parsed.searchParams.get("port") || "18790");
    const code = (parsed.searchParams.get("code") || "").trim();
    const expRaw = parsed.searchParams.get("exp");
    if (!/^\d{8}$/.test(code)) return null;
    if (!Number.isInteger(portRaw) || portRaw < 1 || portRaw > 65535) return null;
    const expiresAt = expRaw && /^\d+$/.test(expRaw) ? Number(expRaw) : null;
    return { host, port: portRaw, code, expiresAt };
  } catch {
    return null;
  }
}

export function isValidProtocolFrame(obj: unknown): obj is WireFrame {
  if (!obj || typeof obj !== "object") return false;
  const f = obj as Partial<WireFrame>;
  return (
    typeof f.protocolVersion === "number" &&
    f.protocolVersion === PROTOCOL_VERSION &&
    typeof f.type === "string" &&
    f.type.length > 0
  );
}
