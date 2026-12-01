package com.example.companion

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.example.settings.SafeLogger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface CompanionSessionKeyStore {
    fun saveSessionKey(deviceId: String, keyBytes: ByteArray)
    fun getSessionKey(deviceId: String): ByteArray?
    fun removeSessionKey(deviceId: String)
    fun clearAll()
}

class InMemoryCompanionKeyStore : CompanionSessionKeyStore {
    private val map = ConcurrentHashMap<String, ByteArray>()

    override fun saveSessionKey(deviceId: String, keyBytes: ByteArray) {
        map[deviceId] = keyBytes.copyOf()
    }

    override fun getSessionKey(deviceId: String): ByteArray? = map[deviceId]?.copyOf()

    override fun removeSessionKey(deviceId: String) {
        map.remove(deviceId)
    }

    override fun clearAll() {
        map.clear()
    }
}

class EncryptedCompanionKeyStore(
    context: Context,
    private val logger: SafeLogger
) : CompanionSessionKeyStore {
    private val prefs: SharedPreferences = createPrefs(context)

    override fun saveSessionKey(deviceId: String, keyBytes: ByteArray) {
        val b64 = Base64.getEncoder().encodeToString(keyBytes)
        prefs.edit().putString(KEY_PREFIX + deviceId, b64).apply()
    }

    override fun getSessionKey(deviceId: String): ByteArray? {
        val raw = prefs.getString(KEY_PREFIX + deviceId, null) ?: return null
        return runCatching { Base64.getDecoder().decode(raw) }.getOrNull()
    }

    override fun removeSessionKey(deviceId: String) {
        prefs.edit().remove(KEY_PREFIX + deviceId).apply()
    }

    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun createPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                PREFS_NAME,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            logger.w("CompanionKeyStore", "Keystore unavailable; using private storage for companion keys")
            context.getSharedPreferences(PREFS_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    companion object {
        private const val PREFS_NAME = "nemo_companion_keys"
        private const val PREFS_FALLBACK = "nemo_companion_keys_fallback"
        private const val KEY_PREFIX = "dev_key_"
    }
}

data class DerivedPairingKeys(
    val aesKey: ByteArray,
    val proofKey: ByteArray
)

object CompanionCrypto {
    private const val CURVE = "secp256r1"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private val HKDF_INFO_AES = "nemo-ai-companion-aes-gcm-v1".toByteArray(Charsets.UTF_8)
    private val HKDF_INFO_PROOF = "nemo-ai-companion-proof-v1".toByteArray(Charsets.UTF_8)
    private val HKDF_INFO_SESSION = "nemo-session-v1".toByteArray(Charsets.UTF_8)
    private val random = SecureRandom()

    fun generateEightDigitCode(): String {
        val num = random.nextInt(100_000_000)
        return "%08d".format(num)
    }

    fun generateRandomBytes(length: Int): ByteArray {
        val out = ByteArray(length)
        random.nextBytes(out)
        return out
    }

    fun randomBase64(length: Int): String = Base64.getEncoder().encodeToString(generateRandomBytes(length))

    fun createPairingChallenge(
        host: String,
        port: Int,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = CompanionProtocol.PAIRING_TTL_MS
    ): PairingChallenge {
        val code = generateEightDigitCode()
        val pairingId = UUID.randomUUID().toString()
        val expiresAt = nowMs + ttlMs
        val qrPayload = "nemo://pair?v=${CompanionProtocol.VERSION}&host=$host&port=$port&code=$code&exp=$expiresAt"
        return PairingChallenge(
            pairingId = pairingId,
            code = code,
            createdAt = nowMs,
            expiresAt = expiresAt,
            qrPayload = qrPayload,
            host = host,
            port = port
        )
    }

    fun generateEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE), random)
        return kpg.generateKeyPair()
    }

    fun encodePublicKeySpki(publicKey: PublicKey): String =
        Base64.getEncoder().encodeToString(publicKey.encoded)

    fun decodePublicKeySpki(spkiB64: String): PublicKey {
        val bytes = Base64.getDecoder().decode(spkiB64)
        val spec = X509EncodedKeySpec(bytes)
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    fun computeEcdhSharedSecret(localPrivateKey: java.security.PrivateKey, peerPublicKey: PublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(localPrivateKey)
        ka.doPhase(peerPublicKey, true)
        return ka.generateSecret()
    }

    fun deriveSessionKeys(
        ecdhSharedSecret: ByteArray,
        pairingCode: String,
        clientNonceB64: String,
        serverNonceB64: String
    ): DerivedPairingKeys {
        val saltInput = "$pairingCode|$clientNonceB64|$serverNonceB64".toByteArray(Charsets.UTF_8)
        val salt = MessageDigest.getInstance("SHA-256").digest(saltInput)
        val aesKey = hkdfSha256(ikm = ecdhSharedSecret, salt = salt, info = HKDF_INFO_AES, length = 32)
        val proofKey = hkdfSha256(ikm = ecdhSharedSecret, salt = salt, info = HKDF_INFO_PROOF, length = 32)
        return DerivedPairingKeys(aesKey = aesKey, proofKey = proofKey)
    }

    fun computeKeyProof(
        proofKey: ByteArray,
        clientPublicKeySpki: String,
        serverPublicKeySpki: String
    ): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(proofKey, "HmacSHA256"))
        val data = "pair-confirm|$clientPublicKeySpki|$serverPublicKeySpki".toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(mac.doFinal(data))
    }

    fun derivePerConnectionSessionKey(
        pairingSecret: ByteArray,
        clientNonceB64: String,
        serverNonceB64: String
    ): ByteArray {
        val saltInput = "resume|$clientNonceB64|$serverNonceB64".toByteArray(Charsets.UTF_8)
        val salt = MessageDigest.getInstance("SHA-256").digest(saltInput)
        return hkdfSha256(ikm = pairingSecret, salt = salt, info = HKDF_INFO_SESSION, length = 32)
    }

    fun computeResumeProof(
        pairingSecret: ByteArray,
        roleLabel: String,
        deviceId: String,
        clientNonceB64: String,
        serverNonceB64: String
    ): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pairingSecret, "HmacSHA256"))
        val data = "resume-proof|$roleLabel|$deviceId|$clientNonceB64|$serverNonceB64".toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(mac.doFinal(data))
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    fun buildAad(protocolVersion: Int, deviceId: String, direction: String, counter: Long): ByteArray =
        "$protocolVersion|$deviceId|$direction|$counter".toByteArray(Charsets.UTF_8)

    fun encryptAesGcm(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): Pair<String, String> {
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return Base64.getEncoder().encodeToString(iv) to Base64.getEncoder().encodeToString(ciphertext)
    }

    fun decryptAesGcm(
        key: ByteArray,
        ivB64: String,
        ciphertextB64: String,
        aad: ByteArray
    ): ByteArray {
        val iv = Base64.getDecoder().decode(ivB64)
        require(iv.size == GCM_IV_BYTES) { "Invalid AES-GCM IV length: ${iv.size}" }
        val ciphertext = Base64.getDecoder().decode(ciphertextB64)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
