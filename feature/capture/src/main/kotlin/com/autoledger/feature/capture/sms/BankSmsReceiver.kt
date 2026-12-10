package com.autoledger.feature.capture.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CaptureSourceStatus
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.TransactionCaptureSource
import com.autoledger.feature.capture.pipeline.CaptureEventBus
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 银行动账短信预筛器：
 * 提前过滤明显非金融短信（普通联系人聊天、快递、纯验证码），避免无效内容进入规则引擎与诊断日志。
 */
object FinancialSmsPreFilter {

    private val bankShortCodes = setOf(
        "95555", "95588", "95533", "95566", "95599", "95559",
        "95508", "95528", "95558", "95561", "95595", "95568", "95577", "95511", "95580",
    )

    private val financialKeywords = listOf(
        "银行", "预授权", "预冻结", "完成扣款", "扣款", "消费", "支出", "收入", "快捷支付",
        "转账", "汇款", "转出", "转入", "跨行", "还款", "提现", "充值",
        "退款", "退货", "冲正", "入账", "尾号", "账户",
        "Mastercard", "Visa", "spent", "charged", "pre-auth", "refund",
        "USD", "SGD", "EUR", "GBP", "JPY", "HKD", "TWD", "人民币",
    )

    private val otpOnlyKeywords = listOf("验证码", "校验码", "动态码", "verification code", "one-time password")
    private val nonTransactionAdminKeywords = listOf(
        "限额", "日限额", "年限额", "非柜面", "额度调整", "信用额度", "固定额度", "临时额度",
        "办卡进度", "领卡", "办理开户", "开户", "已到达", "挂失", "余额查询", "密码修改",
    )

    fun isCandidate(sender: String, body: String): Boolean {
        val cleanSender = sender.trim()
        val lowerBody = body.lowercase()

        // 排除纯验证码短信（若同时不含动账关键词）
        if (otpOnlyKeywords.any { lowerBody.contains(it.lowercase()) } &&
            !body.contains("扣款") && !body.contains("消费") && !body.contains("预授权") && !body.contains("预冻结")
        ) {
            return false
        }

        // 排除银行限额设置、开户进度、领卡通知等非动账管理类短信（避免把「日限额5000元」误记为支出）
        if (nonTransactionAdminKeywords.any { body.contains(it) } &&
            !body.contains("完成扣款") && !body.contains("预授权冻结") && !body.contains("预冻结")
        ) {
            return false
        }

        if (bankShortCodes.any { cleanSender.endsWith(it) }) return true
        return financialKeywords.any { body.contains(it, ignoreCase = true) }
    }
}

@Singleton
class SmsCaptureSource @Inject constructor(
    private val eventBus: CaptureEventBus,
) : TransactionCaptureSource {

    override val sourceId: String = "sms_receiver"
    override val channel: CaptureChannel = CaptureChannel.SMS

    private val _status = MutableStateFlow(CaptureSourceStatus(isEnabledByUser = true))
    override val status: StateFlow<CaptureSourceStatus> = _status.asStateFlow()

    override val events: Flow<RawTransactionEvent> =
        eventBus.rawEvents.filter { it.sourceChannel == CaptureChannel.SMS }

    override suspend fun start() {
        _status.update { it.copy(isEnabledByUser = true, isRunning = it.isPermissionGranted) }
    }

    override suspend fun stop() {
        _status.update { it.copy(isEnabledByUser = false, isRunning = false) }
    }

    fun updatePermissionState(granted: Boolean) {
        _status.update {
            it.copy(
                isPermissionGranted = granted,
                isRunning = granted && it.isEnabledByUser,
                diagnosticMessage = if (granted) "银行短信监听就绪" else "缺少 SMS 接收/读取权限",
            )
        }
    }

    internal fun onSmsCaptured(epochMs: Long) {
        _status.update { it.copy(lastEventEpochMs = epochMs) }
    }
}

/**
 * 通道 3：银行动账短信实时广播接收器。
 * 关键细节：银行动账短信（如招行万事达境外预授权）常超过 70 字拆分为多条 PDU，
 * 必须按发件号码将同批次 PDU 拼接还原为完整正文后再交给规则引擎！
 */
@AndroidEntryPoint
class BankSmsReceiver : BroadcastReceiver() {

    @Inject lateinit var coordinator: CapturePipelineCoordinator
    @Inject lateinit var smsCaptureSource: SmsCaptureSource
    @Inject lateinit var smsDedupStore: SmsDeduplicationStore

    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!smsCaptureSource.status.value.isEnabledByUser) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        // 按发件人拼接长短信的多段 PDU
        val groupedBodies = LinkedHashMap<String, StringBuilder>()
        val groupedTimestamps = LinkedHashMap<String, Long>()
        for (sms in messages) {
            val sender = sms.originatingAddress?.trim().orEmpty()
            val bodyPart = sms.messageBody.orEmpty()
            groupedBodies.getOrPut(sender) { StringBuilder() }.append(bodyPart)
            groupedTimestamps.putIfAbsent(sender, sms.timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis())
        }

        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                for ((sender, bodyBuilder) in groupedBodies) {
                    val fullBody = bodyBuilder.toString().trim()
                    if (fullBody.isBlank()) continue
                    if (!FinancialSmsPreFilter.isCandidate(sender, fullBody)) continue

                    val timestamp = groupedTimestamps[sender] ?: System.currentTimeMillis()
                    if (smsDedupStore.isDuplicate(null, sender, timestamp, fullBody)) continue

                    val event = RawTransactionEvent(
                        sourceChannel = CaptureChannel.SMS,
                        sourceHash = SourceHashGenerator.forSms(sender, timestamp, fullBody),
                        sourceOrigin = sender,
                        capturedAtEpochMs = timestamp,
                        rawBody = fullBody,
                    )
                    coordinator.processEvent(event)
                    smsDedupStore.markProcessed(null, sender, timestamp, fullBody)
                    smsCaptureSource.onSmsCaptured(timestamp)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
