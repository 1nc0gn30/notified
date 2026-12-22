package app.held.domain.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {
    private const val MAGIC = "HELD2"
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val ITERATIONS = 20_000
    private val random = SecureRandom()

    fun encrypt(passphrase: CharArray, plaintext: ByteArray): ByteArray {
        require(passphrase.isNotEmpty())
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        val body = cipher.doFinal(plaintext)
        return MAGIC.toByteArray(Charsets.US_ASCII) + salt + iv + body
    }

    fun decrypt(passphrase: CharArray, payload: ByteArray): ByteArray {
        require(payload.size > MAGIC.length + SALT_LEN + IV_LEN)
        val magic = payload.copyOfRange(0, MAGIC.length).toString(Charsets.US_ASCII)
        require(magic == MAGIC) { "Not a Notified backup" }
        val salt = payload.copyOfRange(MAGIC.length, MAGIC.length + SALT_LEN)
        val ivStart = MAGIC.length + SALT_LEN
        val iv = payload.copyOfRange(ivStart, ivStart + IV_LEN)
        val body = payload.copyOfRange(ivStart + IV_LEN, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }

    private fun key(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }
}
