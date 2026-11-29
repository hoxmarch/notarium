package com.notarium.app.data.sync

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-End šifrování (AES-256-GCM + PBKDF2-HMAC-SHA256, 310 000 iterací).
 * Formát obálky je 100% binárně kompatibilní s Web Crypto API v notarium-web.html / index.html.
 */
object NotariumCrypto {

    const val VERSION = 1
    const val ALG = "AES-256-GCM"
    const val KDF = "PBKDF2-SHA256"
    const val DEFAULT_ITERATIONS = 310_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun encryptJson(plaintextJson: String, passphrase: String, iterations: Int = DEFAULT_ITERATIONS): String {
        require(passphrase.isNotBlank()) { "Zadejte šifrovací heslo (passphrase)." }

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveAesKey(passphrase, salt, iterations)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        return JSONObject().apply {
            put("v", VERSION)
            put("alg", ALG)
            put("kdf", KDF)
            put("iterations", iterations)
            put("salt", encoder.encodeToString(salt))
            put("iv", encoder.encodeToString(iv))
            put("ciphertext", encoder.encodeToString(cipherBytes))
        }.toString(2)
    }

    fun decryptJson(envelopeJson: String, passphrase: String): String {
        require(passphrase.isNotBlank()) { "Zadejte šifrovací heslo (passphrase)." }

        val obj = runCatching { JSONObject(envelopeJson) }
            .getOrElse { throw IllegalArgumentException("Soubor v trezoru není platný JSON.") }

        val v = obj.optInt("v", -1)
        val alg = obj.optString("alg", "")
        val kdf = obj.optString("kdf", "")
        val iterations = obj.optInt("iterations", DEFAULT_ITERATIONS)
        val saltB64 = obj.optString("salt", "")
        val ivB64 = obj.optString("iv", "")
        val cipherB64 = obj.optString("ciphertext", "")

        if (v != VERSION || alg != ALG || kdf != KDF || saltB64.isBlank() || ivB64.isBlank() || cipherB64.isBlank()) {
            throw IllegalArgumentException("Soubor v trezoru nemá platný šifrovaný formát Notarium E2EE v1.")
        }

        val decoder = Base64.getDecoder()
        return try {
            val salt = decoder.decode(saltB64.replace(Regex("\\s+"), ""))
            val iv = decoder.decode(ivB64.replace(Regex("\\s+"), ""))
            val cipherBytes = decoder.decode(cipherB64.replace(Regex("\\s+"), ""))

            val key = deriveAesKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            String(plainBytes, Charsets.UTF_8)
        } catch (_: Exception) {
            throw IllegalStateException("Nepodařilo se rozšifrovat zálohu – nesprávné šifrovací heslo nebo poškozený soubor.")
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }
}
