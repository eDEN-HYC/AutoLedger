package com.autoledger.feature.ui.screen

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.feature.capture.health.PermissionHealthHelper
import com.autoledger.feature.capture.health.PermissionHealthSnapshot
import com.autoledger.feature.capture.keepalive.KeepAliveForegroundService
import com.autoledger.feature.reconcile.imap.ImapAccountConfig
import com.autoledger.feature.reconcile.imap.ImapConfigStore
import com.autoledger.feature.reconcile.imap.ImapSyncWorker
import com.autoledger.feature.ui.backup.LocalBackupManager
import com.autoledger.feature.ui.backup.WebDavBackupClient
import com.autoledger.feature.ui.backup.WebDavBackupWorker
import com.autoledger.feature.ui.backup.WebDavConfig
import com.autoledger.feature.ui.backup.WebDavConfigStore
import com.autoledger.feature.ui.components.HealthScoreGauge
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.TranStarSectionHeader
import com.autoledger.feature.ui.overlay.HyperIslandStatus
import com.autoledger.feature.ui.overlay.QuickConfirmNotifier
import com.autoledger.feature.ui.overlay.XiaomiHyperIslandHelper
import com.autoledger.feature.ui.theme.IncomeGreen
import com.autoledger.feature.ui.theme.PreAuthAmber
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HealthAndBackupUiState(
    val health: PermissionHealthSnapshot? = null,
    val hyperIslandStatus: HyperIslandStatus? = null,
    val keepAliveEnabled: Boolean = false,
    val imapConfig: ImapAccountConfig = ImapAccountConfig(),
    val imapPasswordInput: String = "",
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val webDavPasswordInput: String = "",
    val backupPassphraseInput: String = "",
    val feedbackMessage: String? = null,
)

