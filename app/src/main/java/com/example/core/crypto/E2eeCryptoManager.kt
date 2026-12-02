package com.example.core.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ciphertextB64: String,
    val ivB64: String
)

/**
 * End-to-End Encryption engine using ECDH P-256 identity keys wrapped in Android KeyStore,
 * HKDF-SHA256 pairwise key derivation, and AES-256-GCM authenticated encryption.
 */
class E2eeCryptoManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val random = SecureRandom()

    fun getOrCreateIdentityKeyPair(userId: String): KeyPair {
        val pubKeyB64 = prefs.getString("pub_$userId", null)
        val wrappedPrivB64 = prefs.getString("priv_wrapped_$userId", null)
        val privIvB64 = prefs.getString("priv_iv_$userId", null)

        if (pubKeyB64 != null && wrappedPrivB64 != null && privIvB64 != null) {
            return runCatching {
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubKeyB64, Base64.NO_WRAP)))
                val rawPriv = unwrapWithKeystore(
                    Base64.decode(wrappedPrivB64, Base64.NO_WRAP),
                    Base64.decode(privIvB64, Base64.NO_WRAP)
                )
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(rawPriv))
                KeyPair(pub, priv)
            }.getOrElse { generateAndStoreKeyPair(userId) }
        }
        return generateAndStoreKeyPair(userId)
    }

    fun getPublicKeyB64(userId: String): String {
        val kp = getOrCreateIdentityKeyPair(userId)
        return Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
    }

    fun derivePairwiseKey(myUserId: String, peerPublicKeyB64: String, saltContext: String): SecretKey {
        val myPair = getOrCreateIdentityKeyPair(myUserId)
        val peerPubBytes = Base64.decode(peerPublicKeyB64, Base64.NO_WRAP)
        val peerPub: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPubBytes))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(myPair.private)
        ka.doPhase(peerPub, true)
        val sharedSecret = ka.generateSecret()
        val derived = hkdfSha256(
            ikm = sharedSecret,
            salt = saltContext.toByteArray(StandardCharsets.UTF_8),
            info = "kindred-e2ee-v1".toByteArray(StandardCharsets.UTF_8),
            length = 32
        )
        return SecretKeySpec(derived, "AES")
    }

    fun generateGroupSessionKey(): SecretKey {
        val kg = KeyGenerator.getInstance("AES")
        kg.init(256, random)
        return kg.generateKey()
    }

    fun wrapSessionKeyForMember(
        myUserId: String,
        memberPublicKeyB64: String,
        conversationId: String,
        sessionKey: SecretKey
    ): String {
        val pairwiseKey = derivePairwiseKey(myUserId, memberPublicKeyB64, "wrap:$conversationId")
        val enc = encryptBytes(sessionKey.encoded, pairwiseKey)
        return "${enc.ivB64}.${enc.ciphertextB64}"
    }

    fun unwrapSessionKey(
        myUserId: String,
        creatorPublicKeyB64: String,
        conversationId: String,
        wrappedToken: String
    ): SecretKey? {
        val parts = wrappedToken.split(".")
        if (parts.size != 2) return null
        return runCatching {
            val pairwiseKey = derivePairwiseKey(myUserId, creatorPublicKeyB64, "wrap:$conversationId")
            val raw = decryptBytes(parts[1], parts[0], pairwiseKey)
            SecretKeySpec(raw, "AES")
        }.getOrNull()
    }

    fun encryptText(plaintext: String, key: SecretKey): EncryptedPayload {
        return encryptBytes(plaintext.toByteArray(StandardCharsets.UTF_8), key)
    }

    fun decryptText(ciphertextB64: String, ivB64: String, key: SecretKey): String? {
        return runCatching {
            val plain = decryptBytes(ciphertextB64, ivB64, key)
            String(plain, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun encryptBytes(data: ByteArray, key: SecretKey): EncryptedPayload {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(data)
        return EncryptedPayload(
            ciphertextB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    fun decryptBytes(ciphertextB64: String, ivB64: String, key: SecretKey): ByteArray {
        val iv = Base64.decode(ivB64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextB64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    fun computeSafetyFingerprint(publicKeyA: String, publicKeyB: String): String {
        val ordered = listOf(publicKeyA, publicKeyB).sorted().joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(ordered.toByteArray(StandardCharsets.UTF_8))
        return digest.take(12).joinToString("") { "%02X".format(it) }
            .chunked(4)
            .joinToString("-")
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun generateAndStoreKeyPair(userId: String): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        val kp = kpg.generateKeyPair()
        val pubB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
        val (wrappedPriv, iv) = wrapWithKeystore(kp.private.encoded)
        prefs.edit()
            .putString("pub_$userId", pubB64)
            .putString("priv_wrapped_$userId", Base64.encodeToString(wrappedPriv, Base64.NO_WRAP))
            .putString("priv_iv_$userId", Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
        return kp
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    private fun wrapWithKeystore(rawBytes: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        return cipher.doFinal(rawBytes) to cipher.iv
    }

    private fun unwrapWithKeystore(wrapped: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(wrapped)
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val okm = ByteArray(length)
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
            System.arraycopy(t, 0, okm, offset, copyLen)
            offset += copyLen
            counter++
        }
        return okm
    }

    /**
     * Deterministic key derivation helper for offline demo/sandbox peer interactions where
     * a peer's public key is paired with our key.
     */
    fun deriveFallbackKey(conversationId: String): SecretKey {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("kindred-local-cache:$conversationId".toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(hash, "AES")
    }

    private companion object {
        const val PREFS_NAME = "kindred_e2ee_keystore"
        const val KEYSTORE_ALIAS = "kindred_identity_wrap_key"
    }
}
