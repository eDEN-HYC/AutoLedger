package com.autoledger.feature.reconcile.imap

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 本地 IMAP 邮箱配置（不包含明文密码，应用专用密码独立使用 AndroidKeyStore AES-256-GCM 加密存储）。
 */
@Serializable
data class ImapAccountConfig(
    val enabled: Boolean = false,
    val host: String = "imap.qq.com",
    val port: Int = 993,
    val useSsl: Boolean = true,
    val username: String = "",
    val folderName: String = "INBOX",
    /** 仅拉取指定发卡行/账单发件人域名或关键词，最小化扫描范围与隐私暴露；留空表示扫描全部发件人 */
    val senderAllowlist: List<String> = DEFAULT_SENDER_ALLOWLIST,
    /** 首次拉取回溯天数 */
    val initialLookbackDays: Int = 30,
    /** 定时同步间隔（小时） */
    val syncIntervalHours: Long = 6L,
    val lastSyncedEpochMs: Long = 0L,
) {
    companion object {
        val DEFAULT_SENDER_ALLOWLIST: List<String> = listOf(
            "google.com",
            "cmbchina.com",
            "icbc.com.cn",
            "boc.cn",
            "ccb.com",
            "abchina.com",
            "bankcomm.com",
            "hsbc",
            "wise.com",
            "mastercard",
            "paypal.com",
            "apple.com",
        )
    }
}

/**
 * 基于 AndroidKeyStore 加密保存 IMAP 应用专用密码与配置的本地仓库。
 */
@Singleton
class ImapConfigStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadConfig(): ImapAccountConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return ImapAccountConfig()
        val loaded = runCatching { json.decodeFromString<ImapAccountConfig>(raw) }.getOrDefault(ImapAccountConfig())
        // 若用户保留了旧版默认白名单，自动补入 google.com 等新增默认发件人
        return if (loaded.senderAllowlist.isNotEmpty() && loaded.senderAllowlist.none { it.equals("google.com", ignoreCase = true) }) {
            loaded.copy(senderAllowlist = (loaded.senderAllowlist + "google.com").distinct())
        } else {
            loaded
        }
    }

    fun saveConfig(config: ImapAccountConfig, appSpecificPassword: String? = null) {
        val editor = prefs.edit().putString(KEY_CONFIG_JSON, json.encodeToString(config))
        if (appSpecificPassword != null) {
            val (cipherBytes, iv) = encryptSecret(appSpecificPassword.toByteArray(Charsets.UTF_8))
            editor.putString(KEY_ENC_PASSWORD, Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
            editor.putString(KEY_ENC_PASSWORD_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
        }
        editor.apply()
    }

    fun loadAppSpecificPassword(): String? {
        val enc = prefs.getString(KEY_ENC_PASSWORD, null) ?: return null
        val iv = prefs.getString(KEY_ENC_PASSWORD_IV, null) ?: return null
        return runCatching {
            val plain = decryptSecret(
                Base64.decode(enc, Base64.NO_WRAP),
                Base64.decode(iv, Base64.NO_WRAP),
            )
            String(plain, Charsets.UTF_8)
        }.getOrNull()
    }

    fun updateLastSyncedEpochMs(epochMs: Long) {
        val updated = loadConfig().copy(lastSyncedEpochMs = epochMs)
        prefs.edit().putString(KEY_CONFIG_JSON, json.encodeToString(updated)).apply()
    }

    fun clearPassword() {
        prefs.edit().remove(KEY_ENC_PASSWORD).remove(KEY_ENC_PASSWORD_IV).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        ks.getKey(KEY_ALIAS, null)?.let { return it as SecretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encryptSecret(plain: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.doFinal(plain) to cipher.iv
    }

    private fun decryptSecret(ciphertext: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "autoledger_imap_secret_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFS_NAME = "autoledger_imap_vault"
        const val KEY_CONFIG_JSON = "imap_config_json"
        const val KEY_ENC_PASSWORD = "imap_enc_app_password"
        const val KEY_ENC_PASSWORD_IV = "imap_enc_app_password_iv"
    }
}
