package com.autoledger.feature.ui.overlay

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.Money
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.feature.capture.pipeline.CaptureEventBus
import com.autoledger.feature.ui.components.CategoryCatalog
import com.autoledger.feature.ui.components.DisplayLabels
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class QuickConfirmBannerState(
    val transaction: Transaction,
    val badgeText: String,
)

/**
 * 交易捕获即时反馈器：
 * - 应用在前台时通过 Compose 悬浮确认卡片即时展示；
 * - 应用在后台时发出高可读性本地通知（展示商户、原币/本币双金额、预授权/已入账状态与渠道来源）。
 */
@Singleton
class QuickConfirmNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eventBus: CaptureEventBus,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collectJob: Job? = null

    private val _activeBanner = MutableStateFlow<QuickConfirmBannerState?>(null)
    val activeBanner: StateFlow<QuickConfirmBannerState?> = _activeBanner.asStateFlow()

    fun startObserving() {
        if (collectJob?.isActive == true) return
        ensureChannel()
        collectJob = scope.launch {
            eventBus.fusionOutcomes.collect { outcome ->
                val banner = when (outcome) {
                    is FusionOutcome.Created -> QuickConfirmBannerState(
                        transaction = outcome.transaction,
                        badgeText = if (outcome.transaction.status == TransactionStatus.PENDING_AUTH) {
                            "已捕获预授权（不计支出）"
                        } else {
                            "已自动记账"
                        },
                    )
                    is FusionOutcome.Merged -> QuickConfirmBannerState(
                        transaction = outcome.transaction,
                        badgeText = "已跨通道合并去重",
                    )
                    is FusionOutcome.SettledPreAuth -> QuickConfirmBannerState(
                        transaction = outcome.transaction,
                        badgeText = "预授权已核销入账",
                    )
                    is FusionOutcome.DuplicateIgnored, is FusionOutcome.Skipped -> null
                } ?: return@collect

                _activeBanner.value = banner
                postQuickConfirmNotification(banner)
            }
        }
    }

    fun dismissBanner() {
        _activeBanner.value = null
    }

    /**
     * 发送一条示例交易通知到小米超级岛 / Android 实时更新胶囊，便于在设置页一键验证效果。
     */
    fun postTestHyperIsland() {
        ensureChannel()
        val now = System.currentTimeMillis()
        val demoTx = Transaction(
            id = "hyper_island_demo_$now",
            txType = TransactionType.EXPENSE,
            status = TransactionStatus.SETTLED,
            occurredAtEpochMs = now,
            originalAmount = Money(minorUnits = 2850L, currencyCode = "CNY"),
            billingAmount = Money(minorUnits = 2850L, currencyCode = "CNY"),
            accountIdentifier = "WECHAT_BALANCE",
            merchantName = "瑞幸咖啡",
            primarySourceChannel = CaptureChannel.NOTIFICATION,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val banner = QuickConfirmBannerState(
            transaction = demoTx,
            badgeText = "已自动记账",
        )
        _activeBanner.value = banner
        postQuickConfirmNotification(banner)
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动记账捕获确认（灵动岛）",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "在小米超级岛 / 灵动岛与通知栏展示最新捕获或核销的交易记录"
        }
        manager.createNotificationChannel(channel)
    }

    private fun postQuickConfirmNotification(banner: QuickConfirmBannerState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val tx = banner.transaction
        val primaryMoney = tx.billingAmount ?: tx.originalAmount
        val sign = when (tx.txType) {
            TransactionType.EXPENSE -> "-"
            TransactionType.INCOME, TransactionType.REFUND -> "+"
            TransactionType.TRANSFER -> ""
        }
        val shortChipText = if (primaryMoney.currencyCode == "CNY") {
            "$sign¥${CurrencyMinorUnit.toBigDecimal(primaryMoney.minorUnits, "CNY").toPlainString()}"
        } else {
            "$sign${primaryMoney.toPlainString()}"
        }
        val amountText = buildString {
            append(shortChipText)
            if (tx.billingAmount != null && tx.billingAmount!!.currencyCode != tx.originalAmount.currencyCode) {
                append(" (${tx.originalAmount.toPlainString()})")
            }
        }
        val merchant = tx.merchantName.ifBlank { "未命名商户" }
        val resolvedCategory = CategoryCatalog.resolveFor(tx)
        val categorySuffix = if (tx.txType == TransactionType.EXPENSE) {
            if (resolvedCategory.id == "other") "未分类(点下方选分类)" else "分类：${resolvedCategory.name}"
        } else {
            DisplayLabels.channel(tx.primarySourceChannel)
        }
        val title = "${banner.badgeText} · $merchant"
        val detail = "$amountText · ${DisplayLabels.account(tx.accountIdentifier)} · $categorySuffix"
        val accentHex = when {
            tx.status == TransactionStatus.PENDING_AUTH -> "#F59E0B"
            tx.txType == TransactionType.REFUND -> "#0D9488"
            tx.txType == TransactionType.INCOME -> "#10B981"
            else -> "#0A84FF"
        }

        val notificationId = notificationIdFor(tx.id)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_LEDGER_TX_ID, tx.id)
        }
        val contentPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                notificationId,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val islandActions = if (tx.txType == TransactionType.EXPENSE) {
            buildHyperIslandCategoryActions(
                txId = tx.id,
                merchantName = merchant,
                amountText = amountText,
                currentCategoryId = resolvedCategory.id,
                notificationId = notificationId,
            )
        } else {
            emptyList()
        }

        val islandExtras = XiaomiHyperIslandHelper.buildIslandExtras(
            context = context,
            badgeText = banner.badgeText,
            merchantTitle = merchant,
            amountText = amountText,
            detailContent = detail,
            shortChipText = shortChipText,
            accentColorHex = accentHex,
            actions = islandActions,
            islandTimeoutSec = if (tx.txType == TransactionType.EXPENSE) 30 else 12,
        )

        val smallIconRes = context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_menu_edit
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIconRes)
            .setContentTitle(title)
            .setContentText(detail)
            .setTicker("${banner.badgeText} $merchant $shortChipText")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setTimeoutAfter(if (tx.txType == TransactionType.EXPENSE) 60_000L else 15_000L)
            .apply { if (contentPendingIntent != null) setContentIntent(contentPendingIntent) }
            .addExtras(islandExtras)

        // 所有支出记账通知均附带「1 个高频快捷分类 + 选分类（毛玻璃全部分类浮层）」，兼容小米超级岛与通知栏 2 按钮上限
        if (tx.txType == TransactionType.EXPENSE) {
            attachQuickCategoryActions(
                builder = builder,
                txId = tx.id,
                merchantName = merchant,
                amountText = amountText,
                currentCategoryId = resolvedCategory.id,
                notificationId = notificationId,
            )
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    /**
     * 通知栏或灵动岛快速选择分类后的即时反馈：就地更新通知与灵动岛为「已归类为 xxx」，4 秒后自动收起。
     */
    fun notifyCategoryUpdated(
        notificationId: Int,
        merchantName: String,
        categoryId: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel()
        val preset = CategoryCatalog.byId(categoryId)
        val safeMerchant = merchantName.ifBlank { "自动记账" }
        val updatedIslandExtras = XiaomiHyperIslandHelper.buildIslandExtras(
            context = context,
            badgeText = "已归类",
            merchantTitle = safeMerchant,
            amountText = preset.name,
            detailContent = "$safeMerchant · 已归类为「${preset.name}」",
            shortChipText = preset.name,
            accentColorHex = "#10B981",
            actions = emptyList(),
            islandTimeoutSec = 4,
        )
        val smallIconRes = context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_menu_edit
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIconRes)
            .setContentTitle("已归类为「${preset.name}」")
            .setContentText("$safeMerchant · 分类已同步保存")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(4_000L)
            .addExtras(updatedIslandExtras)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    private fun buildHyperIslandCategoryActions(
        txId: String,
        merchantName: String,
        amountText: String,
        currentCategoryId: String,
        notificationId: Int,
    ): List<IslandActionItem> {
        // 小米超级岛 / 焦点通知下拉卡片最多稳定展示 2 个按钮：
        // 按钮 1 为最高频快捷分类（自动避开当前已归类），按钮 2 为「选分类」弹出毛玻璃全部分类浮层，确保不被系统截断。
        val quickButtonCandidates = listOf(
            "food" to "餐饮",
            "shopping" to "购物",
            "transport" to "交通",
            "life" to "生活",
        )
        val topQuick = quickButtonCandidates.first { it.first != currentCategoryId }

        val quickIntent = Intent(context, QuickCategoryActionReceiver::class.java).apply {
            action = QuickCategoryActionReceiver.ACTION_SELECT_CATEGORY
            putExtra(QuickCategoryActionReceiver.EXTRA_TRANSACTION_ID, txId)
            putExtra(QuickCategoryActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(QuickCategoryActionReceiver.EXTRA_CATEGORY_ID, topQuick.first)
            putExtra(QuickCategoryActionReceiver.EXTRA_MERCHANT_NAME, merchantName)
        }
        val quickPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 1,
            quickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val pickerIntent = QuickCategoryPickerActivity.createIntent(
            context = context,
            txId = txId,
            notificationId = notificationId,
            merchantName = merchantName,
            amountText = amountText,
            currentCategoryId = currentCategoryId,
        )
        val pickerPendingIntent = PendingIntent.getActivity(
            context,
            notificationId * 10 + 8,
            pickerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return listOf(
            IslandActionItem(
                key = "miui.focus.action_cat_1",
                title = topQuick.second,
                pendingIntent = quickPendingIntent,
                isPrimary = false,
            ),
            IslandActionItem(
                key = "miui.focus.action_cat_more",
                title = "选分类",
                pendingIntent = pickerPendingIntent,
                isPrimary = true,
            ),
        )
    }

    private fun attachQuickCategoryActions(
        builder: NotificationCompat.Builder,
        txId: String,
        merchantName: String,
        amountText: String,
        currentCategoryId: String,
        notificationId: Int,
    ) {
        val quickButtonCandidates = listOf(
            "food" to "餐饮",
            "shopping" to "购物",
            "transport" to "交通",
            "life" to "生活",
        )
        val topQuick = quickButtonCandidates.first { it.first != currentCategoryId }

        // 按钮 1：最高频一键静默归类
        val quickIntent = Intent(context, QuickCategoryActionReceiver::class.java).apply {
            action = QuickCategoryActionReceiver.ACTION_SELECT_CATEGORY
            putExtra(QuickCategoryActionReceiver.EXTRA_TRANSACTION_ID, txId)
            putExtra(QuickCategoryActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(QuickCategoryActionReceiver.EXTRA_CATEGORY_ID, topQuick.first)
            putExtra(QuickCategoryActionReceiver.EXTRA_MERCHANT_NAME, merchantName)
        }
        val quickPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 1,
            quickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(0, topQuick.second, quickPendingIntent)

        // 按钮 2：弹出 HyperOS 毛玻璃全部分类浮层（11 个支出分类一键选择，不被系统 2 按钮上限截断）
        val pickerIntent = QuickCategoryPickerActivity.createIntent(
            context = context,
            txId = txId,
            notificationId = notificationId,
            merchantName = merchantName,
            amountText = amountText,
            currentCategoryId = currentCategoryId,
        )
        val pickerPendingIntent = PendingIntent.getActivity(
            context,
            notificationId * 10 + 8,
            pickerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(0, "选分类", pickerPendingIntent)

        // 按钮 3（在支持 3 按钮的普通通知展开态额外保留内联快捷输入）
        val remoteInput = RemoteInput.Builder(QuickCategoryActionReceiver.KEY_CATEGORY_INPUT)
            .setLabel("输入或选择分类")
            .setChoices(QuickCategoryActionReceiver.QUICK_CATEGORY_CHOICES)
            .setAllowFreeFormInput(true)
            .build()
        val inlineIntent = Intent(context, QuickCategoryActionReceiver::class.java).apply {
            action = QuickCategoryActionReceiver.ACTION_SELECT_CATEGORY
            putExtra(QuickCategoryActionReceiver.EXTRA_TRANSACTION_ID, txId)
            putExtra(QuickCategoryActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(QuickCategoryActionReceiver.EXTRA_MERCHANT_NAME, merchantName)
        }
        val inlineFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val inlinePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 9,
            inlineIntent,
            inlineFlags,
        )
        val inlineAction = NotificationCompat.Action.Builder(0, "快速输入", inlinePendingIntent)
            .addRemoteInput(remoteInput)
            .setShowsUserInterface(false)
            .build()
        builder.addAction(inlineAction)
    }

    private fun notificationIdFor(txId: String): Int =
        DEFAULT_NOTIFICATION_ID + ((txId.hashCode() and 0x7FFFFFFF) % 1000)

    companion object {
        const val CHANNEL_ID = "autoledger_capture_island_v2"
        const val DEFAULT_NOTIFICATION_ID = 202601
        const val DEMO_TX_ID_PREFIX = "hyper_island_demo_"
        const val EXTRA_OPEN_LEDGER_TX_ID = "extra_open_ledger_tx_id"
    }
}
