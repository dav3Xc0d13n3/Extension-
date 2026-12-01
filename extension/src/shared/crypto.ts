const CURVE_NAME = "P-256";
const HKDF_INFO_AES = new TextEncoder().encode("nemo-ai-companion-aes-gcm-v1");
const HKDF_INFO_PROOF = new TextEncoder().encode("nemo-ai-companion-proof-v1");
const HKDF_INFO_SESSION = new TextEncoder().encode("nemo-session-v1");
const GCM_IV_BYTES = 12;

export function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...slice);
  }
  return btoa(binary);
}

export function base64ToBytes(b64: string): Uint8Array {
  const binary = atob(b64);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

export function randomBytes(length: number): Uint8Array {
  const out = new Uint8Array(length);
  crypto.getRandomValues(out);
  return out;
}

export function randomBase64(length: number): string {
  return bytesToBase64(randomBytes(length));
}

export async function generateEcKeyPair(): Promise<CryptoKeyPair> {
  return crypto.subtle.generateKey(
    { name: "ECDH", namedCurve: CURVE_NAME },
    true,
    ["deriveBits"]
  );
}

export async function exportPublicKeySpkiB64(publicKey: CryptoKey): Promise<string> {
  const raw = await crypto.subtle.exportKey("spki", publicKey);
  return bytesToBase64(new Uint8Array(raw));
}

export async function importPeerPublicKeySpkiB64(spkiB64: string): Promise<CryptoKey> {
  const bytes = base64ToBytes(spkiB64);
  return crypto.subtle.importKey(
    "spki",
    toArrayBuffer(bytes),
    { name: "ECDH", namedCurve: CURVE_NAME },
    false,
    []
  );
}

export async function computeEcdhSharedSecret(
  localPrivateKey: CryptoKey,
  peerPublicKey: CryptoKey
): Promise<Uint8Array> {
  const bits = await crypto.subtle.deriveBits(
    { name: "ECDH", public: peerPublicKey },
    localPrivateKey,
    256
  );
  return new Uint8Array(bits);
}

export async function hkdfSha256(
  ikm: Uint8Array,
  salt: Uint8Array,
  info: Uint8Array,
  lengthBytes: number
): Promise<Uint8Array> {
  const baseKey = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(ikm),
    "HKDF",
    false,
    ["deriveBits"]
  );
  const actualSalt = salt.length > 0 ? salt : new Uint8Array(32);
  const bits = await crypto.subtle.deriveBits(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: toArrayBuffer(actualSalt),
      info: toArrayBuffer(info),
    },
    baseKey,
    lengthBytes * 8
  );
  return new Uint8Array(bits);
}

export interface DerivedPairingKeys {
  aesKeyBytes: Uint8Array;
  proofKeyBytes: Uint8Array;
}

export async function deriveSessionKeys(
  ecdhSharedSecret: Uint8Array,
  pairingCode: string,
  clientNonceB64: string,
  serverNonceB64: string
): Promise<DerivedPairingKeys> {
  const saltInput = new TextEncoder().encode(`${pairingCode}|${clientNonceB64}|${serverNonceB64}`);
  const salt = new Uint8Array(await crypto.subtle.digest("SHA-256", toArrayBuffer(saltInput)));
  const aesKeyBytes = await hkdfSha256(ecdhSharedSecret, salt, HKDF_INFO_AES, 32);
  const proofKeyBytes = await hkdfSha256(ecdhSharedSecret, salt, HKDF_INFO_PROOF, 32);
  return { aesKeyBytes, proofKeyBytes };
}

export async function computeKeyProof(
  proofKeyBytes: Uint8Array,
  clientPublicKeySpki: string,
  serverPublicKeySpki: string
): Promise<string> {
  const hmacKey = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(proofKeyBytes),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const data = new TextEncoder().encode(`pair-confirm|${clientPublicKeySpki}|${serverPublicKeySpki}`);
  const sig = await crypto.subtle.sign("HMAC", hmacKey, toArrayBuffer(data));
  return bytesToBase64(new Uint8Array(sig));
}

