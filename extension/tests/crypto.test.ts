// @vitest-environment node
import { describe, expect, it } from "vitest";
import {
  base64ToBytes,
  buildAad,
  bytesToBase64,
  computeEcdhSharedSecret,
  computeKeyProof,
  constantTimeEqualStrings,
  decryptAesGcm,
  deriveSessionKeys,
  encryptAesGcm,
  exportPublicKeySpkiB64,
  generateEcKeyPair,
  importPeerPublicKeySpkiB64,
  randomBase64,
  ReplayCounterGuard,
} from "../src/shared/crypto";

describe("Companion WebCrypto ECDH + HKDF + AES-GCM", () => {
  it("completes ECDH P-256 + HKDF + keyProof + AES-GCM encrypted round-trip and rejects tampering", async () => {
    const pairingCode = "48291037";
    const clientKp = await generateEcKeyPair();
    const serverKp = await generateEcKeyPair();

    const clientSpki = await exportPublicKeySpkiB64(clientKp.publicKey);
    const serverSpki = await exportPublicKeySpkiB64(serverKp.publicKey);
    const clientNonce = randomBase64(16);
    const serverNonce = randomBase64(16);

    // Client derives shared secret using server SPKI
    const importedServerPub = await importPeerPublicKeySpkiB64(serverSpki);
    const clientSecret = await computeEcdhSharedSecret(clientKp.privateKey, importedServerPub);
    const clientKeys = await deriveSessionKeys(clientSecret, pairingCode, clientNonce, serverNonce);

    // Server derives shared secret using client SPKI
    const importedClientPub = await importPeerPublicKeySpkiB64(clientSpki);
    const serverSecret = await computeEcdhSharedSecret(serverKp.privateKey, importedClientPub);
    const serverKeys = await deriveSessionKeys(serverSecret, pairingCode, clientNonce, serverNonce);

    const serverProof = await computeKeyProof(serverKeys.proofKeyBytes, clientSpki, serverSpki);
    const expectedClientProof = await computeKeyProof(clientKeys.proofKeyBytes, clientSpki, serverSpki);
    expect(constantTimeEqualStrings(serverProof, expectedClientProof)).toBe(true);

    const aad = buildAad(1, "dev-123", "c2s", 1);
    const { ivB64, ciphertextB64 } = await encryptAesGcm(
      clientKeys.aesKeyBytes,
      JSON.stringify({ type: "hello", ok: true }),
      aad
    );

    const decrypted = await decryptAesGcm(serverKeys.aesKeyBytes, ivB64, ciphertextB64, aad);
    expect(JSON.parse(decrypted)).toEqual({ type: "hello", ok: true });

    // Tampered ciphertext must fail AEAD authentication
    const ctBytes = base64ToBytes(ciphertextB64);
    ctBytes[0] ^= 0xff;
    const tamperedCiphertextB64 = bytesToBase64(ctBytes);
    await expect(
      decryptAesGcm(serverKeys.aesKeyBytes, ivB64, tamperedCiphertextB64, aad)
    ).rejects.toThrow();

    // Wrong counter / direction in AAD must fail AEAD authentication
    const tamperedAad = buildAad(1, "dev-123", "c2s", 2);
    await expect(
      decryptAesGcm(serverKeys.aesKeyBytes, ivB64, ciphertextB64, tamperedAad)
    ).rejects.toThrow();
  });

  it("rejects duplicate and out-of-order replay counters", () => {
    const guard = new ReplayCounterGuard(0);
    expect(guard.accept(1)).toBe(true);
    expect(guard.accept(2)).toBe(true);
    expect(guard.accept(2)).toBe(false);
    expect(guard.accept(1)).toBe(false);
    expect(guard.accept(0)).toBe(false);
    expect(guard.accept(5)).toBe(true);
    expect(guard.current()).toBe(5);
  });
});
