package com.autoledger.feature.ui.screen

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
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
import com.autoledger.feature.ui.components.TranStarTag
import com.autoledger.feature.ui.onboarding.GuideDialogContent
import com.autoledger.feature.ui.onboarding.GuideStepDialog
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
    onReplayOnboarding: () -> Unit = {},
    viewModel: HealthAndBackupViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    var activeGuide by remember { mutableStateOf<GuideDialogContent?>(null) }
    var imapExpanded by remember(state.imapConfig.enabled) { mutableStateOf(state.imapConfig.enabled) }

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
                    PermissionRow(
                        title = "通知使用权",
                        badge = "必选",
                        badgeAccent = MaterialTheme.colorScheme.primary,
                        reason = "仅本地读取微信/支付宝支付提醒以自动记账，不申请无障碍，数据绝不上传。",
                        granted = health.notificationListenerGranted,
                        onHelp = { activeGuide = GUIDE_NOTIFICATION_LISTENER },
                    ) {
                        context.startActivity(PermissionHealthHelper.buildNotificationListenerSettingsIntent())
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                    PermissionRow(
                        title = "忽略电池优化",
                        badge = "必选",
                        badgeAccent = MaterialTheme.colorScheme.primary,
                        reason = "防止系统锁屏后清理后台，避免通知监听断连导致漏记。",
                        granted = health.ignoringBatteryOptimizations,
                        onHelp = { activeGuide = GUIDE_BATTERY_OPTIMIZATION },
                    ) {
                        context.startActivity(PermissionHealthHelper.buildIgnoreBatteryOptimizationIntent(context))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                    PermissionRow(
                        title = "银行动账短信",
                        badge = "可选",
                        badgeAccent = MaterialTheme.colorScheme.onSurfaceVariant,
                        reason = "仅用于补录未走微信/支付宝的银行卡直接刷卡短信，不开不影响日常使用。",
                        granted = health.receiveSmsGranted && health.readSmsGranted,
                        onHelp = { activeGuide = GUIDE_SMS_PERMISSION },
                    ) {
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
                    PermissionRow(
                        title = "悬浮确认窗",
                        badge = "可选",
                        badgeAccent = MaterialTheme.colorScheme.onSurfaceVariant,
                        reason = "仅用于应用外弹出轻量确认气泡；不开也可直接在通知栏/灵动岛选分类。",
                        granted = health.overlayGranted,
                        onHelp = { activeGuide = GUIDE_OVERLAY_PERMISSION },
                    ) {
                        context.startActivity(PermissionHealthHelper.buildOverlayPermissionIntent(context))
                    }
                }
            }
        }

        state.hyperIslandStatus?.let { island ->
            item {
                TranStarPanelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            TranStarSectionHeader(
                                title = "小米超级岛 / 灵动岛",
                                trailing = when {
                                    island.hasMiuiFocusPermission -> "焦点已授权"
                                    island.hasPromotedNotificationPermission -> "实时胶囊已就绪"
                                    else -> "已适配双协议"
                                },
                            )
                        }
                        IconButton(
                            onClick = { activeGuide = GUIDE_HYPER_ISLAND },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = "灵动岛配置指引",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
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
                        Text("前台常驻保活服务（推荐）", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Text(
                            "降低系统后台查杀风险；开启后状态栏会显示一条可折叠的低调常驻通知。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.keepAliveEnabled, onCheckedChange = viewModel::toggleKeepAlive)
                }
            }
        }

        // --- 本地 IMAP 配置（进阶 · 非必须，默认折叠） ---
        item {
            TranStarSectionHeader(title = "IMAP 邮箱对账", trailing = "进阶 · 非必须")
            Spacer(Modifier.height(6.dp))
            TranStarPanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PreAuthAmber.copy(alpha = 0.13f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = PreAuthAmber,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(17.dp),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "非必须功能 · 请自行评估后开启",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "日常微信/支付宝自动记账完全不需要配置此项。仅用于定时拉取银行电子账单邮件对账；因涉及邮箱授权码与邮件读取，有一定配置门槛与信息泄露风险，建议仅使用「应用专用授权码」并配置发件人白名单。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { activeGuide = GUIDE_IMAP_RECONCILE },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("配置指南", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { imapExpanded = !imapExpanded },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = if (imapExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (imapExpanded) "收起配置" else "展开配置", maxLines = 1)
                        }
                    }

                    AnimatedVisibility(visible = imapExpanded) {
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
                                label = { Text("应用专用授权码（切勿填登录密码）") },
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
                                label = { Text("发件人白名单（强烈建议填写，逗号分隔）") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                            )
                            Button(onClick = viewModel::saveImapConfig) { Text("保存 IMAP 配置") }
                        }
                    }
                }
            }
        }

        // --- WebDAV & SAF 换机加密备份 ---
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TranStarSectionHeader(title = "加密备份与换机", trailing = "换机推荐 · 非必须")
                }
                IconButton(
                    onClick = { activeGuide = GUIDE_ENCRYPTED_BACKUP },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "加密备份指引",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            TranStarPanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "所有数据（含账单、规则与个性化外观）均在本机经 AES-GCM 加密后导出或上传，云端无法读取明文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        label = { Text("端到端备份加密口令（本地导出与云端共用）") },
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

        // --- 使用帮助与版本信息 ---
        item {
            val pkgName = context.packageName
            val versionName = remember(context) {
                runCatching {
                    context.packageManager.getPackageInfo(pkgName, 0).versionName.orEmpty()
                }.getOrDefault("1.0.0")
            }
            TranStarPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("使用指引与版本", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Text(
                            text = "v$versionName · $pkgName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onReplayOnboarding) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("重温引导")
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

    activeGuide?.let { guide ->
        GuideStepDialog(
            content = guide,
            onDismiss = { activeGuide = null },
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    badge: String,
    badgeAccent: Color,
    reason: String,
    granted: Boolean,
    onHelp: () -> Unit,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TranStarTag(text = badge, color = badgeAccent)
            }
            IconButton(
                onClick = onHelp,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = "配置说明",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            OutlinedButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(if (granted) "查看" else "去开启", maxLines = 1)
            }
        }
        Text(
            text = reason,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (granted) "已就绪" else if (badge == "必选") "未开启（开启后即可自动记账）" else "未开启（按需选配）",
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) IncomeGreen else PreAuthAmber,
        )
    }
}

private val GUIDE_NOTIFICATION_LISTENER = GuideDialogContent(
    title = "通知使用权（微信 / 支付宝）",
    badge = "核心必选 · 2 步完成",
    whyNeeded = "AutoLedger 不申请无障碍权限（避免支付软件风控），而是仅在本地读取微信、支付宝发出的交易通知来自动入账，原始通知绝不上传网络。",
    steps = listOf(
        "点击「去开启」进入系统「通知使用权」列表，找到 AutoLedger 并打开开关。",
        "若 Android 13+ 手机上开关呈灰色不可点：先点设置页上方「打开应用详情」→ 点击右上角「⋮」→ 选择「允许受限设置」，再返回开启即可。",
        "同时请确保微信、支付宝自身的通知栏消息提醒已打开。",
    ),
)

private val GUIDE_BATTERY_OPTIMIZATION = GuideDialogContent(
    title = "忽略电池优化（防杀后台）",
    badge = "核心必选 · 2 步完成",
    whyNeeded = "部分国产 ROM 在息屏后会主动清理后台进程，导致通知监听服务被回收而漏记账单。",
    steps = listOf(
        "点击「去开启」，在系统弹窗或省电策略中选择「无限制 / 允许后台运行」。",
        "建议在手机多任务（最近任务）界面，将 AutoLedger 下拉锁定，并开启上方「前台常驻保活服务」。",
    ),
)

private val GUIDE_SMS_PERMISSION = GuideDialogContent(
    title = "银行动账短信权限",
    badge = "可选补录 · 非必须",
    whyNeeded = "如果你主要用微信、支付宝付款，完全无需开启此权限。仅当希望自动识别银行卡直接刷卡/转账的官方动账短信时再开启。",
    steps = listOf(
        "点击「去开启」，在系统弹窗中允许短信与通知权限。",
        "收到 955xx 等银行动账短信后，系统将在本地自动解析并与通知账单去重合并。",
    ),
)

private val GUIDE_OVERLAY_PERMISSION = GuideDialogContent(
    title = "悬浮确认窗权限",
    badge = "可选增强 · 非必须",
    whyNeeded = "不开启也能直接在通知栏或小米超级岛下拉选分类；开启后可在应用外补充弹出轻量确认气泡。",
    steps = listOf(
        "点击「去开启」，在「显示在其他应用的上层」列表中打开 AutoLedger 开关即可。",
    ),
)

private val GUIDE_HYPER_ISLAND = GuideDialogContent(
    title = "小米超级岛 / 灵动岛提醒",
    badge = "小米机型推荐 · 2 步完成",
    whyNeeded = "开启后，每次自动记账都会在状态栏灵动岛实时提醒，下拉卡片即可一键切换分类，点击卡片直达首页修改用途。",
    steps = listOf(
        "点击「通知权限设置」进入应用详情 → 通知管理，确保允许通知与「焦点通知 / 实时更新」已开启。",
        "返回点击「测试灵动岛」，状态栏弹出示例卡片即表示适配成功（非小米机型会自动使用标准通知快捷按钮）。",
    ),
)

private val GUIDE_IMAP_RECONCILE = GuideDialogContent(
    title = "IMAP 邮箱自动对账",
    badge = "进阶选配 · 非必须",
    whyNeeded = "适合需要自动拉取银行电子账单邮件进行补录/对账的用户。日常仅用微信、支付宝记账无需配置。",
    caution = "安全提示：开启此功能需填写邮箱授权码，应用将按配置拉取对应邮件。请切勿填写邮箱登录密码，务必使用「应用专用授权码」并配置「发件人白名单」缩小读取范围。",
    steps = listOf(
        "登录你的邮箱网页版，在「设置 → POP3/IMAP」中开启 IMAP 服务，并生成一个「应用专用授权码」。",
        "填写 IMAP 服务器（常见参考：QQ 邮箱 imap.qq.com、网易 163 邮箱 imap.163.com、Gmail imap.gmail.com）与邮箱账号。",
        "填入刚生成的「应用专用授权码」，并在「发件人白名单」中填入银行账单官方发件邮箱（多个用逗号分隔）。",
        "打开「启用本地 IMAP 同步」开关并点击「保存 IMAP 配置」。",
    ),
)

private val GUIDE_ENCRYPTED_BACKUP = GuideDialogContent(
    title = "端到端加密备份与换机",
    badge = "换机推荐 · 非必须",
    whyNeeded = "备份包包含你的全部账单、识别规则与个性化外观配置，使用你设定的口令在本机 AES-GCM 加密后输出，任何云盘都无法查看明文。",
    caution = "请牢记你的「端到端备份加密口令」，口令丢失将无法解密历史备份文件。",
    steps = listOf(
        "方式 A（最简单 · 本地换机）：填写「端到端备份加密口令」→ 点「本地导出」保存 `.albk` 文件 → 新手机填同一口令点「本地恢复」。",
        "方式 B（云端自动同步 · 坚果云等 WebDAV）：在网盘安全选项中创建应用密码，填入 HTTPS 目录地址、账号、应用密码与加密口令。",
        "点击「保存」并点「立即备份」验证上传成功后，即可按周期自动备份。",
    ),
)