export async function derivePerConnectionSessionKey(
  pairingSecretBytes: Uint8Array,
  clientNonceB64: string,
  serverNonceB64: string
): Promise<Uint8Array> {
  const saltInput = new TextEncoder().encode(`resume|${clientNonceB64}|${serverNonceB64}`);
  const salt = new Uint8Array(await crypto.subtle.digest("SHA-256", toArrayBuffer(saltInput)));
  return hkdfSha256(pairingSecretBytes, salt, HKDF_INFO_SESSION, 32);
}

export async function computeResumeProof(
  pairingSecretBytes: Uint8Array,
  roleLabel: "server" | "client",
  deviceId: string,
  clientNonceB64: string,
  serverNonceB64: string
): Promise<string> {
  const hmacKey = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(pairingSecretBytes),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const data = new TextEncoder().encode(
    `resume-proof|${roleLabel}|${deviceId}|${clientNonceB64}|${serverNonceB64}`
  );
  const sig = await crypto.subtle.sign("HMAC", hmacKey, toArrayBuffer(data));
  return bytesToBase64(new Uint8Array(sig));
}

export function constantTimeEqualStrings(a: string, b: string): boolean {
  const ab = new TextEncoder().encode(a);
  const bb = new TextEncoder().encode(b);
  if (ab.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ab.length; i++) {
    diff |= ab[i] ^ bb[i];
  }
  return diff === 0;
}

export function buildAad(
  protocolVersion: number,
  deviceId: string,
  direction: "c2s" | "s2c",
  counter: number
): Uint8Array {
  return new TextEncoder().encode(`${protocolVersion}|${deviceId}|${direction}|${counter}`);
}

export async function importAesGcmKey(rawKeyBytes: Uint8Array): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "raw",
    toArrayBuffer(rawKeyBytes),
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"]
  );
}

export async function encryptAesGcm(
  aesKeyBytes: Uint8Array,
  plaintextUtf8: string,
  aad: Uint8Array
): Promise<{ ivB64: string; ciphertextB64: string }> {
  const key = await importAesGcmKey(aesKeyBytes);
  const iv = randomBytes(GCM_IV_BYTES);
  const plain = new TextEncoder().encode(plaintextUtf8);
  const ctBuf = await crypto.subtle.encrypt(
    {
      name: "AES-GCM",
      iv: toArrayBuffer(iv),
      additionalData: toArrayBuffer(aad),
      tagLength: 128,
    },
    key,
    toArrayBuffer(plain)
  );
  return {
    ivB64: bytesToBase64(iv),
    ciphertextB64: bytesToBase64(new Uint8Array(ctBuf)),
  };
}

export async function decryptAesGcm(
  aesKeyBytes: Uint8Array,
  ivB64: string,
  ciphertextB64: string,
  aad: Uint8Array
): Promise<string> {
  const iv = base64ToBytes(ivB64);
  if (iv.length !== GCM_IV_BYTES) {
    throw new Error(`Invalid AES-GCM IV length: ${iv.length}`);
  }
  const ct = base64ToBytes(ciphertextB64);
  const key = await importAesGcmKey(aesKeyBytes);
  const plainBuf = await crypto.subtle.decrypt(
    {
      name: "AES-GCM",
      iv: toArrayBuffer(iv),
      additionalData: toArrayBuffer(aad),
      tagLength: 128,
    },
    key,
    toArrayBuffer(ct)
  );
  return new TextDecoder().decode(plainBuf);
}

export class ReplayCounterGuard {
  private lastInboundCounter: number;

  constructor(initialCounter = 0) {
    this.lastInboundCounter = initialCounter;
  }

  accept(counter: number): boolean {
    if (!Number.isInteger(counter) || counter <= this.lastInboundCounter) {
      return false;
    }
    this.lastInboundCounter = counter;
    return true;
  }

  current(): number {
    return this.lastInboundCounter;
  }
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  if (
    bytes.buffer instanceof ArrayBuffer &&
    bytes.byteOffset === 0 &&
    bytes.byteLength === bytes.buffer.byteLength
  ) {
    return bytes.buffer.slice(0);
  }
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer.slice(0);
}
