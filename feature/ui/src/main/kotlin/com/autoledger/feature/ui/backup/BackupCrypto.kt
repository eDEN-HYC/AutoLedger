package com.autoledger.feature.ui.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 换机无忧加密容器（PBKDF2WithHmacSHA256 + GZIP + AES-256-GCM）：
 * 独立于设备硬件 AndroidKeyStore，仅凭用户自设备份口令即可在新手机 100% 离线解密恢复。
 *
 * 文件格式：[5B MAGIC "ALBK1"][16B SALT][12B IV][AES-256-GCM CIPHERTEXT + 16B AUTH TAG]
 */
object BackupCrypto {

    private val MAGIC = "ALBK1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    fun encrypt(plainUtf8: String, passphrase: CharArray): ByteArray {
        require(passphrase.isNotEmpty()) { "备份加密口令不能为空" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val compressed = gzip(plainUtf8.toByteArray(Charsets.UTF_8))

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(compressed)

        return ByteArrayOutputStream(MAGIC.size + SALT_BYTES + IV_BYTES + ciphertext.size).apply {
            write(MAGIC)
            write(salt)
            write(iv)
            write(ciphertext)
        }.toByteArray()
    }

    fun decrypt(encryptedBlob: ByteArray, passphrase: CharArray): String {
        val headerLen = MAGIC.size + SALT_BYTES + IV_BYTES
        require(encryptedBlob.size > headerLen) { "备份文件已损坏或格式不正确" }
        val magic = encryptedBlob.copyOfRange(0, MAGIC.size)
        require(magic.contentEquals(MAGIC)) { "非 AutoLedger 加密备份文件" }

        val salt = encryptedBlob.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTES)
        val iv = encryptedBlob.copyOfRange(MAGIC.size + SALT_BYTES, headerLen)
        val ciphertext = encryptedBlob.copyOfRange(headerLen, encryptedBlob.size)

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val compressed = cipher.doFinal(ciphertext)
        return String(gunzip(compressed), Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gunzip(data: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
}
