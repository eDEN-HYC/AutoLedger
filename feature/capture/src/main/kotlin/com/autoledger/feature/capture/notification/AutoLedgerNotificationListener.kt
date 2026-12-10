package com.autoledger.feature.capture.notification

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CaptureSourceStatus
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.TransactionCaptureSource
import com.autoledger.feature.capture.pipeline.CaptureEventBus
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 通知栏采集源控制器（可插拔 TransactionCaptureSource 实现，支持动态开关与监听包名管理）。
 */
@Singleton
class NotificationCaptureSource @Inject constructor(
    private val eventBus: CaptureEventBus,
) : TransactionCaptureSource {

    override val sourceId: String = "notification_listener"
    override val channel: CaptureChannel = CaptureChannel.NOTIFICATION

    private val _status = MutableStateFlow(CaptureSourceStatus(isEnabledByUser = true))
    override val status: StateFlow<CaptureSourceStatus> = _status.asStateFlow()

    override val events: Flow<RawTransactionEvent> =
        eventBus.rawEvents.filter { it.sourceChannel == CaptureChannel.NOTIFICATION }

    /** 默认高价值支付/银行/钱包包名白名单，可在运行时动态追加新发卡行 App */
    @Volatile
    var monitoredPackages: Set<String> = DEFAULT_MONITORED_PACKAGES

    override suspend fun start() {
        _status.update { it.copy(isEnabledByUser = true) }
    }

    override suspend fun stop() {
        _status.update { it.copy(isEnabledByUser = false) }
    }

    internal fun onListenerConnectedChanged(connected: Boolean) {
        _status.update {
            it.copy(
                isPermissionGranted = connected,
                isRunning = connected && it.isEnabledByUser,
                diagnosticMessage = if (connected) "通知监听运行中" else "通知监听未连接",
            )
        }
    }

    internal fun onEventDispatched(epochMs: Long) {
        _status.update { it.copy(lastEventEpochMs = epochMs) }
    }

    companion object {
        /** 默认专注微信与支付宝，避免银行 App 将零钱提现/账户互转重复记为收入或支出 */
        val DEFAULT_MONITORED_PACKAGES: Set<String> = setOf(
            "com.tencent.mm",
            "com.eg.android.AlipayGphone",
        )

        /** 电商平台仅放行退款相关通知（拼多多 / 淘宝 / 天猫 / 京东），严格过滤营销/物流噪音 */
        val ECOMMERCE_REFUND_PACKAGES: Set<String> = setOf(
            "com.xunmeng.pinduoduo",
            "com.taobao.taobao",
            "com.tmall.wireless",
            "com.jingdong.app.mall",
        )
    }
}

/**
 * 钱包提现/充值跨 App 通知关联守卫（纯 JVM 可测）：
 * 微信/支付宝发起「零钱提现」「零钱充值」时，自身通知往往不含金额（如仅提示「零钱提现发起」），
 * 随后几秒内银行 App 会推送「收款人民币 X.XX」。
 * 即使后续手动开启了银行 App 监听，也通过 90 秒时间窗抑制该笔银行侧收款通知，防止将提现误记为收入。
 */
internal object NotificationWalletTransferGuard {

    private const val CORRELATION_WINDOW_MS = 90_000L
    private val walletPackages = setOf("com.tencent.mm", "com.eg.android.AlipayGphone")
    private val walletTransferSignalKeywords = listOf(
        "零钱提现", "提现发起", "提现已到账", "提现到账", "零钱充值", "充值完成",
        "余额提现", "余额充值", "转出到银行卡", "转账到银行卡", "余额宝转出", "零钱通转出",
    )
    private val bankCreditKeywords = listOf("收款", "入账", "存入", "到账", "收入")

    @Volatile
    private var lastWalletTransferEpochMs: Long = 0L

    fun recordIfWalletTransferSignal(packageName: String, title: String, body: String, epochMs: Long): Boolean {
        if (packageName !in walletPackages) return false
        val combined = "$title\n$body"
        if (walletTransferSignalKeywords.any { combined.contains(it) }) {
            lastWalletTransferEpochMs = epochMs
            return true
        }
        return false
    }

    fun shouldSuppressBankCreditNotification(packageName: String, title: String, body: String, epochMs: Long): Boolean {
        if (packageName in walletPackages) return false
        val lastSignal = lastWalletTransferEpochMs
        if (lastSignal <= 0L) return false
        val delta = epochMs - lastSignal
        if (delta < -5_000L || delta > CORRELATION_WINDOW_MS) return false
        val combined = "$title\n$body"
        return bankCreditKeywords.any { combined.contains(it) }
    }

    internal fun resetForTest() {
        lastWalletTransferEpochMs = 0L
    }
}

/**
 * 通道 1：系统通知监听服务。
 * - 自动过滤 Group Summary 分组摘要（防止微信/银行折叠通知造成误判或噪音）。
 * - 优先提取 EXTRA_BIG_TEXT 与 InboxStyle 多行文本，避免长通知被截断丢失金额。
 */
@AndroidEntryPoint
class AutoLedgerNotificationListener : NotificationListenerService() {

    @Inject lateinit var eventBus: CaptureEventBus
    @Inject lateinit var coordinator: CapturePipelineCoordinator
    @Inject lateinit var captureSource: NotificationCaptureSource

