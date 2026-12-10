package com.autoledger.feature.ui.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class WebDavConfig(
    val enabled: Boolean = false,
    /** 例如坚果云 https://dav.jianguoyun.com/dav/AutoLedger/ 或自建 Nextcloud/NAS */
    val baseUrl: String = "https://dav.jianguoyun.com/dav/AutoLedger/",
    val username: String = "",
    val autoBackupIntervalHours: Long = 24L,
    val lastBackupEpochMs: Long = 0L,
)

@Singleton
class WebDavConfigStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadConfig(): WebDavConfig {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return WebDavConfig()
        return runCatching { json.decodeFromString<WebDavConfig>(raw) }.getOrDefault(WebDavConfig())
    }

    fun saveConfig(
        config: WebDavConfig,
        webDavPassword: String? = null,
        backupPassphrase: String? = null,
    ) {
        val editor = prefs.edit().putString(KEY_CONFIG, json.encodeToString(config))
        if (webDavPassword != null) saveEncrypted(editor, KEY_DAV_PASS, KEY_DAV_PASS_IV, webDavPassword)
        if (backupPassphrase != null) saveEncrypted(editor, KEY_ENC_PASS, KEY_ENC_PASS_IV, backupPassphrase)
        editor.apply()
    }

    fun loadWebDavPassword(): String? = loadEncrypted(KEY_DAV_PASS, KEY_DAV_PASS_IV)
    fun loadBackupPassphrase(): String? = loadEncrypted(KEY_ENC_PASS, KEY_ENC_PASS_IV)

    fun updateLastBackupEpochMs(epochMs: Long) {
        val updated = loadConfig().copy(lastBackupEpochMs = epochMs)
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(updated)).apply()
    }

    private fun saveEncrypted(
        editor: android.content.SharedPreferences.Editor,
        dataKey: String,
        ivKey: String,
        secret: String,
    ) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ct = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        editor.putString(dataKey, Base64.encodeToString(ct, Base64.NO_WRAP))
        editor.putString(ivKey, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
    }

    private fun loadEncrypted(dataKey: String, ivKey: String): String? {
        val ctB64 = prefs.getString(dataKey, null) ?: return null
        val ivB64 = prefs.getString(ivKey, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)),
            )
            String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(KEY_ALIAS, null)?.let { return it as SecretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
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

    private companion object {
        const val KEY_ALIAS = "autoledger_webdav_vault_key_v1"
        const val PREFS_NAME = "autoledger_webdav_vault"
        const val KEY_CONFIG = "webdav_config"
        const val KEY_DAV_PASS = "webdav_pass"
        const val KEY_DAV_PASS_IV = "webdav_pass_iv"
        const val KEY_ENC_PASS = "backup_passphrase"
        const val KEY_ENC_PASS_IV = "backup_passphrase_iv"
    }
}

/**
 * WebDAV 端到端加密备份客户端：
 * 所有账本数据均先在本地完成 PBKDF2 + AES-256-GCM 加密，再通过 HTTPS PUT 上传到用户自有 WebDAV 网盘。
 */
@Singleton
class WebDavBackupClient @Inject constructor(
    private val configStore: WebDavConfigStore,
    private val localBackupManager: LocalBackupManager,
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .build()

    private val fileTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
        .withZone(ZoneId.systemDefault())

    suspend fun uploadEncryptedBackup(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configStore.loadConfig()
            require(config.baseUrl.startsWith("https://")) { "出于安全考虑，WebDAV 地址必须使用 HTTPS" }
            require(config.username.isNotBlank()) { "请填写 WebDAV 用户名" }
            val davPass = configStore.loadWebDavPassword() ?: error("未配置 WebDAV 应用密码")
            val backupPass = configStore.loadBackupPassphrase() ?: error("未设置加密备份口令")

            val encryptedBytes = localBackupManager.createEncryptedBackupBytes(backupPass.toCharArray())
            val authHeader = Credentials.basic(config.username, davPass)
            val normalizedBase = config.baseUrl.trimEnd('/') + "/"

            // 尝试 MKCOL 创建目录（若目录已存在，服务端通常返回 405/301，直接忽略继续上传）
            runCatching {
                val mkcolReq = Request.Builder()
                    .url(normalizedBase)
                    .method("MKCOL", ByteArray(0).toRequestBody(null))
                    .header("Authorization", authHeader)
                    .build()
                httpClient.newCall(mkcolReq).execute().close()
            }

            val now = System.currentTimeMillis()
            val fileName = "autoledger_${fileTimeFormatter.format(Instant.ofEpochMilli(now))}.albk"
            val targetUrl = normalizedBase + fileName
            val latestUrl = normalizedBase + "autoledger_latest.albk"

            val body = encryptedBytes.toRequestBody("application/octet-stream".toMediaType())
            val putReq = Request.Builder()
                .url(targetUrl)
                .put(body)
                .header("Authorization", authHeader)
                .build()
            httpClient.newCall(putReq).execute().use { resp ->
                require(resp.isSuccessful) { "WebDAV 上传失败：HTTP ${resp.code} ${resp.message}" }
            }

            // 同步覆盖 latest 副本，方便新手机一键恢复
            val latestReq = Request.Builder()
                .url(latestUrl)
                .put(encryptedBytes.toRequestBody("application/octet-stream".toMediaType()))
                .header("Authorization", authHeader)
                .build()
            httpClient.newCall(latestReq).execute().close()

            configStore.updateLastBackupEpochMs(now)
            fileName
        }
    }

    suspend fun restoreLatestFromWebDav(passphraseOverride: String? = null): Result<RestoreSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val config = configStore.loadConfig()
                require(config.baseUrl.startsWith("https://")) { "WebDAV 地址必须使用 HTTPS" }
                val davPass = configStore.loadWebDavPassword() ?: error("未配置 WebDAV 应用密码")
                val backupPass = passphraseOverride?.takeIf { it.isNotBlank() }
                    ?: configStore.loadBackupPassphrase()
                    ?: error("请填写备份解密口令")

                val authHeader = Credentials.basic(config.username, davPass)
                val latestUrl = config.baseUrl.trimEnd('/') + "/autoledger_latest.albk"
                val getReq = Request.Builder()
                    .url(latestUrl)
                    .get()
                    .header("Authorization", authHeader)
                    .build()

                val bytes = httpClient.newCall(getReq).execute().use { resp ->
                    require(resp.isSuccessful) { "拉取最新备份失败：HTTP ${resp.code}" }
                    resp.body?.bytes() ?: error("远程备份文件为空")
                }

                localBackupManager.restoreFromEncryptedBytes(bytes, backupPass.toCharArray()).getOrThrow()
            }
        }
}
