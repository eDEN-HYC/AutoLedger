package com.autoledger.feature.ui

import com.autoledger.feature.ui.backup.BackupCrypto
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCryptoTest {

    @Test
    fun `encrypts and decrypts backup snapshot accurately with PBKDF2 and AES-GCM`() {
        val sampleJson = """{"schemaVersion":1,"transactions":[{"id":"tx1","originalAmountMinor":2899,"originalCurrency":"SGD","billingAmountMinor":14959,"billingCurrency":"CNY"}]}"""
        val passphrase = "my-strong-ledger-passphrase".toCharArray()

        val encrypted = BackupCrypto.encrypt(sampleJson, passphrase)
        assertThat(encrypted.decodeToString()).doesNotContain("SGD")
        assertThat(encrypted.decodeToString()).doesNotContain("14959")

        val decrypted = BackupCrypto.decrypt(encrypted, passphrase)
        assertThat(decrypted).isEqualTo(sampleJson)
    }

    @Test
    fun `rejects wrong passphrase or tampered ciphertext`() {
        val encrypted = BackupCrypto.encrypt("sensitive-ledger-data", "correct-pass".toCharArray())
        assertThrows(Exception::class.java) {
            BackupCrypto.decrypt(encrypted, "wrong-pass".toCharArray())
        }

        // 篡改密文最后一个字节，GCM 鉴权标签必须报错
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertThrows(Exception::class.java) {
            BackupCrypto.decrypt(tampered, "correct-pass".toCharArray())
        }
    }
}