    override fun onListenerConnected() {
        super.onListenerConnected()
        coordinator.startIfNeeded()
        captureSource.onListenerConnectedChanged(true)
        Log.i(TAG, "onListenerConnected: AutoLedgerNotificationListener bound")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        captureSource.onListenerConnectedChanged(false)
        Log.w(TAG, "onListenerDisconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val status = captureSource.status.value
        if (!status.isEnabledByUser) return

        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return
        val isCorePaymentPkg = pkg in captureSource.monitoredPackages
        val isEcommerceRefundPkg = pkg in NotificationCaptureSource.ECOMMERCE_REFUND_PACKAGES
        if (!isCorePaymentPkg && !isEcommerceRefundPkg) return

        val notification = sbn.notification ?: return
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (isOngoing) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            .ifBlank { extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty() }
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val ticker = notification.tickerText?.toString()?.trim().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        // 兼容微信/支付宝在 Android 12+ 使用 MessagingStyle 投递的通知正文
        @Suppress("DEPRECATION")
        val messagingText = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Bundle }
            ?.mapNotNull { msg ->
                val text = msg.getCharSequence("text")?.toString()?.trim().orEmpty()
                val sender = msg.getCharSequence("sender")?.toString()?.trim().orEmpty()
                when {
                    text.isBlank() -> null
                    sender.isNotBlank() && !text.startsWith(sender) -> "$sender：$text"
                    else -> text
                }
            }
            ?.lastOrNull()
            .orEmpty()

        val primaryBody = when {
            bigText.isNotBlank() -> bigText
            messagingText.isNotBlank() -> messagingText
            textLines.isNotEmpty() -> textLines.joinToString("\n")
            normalText.isNotBlank() -> normalText
            ticker.isNotBlank() -> ticker
            else -> subText
        }
        val body = buildString {
            append(primaryBody)
            if (ticker.isNotBlank() && !primaryBody.contains(ticker) && !title.contains(ticker) && AMOUNT_HINT_REGEX.containsMatchIn(ticker)) {
                if (isNotEmpty()) append('\n')
                append(ticker)
            }
        }.trim()

        if (body.isBlank() && title.isBlank()) return

        // 电商平台通知只放行明确的退款/退货消息，其余营销/物流/促销通知直接丢弃
        if (isEcommerceRefundPkg && !isCorePaymentPkg) {
            val combinedEcommerce = "$title\n$body"
            val hasRefundKeyword = ECOMMERCE_REFUND_KEYWORDS.any { combinedEcommerce.contains(it) }
            val hasPromoNoise = ECOMMERCE_PROMO_NOISE.any { combinedEcommerce.contains(it) }
            if (!hasRefundKeyword || hasPromoNoise) return
        }

        // 仅过滤真正的折叠多条摘要通知；若某国产 ROM 将单条带金额的支付通知打了 GROUP_SUMMARY 标记，仍允许放行（下游 10s 指纹与 5 分钟融合窗口保证不重复）
        if (isGroupSummary) {
            val combined = "$title\n$body"
            val looksFoldedSummary = FOLDED_SUMMARY_REGEX.containsMatchIn(combined) || !AMOUNT_HINT_REGEX.containsMatchIn(combined)
            if (looksFoldedSummary) {
                Log.i(TAG, "NOTIF_SKIP_SUMMARY pkg=$pkg title=${title.take(30)} body=${body.replace('\n', ' ').take(80)}")
                return
            }
        }

        val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (NotificationWalletTransferGuard.recordIfWalletTransferSignal(pkg, title, body, postTime)) {
            Log.i(TAG, "NOTIF_WALLET_TRANSFER_SIGNAL pkg=$pkg title=${title.take(30)} body=${body.replace('\n', ' ').take(80)}")
        }
        if (NotificationWalletTransferGuard.shouldSuppressBankCreditNotification(pkg, title, body, postTime)) {
            Log.i(TAG, "NOTIF_SUPPRESSED_WALLET_TRANSFER pkg=$pkg title=${title.take(30)} body=${body.replace('\n', ' ').take(100)}")
            return
        }
        Log.i(
            TAG,
            "NOTIF pkg=$pkg summary=$isGroupSummary ch=${notification.channelId ?: ""} title=${title.take(40)} body=${body.replace('\n', ' ').take(140)}"
        )
        val sourceHash = SourceHashGenerator.forNotification(
            packageName = pkg,
            postTimeEpochMs = postTime,
            title = title,
            body = body,
        )

        val rawEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.NOTIFICATION,
            sourceHash = sourceHash,
            sourceOrigin = pkg,
            capturedAtEpochMs = postTime,
            rawTitle = title,
            rawBody = body,
            extras = mapOf(
                "notificationId" to sbn.id.toString(),
                "channelId" to (notification.channelId ?: ""),
            ),
        )

        coordinator.startIfNeeded()
        if (eventBus.emitRaw(rawEvent)) {
            captureSource.onEventDispatched(postTime)
        }
    }

    private companion object {
        const val TAG = "AutoLedgerNotif"
        val AMOUNT_HINT_REGEX = Regex("(?:[¥￥]|\\d+(?:\\.\\d{1,2})?\\s?元)")
        val FOLDED_SUMMARY_REGEX = Regex("(?:收到\\d+条|个联系人发来|发来\\d+条)")
        val ECOMMERCE_REFUND_KEYWORDS = listOf("退款", "退货", "退回", "极速退款", "原路退回")
        val ECOMMERCE_PROMO_NOISE = listOf("红包", "优惠券", "立减金", "免单", "抽奖", "直播", "秒杀", "领现金")
    }
}