@HiltViewModel
class HealthAndBackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imapConfigStore: ImapConfigStore,
    private val webDavConfigStore: WebDavConfigStore,
    private val webDavBackupClient: WebDavBackupClient,
    private val localBackupManager: LocalBackupManager,
    private val quickConfirmNotifier: QuickConfirmNotifier,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HealthAndBackupUiState(
            health = PermissionHealthHelper.inspect(context),
            hyperIslandStatus = XiaomiHyperIslandHelper.inspect(context),
            keepAliveEnabled = KeepAliveForegroundService.isEnabled(context),
            imapConfig = imapConfigStore.loadConfig(),
            webDavConfig = webDavConfigStore.loadConfig(),
        )
    )
    val uiState: StateFlow<HealthAndBackupUiState> = _uiState.asStateFlow()

    fun refreshHealth() {
        _uiState.update {
            it.copy(
                health = PermissionHealthHelper.inspect(context),
                hyperIslandStatus = XiaomiHyperIslandHelper.inspect(context),
                keepAliveEnabled = KeepAliveForegroundService.isEnabled(context),
            )
        }
    }

    fun testHyperIsland() {
        quickConfirmNotifier.postTestHyperIsland()
        _uiState.update { it.copy(feedbackMessage = "已发送小米超级岛 / 实时更新测试通知（12 秒后自动收起）") }
    }

    fun toggleKeepAlive(enabled: Boolean) {
        KeepAliveForegroundService.setEnabled(context, enabled)
        _uiState.update { it.copy(keepAliveEnabled = enabled) }
    }

    fun updateImap(transform: (ImapAccountConfig) -> ImapAccountConfig) {
        _uiState.update { it.copy(imapConfig = transform(it.imapConfig)) }
    }

    fun updateImapPassword(pwd: String) {
        _uiState.update { it.copy(imapPasswordInput = pwd) }
    }

    fun saveImapConfig() {
        val state = _uiState.value
        imapConfigStore.saveConfig(
            config = state.imapConfig,
            appSpecificPassword = state.imapPasswordInput.takeIf { it.isNotBlank() },
        )
        if (state.imapConfig.enabled) {
            ImapSyncWorker.schedulePeriodic(context, state.imapConfig.syncIntervalHours)
        } else {
            ImapSyncWorker.cancelPeriodic(context)
        }
        _uiState.update { it.copy(imapPasswordInput = "", feedbackMessage = "IMAP 配置已加密保存") }
    }

    fun updateWebDav(transform: (WebDavConfig) -> WebDavConfig) {
        _uiState.update { it.copy(webDavConfig = transform(it.webDavConfig)) }
    }

    fun updateWebDavPassword(v: String) = _uiState.update { it.copy(webDavPasswordInput = v) }
    fun updateBackupPassphrase(v: String) = _uiState.update { it.copy(backupPassphraseInput = v) }

    fun saveWebDavConfig() {
        val state = _uiState.value
        webDavConfigStore.saveConfig(
            config = state.webDavConfig,
            webDavPassword = state.webDavPasswordInput.takeIf { it.isNotBlank() },
            backupPassphrase = state.backupPassphraseInput.takeIf { it.isNotBlank() },
        )
        if (state.webDavConfig.enabled) {
            WebDavBackupWorker.schedulePeriodic(context, state.webDavConfig.autoBackupIntervalHours)
        } else {
            WebDavBackupWorker.cancelPeriodic(context)
        }
        _uiState.update { it.copy(webDavPasswordInput = "", feedbackMessage = "WebDAV 加密备份配置已保存") }
    }

    fun backupWebDavNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(feedbackMessage = "正在本地加密并上传至 WebDAV…") }
            val result = webDavBackupClient.uploadEncryptedBackup()
            _uiState.update {
                it.copy(
                    feedbackMessage = result.fold(
                        onSuccess = { name -> "WebDAV 加密备份成功：$name" },
                        onFailure = { err -> "WebDAV 备份失败：${err.message}" },
                    )
                )
            }
        }
    }

    fun restoreWebDavLatest() {
        viewModelScope.launch {
            _uiState.update { it.copy(feedbackMessage = "正在从 WebDAV 拉取并解密最新备份…") }
            val result = webDavBackupClient.restoreLatestFromWebDav(_uiState.value.backupPassphraseInput)
            _uiState.update {
                it.copy(
                    feedbackMessage = result.fold(
                        onSuccess = { s -> "恢复成功：交易 ${s.restoredTransactions} 笔、账户 ${s.restoredAccounts} 个" },
                        onFailure = { err -> "WebDAV 恢复失败：${err.message}" },
                    )
                )
            }
        }
    }

    fun exportSafBackup(uri: Uri) {
        val pass = _uiState.value.backupPassphraseInput
        if (pass.isBlank()) {
            _uiState.update { it.copy(feedbackMessage = "请先填写备份加密口令后再导出") }
            return
        }
        viewModelScope.launch {
            val result = localBackupManager.exportToSafUri(uri, pass.toCharArray())
            _uiState.update {
                it.copy(
                    feedbackMessage = result.fold(
                        onSuccess = { bytes -> "本地加密备份已导出（$bytes 字节）" },
                        onFailure = { err -> "导出失败：${err.message}" },
                    )
                )
            }
        }
    }

    fun restoreSafBackup(uri: Uri) {
        val pass = _uiState.value.backupPassphraseInput
        if (pass.isBlank()) {
            _uiState.update { it.copy(feedbackMessage = "请先填写备份解密口令后再恢复") }
            return
        }
        viewModelScope.launch {
            val result = localBackupManager.restoreFromSafUri(uri, pass.toCharArray())
            _uiState.update {
                it.copy(
                    feedbackMessage = result.fold(
                        onSuccess = { s -> "本地恢复成功：交易 ${s.restoredTransactions} 笔、账户 ${s.restoredAccounts} 个" },
                        onFailure = { err -> "本地恢复失败：${err.message}" },
                    )
                )
            }
        }
    }
}

