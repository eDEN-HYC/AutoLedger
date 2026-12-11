package com.autoledger.feature.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.core.database.dao.SkippedEventDao
import com.autoledger.core.database.mapper.toDomain
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.SkippedEventLog
import com.autoledger.core.rules.engine.RuleEngine
import com.autoledger.core.rules.model.ParseResult
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.TranStarSectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RuleDebuggerUiState(
    val selectedChannel: CaptureChannel = CaptureChannel.SMS,
    val originInput: String = "95555",
    val sampleTextInput: String = "",
    val testResultSummary: String? = null,
    val rulesJsonDraft: String = "",
    val showJsonEditor: Boolean = false,
    val jsonReloadMessage: String? = null,
    val skippedLogs: List<SkippedEventLog> = emptyList(),
)

@HiltViewModel
class RuleDebuggerViewModel @Inject constructor(
    private val ruleEngine: RuleEngine,
    skippedEventDao: SkippedEventDao,
) : ViewModel() {

    private val channel = MutableStateFlow(CaptureChannel.SMS)
    private val origin = MutableStateFlow("95555")
    private val sampleText = MutableStateFlow(SAMPLE_CMB_PREAUTH)
    private val resultSummary = MutableStateFlow<String?>(null)
    private val rulesJson = MutableStateFlow(ruleEngine.exportJson())
    private val showEditor = MutableStateFlow(false)
    private val jsonMsg = MutableStateFlow<String?>(null)

    val uiState: StateFlow<RuleDebuggerUiState> = combine(
        combine(channel, origin, sampleText, resultSummary) { c, o, s, r -> listOf(c, o, s, r) },
        combine(rulesJson, showEditor, jsonMsg) { j, show, m -> Triple(j, show, m) },
        skippedEventDao.observeRecent(50).map { list -> list.map { it.toDomain() } },
    ) { base, editor, logs ->
        RuleDebuggerUiState(
            selectedChannel = base[0] as CaptureChannel,
            originInput = base[1] as String,
            sampleTextInput = base[2] as String,
            testResultSummary = base[3] as String?,
            rulesJsonDraft = editor.first,
            showJsonEditor = editor.second,
            jsonReloadMessage = editor.third,
            skippedLogs = logs,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RuleDebuggerUiState())

    fun selectChannel(c: CaptureChannel) {
        channel.value = c
    }

    fun updateOrigin(v: String) {
        origin.value = v
    }

    fun updateSampleText(v: String) {
        sampleText.value = v
    }

    fun loadPreset(c: CaptureChannel, orig: String, text: String) {
        channel.value = c
        origin.value = orig
        sampleText.value = text
        runTest()
    }

    fun runTest() {
        viewModelScope.launch {
            val event = RawTransactionEvent(
                sourceChannel = channel.value,
                sourceHash = "debug_${System.currentTimeMillis()}",
                sourceOrigin = origin.value,
                capturedAtEpochMs = System.currentTimeMillis(),
                rawBody = sampleText.value,
            )
            val res = ruleEngine.evaluate(event)
            resultSummary.value = when (res) {
                is ParseResult.Matched -> {
                    val p = res.parsed
                    buildString {
                        appendLine("命中规则：${p.ruleId}")
                        appendLine("类型/状态：${p.txType} / ${p.status}")
                        appendLine("原币金额：${p.originalAmount.toPlainString()}")
                        appendLine("本币金额：${p.billingAmount?.toPlainString() ?: "无"}（暂估=${p.isBillingAmountEstimated}）")
                        appendLine("汇率：${p.exchangeRate?.toPlainString() ?: "无"}")
                        appendLine("账户：${p.accountIdentifier ?: "未提取"}")
                        append("商户：${p.merchantName.ifBlank { "未提取" }}")
                    }
                }
                is ParseResult.Skipped -> "未命中（${res.reason}）\n脱敏快照：${res.desensitizedSnippet}"
            }
        }
    }

    fun toggleJsonEditor() {
        if (!showEditor.value) {
            rulesJson.value = ruleEngine.exportJson()
        }
        showEditor.value = !showEditor.value
    }

    fun updateRulesJsonDraft(v: String) {
        rulesJson.value = v
    }

    fun applyHotReloadJson() {
        val res = ruleEngine.reloadFromJson(rulesJson.value)
        jsonMsg.value = res.fold(
            onSuccess = { cfg -> "规则热更新成功，当前共 ${cfg.rules.size} 条规则" },
            onFailure = { err -> "JSON 格式错误：${err.message}" },
        )
    }

    companion object {
        const val SAMPLE_CMB_PREAUTH =
            "【招商银行】您账户1234于12月01日18:15在EXAMPLE*CLOUD SERVICE 01M  SINGAPORE     SGP预授权冻结SGD28.99（人民币149.59），请留意后续扣款通知。"
        const val SAMPLE_CMB_SETTLE =
            "【招商银行】您账户1234于12月02日17:55在EXAMPLE*CLOUD SERVICE 01M\\8 MARINA BOULEVARD完成扣款人民币149.59（交易预授权时间12月01日18:15）"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleDebuggerScreen(
    viewModel: RuleDebuggerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TranStarSectionHeader(title = "正则规则调试")
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    CaptureChannel.NOTIFICATION,
                    CaptureChannel.ACCESSIBILITY,
                    CaptureChannel.SMS,
                    CaptureChannel.IMAP_EMAIL,
                ).forEach { ch ->
                    FilterChip(
                        selected = state.selectedChannel == ch,
                        onClick = { viewModel.selectChannel(ch) },
                        label = { Text(ch.name) },
                    )
                }
            }
        }

        item {
            TranStarPanelCard {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = {
                            viewModel.loadPreset(
                                CaptureChannel.SMS,
                                "95555",
                                RuleDebuggerViewModel.SAMPLE_CMB_PREAUTH,
                            )
                        },
                        label = { Text("样本：招行预授权") },
                    )
                    AssistChip(
                        onClick = {
                            viewModel.loadPreset(
                                CaptureChannel.SMS,
                                "95555",
                                RuleDebuggerViewModel.SAMPLE_CMB_SETTLE,
                            )
                        },
                        label = { Text("样本：招行扣款核销") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.originInput,
                    onValueChange = viewModel::updateOrigin,
                    label = { Text("来源（号码 / 包名 / 发件人）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.sampleTextInput,
                    onValueChange = viewModel::updateSampleText,
                    label = { Text("粘贴真实通知 / 短信 / 无障碍文本") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::runTest) { Text("测试解析") }
                    OutlinedButton(onClick = viewModel::toggleJsonEditor) {
                        Text(if (state.showJsonEditor) "收起 JSON" else "JSON 规则热更新")
                    }
                }
            }
        }

        state.testResultSummary?.let { summary ->
            item {
                TranStarPanelCard(highlighted = true) {
                    Text("解析结果", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        if (state.showJsonEditor) {
            item {
                TranStarPanelCard {
                    OutlinedTextField(
                        value = state.rulesJsonDraft,
                        onValueChange = viewModel::updateRulesJsonDraft,
                        label = { Text("JSON 规则配置（支持热重载）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 8,
                        maxLines = 16,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = viewModel::applyHotReloadJson) { Text("应用热更新") }
                    state.jsonReloadMessage?.let { msg ->
                        Spacer(Modifier.height(4.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        item {
            TranStarSectionHeader(
                title = "近期未匹配日志",
                trailing = "${state.skippedLogs.size} 条",
            )
        }
        items(state.skippedLogs, key = { it.id }) { log ->
            TranStarPanelCard(
                onClick = { viewModel.loadPreset(log.sourceChannel, log.sourceOrigin, log.desensitizedSnippet) },
            ) {
                Text(
                    "${log.sourceChannel.name} · ${log.sourceOrigin} (${log.skipReason})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(log.desensitizedSnippet, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}
