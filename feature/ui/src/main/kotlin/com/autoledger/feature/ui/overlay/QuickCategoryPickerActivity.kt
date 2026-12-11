package com.autoledger.feature.ui.overlay

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.feature.ui.components.CategoryCatalog
import com.autoledger.feature.ui.components.CategoryPreset
import com.autoledger.feature.ui.components.hyperGlassContainerColor
import com.autoledger.feature.ui.components.hyperGlassRimBorder
import com.autoledger.feature.ui.components.hyperGlassSheen
import com.autoledger.feature.ui.theme.AppearanceRepository
import com.autoledger.feature.ui.theme.AutoLedgerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 灵动岛 / 焦点通知下拉后点击「选分类」弹出的轻量透明底部选类浮层：
 * - 不进入最近任务栈，悬浮于当前应用上方，保持全应用一致的 HyperOS 毛玻璃卡片质感（含 Android 12+ 硬件窗口背景模糊与 3D 高光玻璃描边）；
 * - 一键点击任意分类立即写入数据库、同步刷新灵动岛与通知为「已归类为 xxx」并自动关闭。
 */
@AndroidEntryPoint
class QuickCategoryPickerActivity : ComponentActivity() {

    @Inject lateinit var transactionDao: TransactionDao
    @Inject lateinit var quickConfirmNotifier: QuickConfirmNotifier
    @Inject lateinit var appearanceRepository: AppearanceRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = 42
                }
            }
        }

        val txId = intent.getStringExtra(QuickCategoryActionReceiver.EXTRA_TRANSACTION_ID).orEmpty()
        val notificationId = intent.getIntExtra(
            QuickCategoryActionReceiver.EXTRA_NOTIFICATION_ID,
            QuickConfirmNotifier.DEFAULT_NOTIFICATION_ID,
        )
        val merchantName = intent.getStringExtra(QuickCategoryActionReceiver.EXTRA_MERCHANT_NAME)
            .orEmpty()
            .ifBlank { "自动记账" }
        val amountText = intent.getStringExtra(EXTRA_AMOUNT_TEXT).orEmpty()
        val currentCategoryId = intent.getStringExtra(EXTRA_CURRENT_CATEGORY_ID)

        if (txId.isBlank()) {
            finish()
            return
        }

        val expensePresets = CategoryCatalog.presets.filter {
            it.id !in setOf("refund", "transfer", "income")
        }

        setContent {
            val appearance by appearanceRepository.config.collectAsState()
            AutoLedgerTheme(appearance = appearance) {
                QuickCategoryOverlaySheet(
                    merchantName = merchantName,
                    amountText = amountText,
                    currentCategoryId = currentCategoryId,
                    presets = expensePresets,
                    onSelect = { preset ->
                        applyCategoryAndClose(
                            txId = txId,
                            notificationId = notificationId,
                            merchantName = merchantName,
                            categoryId = preset.id,
                        )
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    private fun applyCategoryAndClose(
        txId: String,
        notificationId: Int,
        merchantName: String,
        categoryId: String,
    ) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (!txId.startsWith(QuickConfirmNotifier.DEMO_TX_ID_PREFIX)) {
                    val existing = transactionDao.getById(txId)
                    if (existing != null) {
                        transactionDao.update(
                            existing.copy(
                                categoryId = categoryId,
                                updatedAtEpochMs = System.currentTimeMillis(),
                            )
                        )
                    }
                }
                quickConfirmNotifier.notifyCategoryUpdated(
                    notificationId = notificationId,
                    merchantName = merchantName,
                    categoryId = categoryId,
                )
            }
            finish()
        }
    }

    companion object {
        const val EXTRA_AMOUNT_TEXT = "extra_amount_text"
        const val EXTRA_CURRENT_CATEGORY_ID = "extra_current_category_id"

        fun createIntent(
            context: Context,
            txId: String,
            notificationId: Int,
            merchantName: String,
            amountText: String,
            currentCategoryId: String?,
        ): Intent = Intent(context, QuickCategoryPickerActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(QuickCategoryActionReceiver.EXTRA_TRANSACTION_ID, txId)
            putExtra(QuickCategoryActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(QuickCategoryActionReceiver.EXTRA_MERCHANT_NAME, merchantName)
            putExtra(EXTRA_AMOUNT_TEXT, amountText)
            putExtra(EXTRA_CURRENT_CATEGORY_ID, currentCategoryId)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCategoryOverlaySheet(
    merchantName: String,
    amountText: String,
    currentCategoryId: String?,
    presets: List<CategoryPreset>,
    onSelect: (CategoryPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(28.dp)
    val glassContainer = hyperGlassContainerColor(
        solidFallback = colors.surface,
        elevated = true,
    )
    val glassBorder = hyperGlassRimBorder(strengthMultiplier = 1.15f)
    val pillGlassBg = hyperGlassContainerColor(
        solidFallback = colors.surfaceContainerHigh,
        elevated = false,
    )
    val pillBorder = hyperGlassRimBorder(strengthMultiplier = 0.75f)

    val scrimAlpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.24f else 0.44f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .navigationBarsPadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = cardShape,
            color = glassContainer,
            border = glassBorder,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hyperGlassSheen(cardShape)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "快速选择分类",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = listOf(merchantName, amountText).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { preset ->
                        val selected = preset.id == currentCategoryId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) colors.primaryContainer.copy(alpha = 0.88f) else pillGlassBg,
                            border = pillBorder,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelect(preset) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = preset.icon,
                                    contentDescription = preset.name,
                                    tint = if (selected) colors.onPrimaryContainer else preset.color,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