@Composable
fun HealthAndBackupScreen(
    viewModel: HealthAndBackupViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshHealth() }

    val safExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) viewModel.exportSafBackup(uri) }

    val safRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.restoreSafBackup(uri) }

    LaunchedEffect(Unit) { viewModel.refreshHealth() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            val health = state.health
            val checks = listOf(
                health?.notificationListenerGranted == true,
                health?.ignoringBatteryOptimizations == true,
            )
            TranStarPanelCard(highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HealthScoreGauge(readyCount = checks.count { it }, totalCount = checks.size)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "采集权限体检",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "微信与支付宝通知监听（无无障碍权限）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = viewModel::refreshHealth,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("刷新", maxLines = 1)
                    }
                }
            }
        }

        val health = state.health
        if (health != null) {
            if (health.requiresRestrictedSettingsGuide) {
                item {
                    TranStarPanelCard(highlighted = true) {
                        Text("Android 13+ 受限设置引导", color = PreAuthAmber, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "若通知开关呈灰色，请点击下方进入「应用详情」→ 右上角「⋮」→「允许受限设置」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                context.startActivity(PermissionHealthHelper.buildAppInfoForRestrictedSettingsIntent(context))
                            },
                        ) {
                            Text("打开应用详情")
                        }
                    }
                }
            }

            item {
                TranStarPanelCard {
                    PermissionRow("通知使用权（微信/支付宝）", health.notificationListenerGranted) {
                        context.startActivity(PermissionHealthHelper.buildNotificationListenerSettingsIntent())
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                    PermissionRow("银行动账短信权限（可选补录）", health.receiveSmsGranted && health.readSmsGranted) {
                        val perms = buildList {
                            add(Manifest.permission.RECEIVE_SMS)
                            add(Manifest.permission.READ_SMS)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        smsPermissionLauncher.launch(perms.toTypedArray())
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                    PermissionRow("忽略电池优化（防杀后台）", health.ignoringBatteryOptimizations) {
                        context.startActivity(PermissionHealthHelper.buildIgnoreBatteryOptimizationIntent(context))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                    PermissionRow("悬浮确认窗权限（可选）", health.overlayGranted) {
                        context.startActivity(PermissionHealthHelper.buildOverlayPermissionIntent(context))
                    }
                }
            }
        }

        state.hyperIslandStatus?.let { island ->
            item {
                TranStarPanelCard {
                    TranStarSectionHeader(
                        title = "小米超级岛 / 灵动岛",
                        trailing = when {
                            island.hasMiuiFocusPermission -> "焦点已授权"
                            island.hasPromotedNotificationPermission -> "实时胶囊已就绪"
                            else -> "已适配双协议"
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = island.summaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = viewModel::testHyperIsland,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text("测试灵动岛", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                context.startActivity(PermissionHealthHelper.buildAppInfoForRestrictedSettingsIntent(context))
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text("通知权限设置", maxLines = 1)
                        }
                    }
                }
            }
        }

        item {
            TranStarPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("前台常驻保活服务", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Text("降低系统后台查杀导致漏记的风险", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.keepAliveEnabled, onCheckedChange = viewModel::toggleKeepAlive)
                }
            }
        }

        // --- 本地 IMAP 配置 ---
        item {
            TranStarSectionHeader(title = "IMAP 邮箱对账")
            Spacer(Modifier.height(6.dp))
            TranStarPanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("启用本地 IMAP 同步", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = state.imapConfig.enabled,
                            onCheckedChange = { enabled -> viewModel.updateImap { it.copy(enabled = enabled) } },
                        )
                    }
                    OutlinedTextField(
                        value = state.imapConfig.host,
                        onValueChange = { v -> viewModel.updateImap { it.copy(host = v) } },
                        label = { Text("IMAP 服务器（如 imap.qq.com）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.imapConfig.username,
                        onValueChange = { v -> viewModel.updateImap { it.copy(username = v) } },
                        label = { Text("邮箱账号") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.imapPasswordInput,
                        onValueChange = viewModel::updateImapPassword,
                        label = { Text("应用专用密码 / 授权码（留空不修改）") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.imapConfig.senderAllowlist.joinToString(", "),
                        onValueChange = { raw ->
                            val list = raw.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
                            viewModel.updateImap { it.copy(senderAllowlist = list) }
                        },
                        label = { Text("发件人白名单（逗号分隔，留空不限）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    Button(onClick = viewModel::saveImapConfig) { Text("保存 IMAP 配置") }
                }
            }
        }

        // --- WebDAV & SAF 换机加密备份 ---
        item {
            TranStarSectionHeader(title = "加密备份与换机")
            Spacer(Modifier.height(6.dp))
            TranStarPanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("WebDAV 定时加密备份", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = state.webDavConfig.enabled,
                            onCheckedChange = { enabled -> viewModel.updateWebDav { it.copy(enabled = enabled) } },
                        )
                    }
                    OutlinedTextField(
                        value = state.webDavConfig.baseUrl,
                        onValueChange = { v -> viewModel.updateWebDav { it.copy(baseUrl = v) } },
                        label = { Text("WebDAV HTTPS 目录地址") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.webDavConfig.username,
                        onValueChange = { v -> viewModel.updateWebDav { it.copy(username = v) } },
                        label = { Text("WebDAV 账号") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.webDavPasswordInput,
                        onValueChange = viewModel::updateWebDavPassword,
                        label = { Text("WebDAV 应用密码（留空不修改）") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.backupPassphraseInput,
                        onValueChange = viewModel::updateBackupPassphrase,
                        label = { Text("端到端备份加密口令") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = viewModel::saveWebDavConfig,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) { Text("保存", maxLines = 1) }
                        OutlinedButton(
                            onClick = viewModel::backupWebDavNow,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) { Text("立即备份", maxLines = 1) }
                        OutlinedButton(
                            onClick = viewModel::restoreWebDavLatest,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) { Text("云端恢复", maxLines = 1) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { safExportLauncher.launch("autoledger_backup.albk") },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("本地导出", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { safRestoreLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("本地恢复", maxLines = 1)
                        }
                    }
                }
            }
        }

        state.feedbackMessage?.let { msg ->
            item {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = if (granted) "已就绪" else "未开启（可能影响捕获率）",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) IncomeGreen else PreAuthAmber,
            )
        }
        OutlinedButton(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(if (granted) "查看" else "去开启", maxLines = 1)
        }
    }
}
