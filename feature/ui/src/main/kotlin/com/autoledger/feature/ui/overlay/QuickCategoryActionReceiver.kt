package com.autoledger.feature.ui.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.feature.ui.components.CategoryCatalog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 通知栏一键快速归类广播接收器：
 * - 支持直接点击通知上的高频分类快捷按钮（如「餐饮」「购物」）；
 * - 支持通过「选分类」RemoteInput 内联下拉选项芯片（全部 10 个支出分类）或自定义输入，
 *   无需打开 App 即可实时更新本地数据库中的交易分类并刷新通知反馈。
 */
@AndroidEntryPoint
class QuickCategoryActionReceiver : BroadcastReceiver() {

    @Inject lateinit var transactionDao: TransactionDao
    @Inject lateinit var quickConfirmNotifier: QuickConfirmNotifier

    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null || intent.action != ACTION_SELECT_CATEGORY) return
        val txId = intent.getStringExtra(EXTRA_TRANSACTION_ID)?.takeIf { it.isNotBlank() } ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, QuickConfirmNotifier.DEFAULT_NOTIFICATION_ID)
        val fallbackMerchant = intent.getStringExtra(EXTRA_MERCHANT_NAME).orEmpty()

        val rawChoice = intent.getStringExtra(EXTRA_CATEGORY_ID)
            ?: RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CATEGORY_INPUT)?.toString()
        val resolvedCategoryId = resolveCategoryId(rawChoice) ?: return

        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                if (txId.startsWith(QuickConfirmNotifier.DEMO_TX_ID_PREFIX)) {
                    quickConfirmNotifier.notifyCategoryUpdated(
                        notificationId = notificationId,
                        merchantName = fallbackMerchant.ifBlank { "瑞幸咖啡" },
                        categoryId = resolvedCategoryId,
                    )
                    return@launch
                }

                val existing = transactionDao.getById(txId)
                if (existing != null) {
                    val updated = existing.copy(
                        categoryId = resolvedCategoryId,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    )
                    transactionDao.update(updated)
                    quickConfirmNotifier.notifyCategoryUpdated(
                        notificationId = notificationId,
                        merchantName = updated.merchantName.ifBlank { fallbackMerchant },
                        categoryId = resolvedCategoryId,
                    )
                    Log.i(TAG, "Quick categorized tx=$txId -> $resolvedCategoryId")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to update category from notification", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "QuickCategoryAction"

        const val ACTION_SELECT_CATEGORY = "com.autoledger.action.QUICK_SELECT_CATEGORY"
        const val EXTRA_TRANSACTION_ID = "extra_tx_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_CATEGORY_ID = "extra_category_id"
        const val EXTRA_MERCHANT_NAME = "extra_merchant_name"
        const val KEY_CATEGORY_INPUT = "key_quick_category_input"

        val QUICK_CATEGORY_CHOICES: Array<CharSequence> = arrayOf(
            "餐饮美食",
            "日用购物",
            "生活服务",
            "交通出行",
            "数码订阅",
            "AI",
            "娱乐游戏",
            "居住水电",
            "医疗健康",
            "旅行住宿",
            "其他消费",
        )

        /**
         * 将通知按钮传回的分类 ID、RemoteInput 选项芯片或用户输入文本解析为标准 categoryId。
         */
        fun resolveCategoryId(rawInput: String?): String? {
            val cleaned = rawInput?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val lower = cleaned.lowercase()

            CategoryCatalog.presets.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) || it.name == cleaned
            }?.let { return it.id }

            return when {
                lower.contains("餐饮") || lower.contains("美食") || lower.contains("吃") || lower.contains("饭") || lower.contains("食") -> "food"
                lower.contains("购物") || lower.contains("日用") || lower.contains("买") -> "shopping"
                lower.contains("生活") || lower.contains("洗衣") || lower.contains("快递") || lower.contains("校园") -> "life"
                lower.contains("交通") || lower.contains("出行") || lower.contains("打车") || lower.contains("地铁") || lower.contains("公交") -> "transport"
                lower.contains("ai") || lower.contains("人工智能") || lower.contains("gpt") || lower.contains("gemini") -> "ai"
                lower.contains("数码") || lower.contains("订阅") || lower.contains("云") || lower.contains("会员") -> "digital"
                lower.contains("娱乐") || lower.contains("游戏") || lower.contains("电影") -> "entertainment"
                lower.contains("水电") || lower.contains("居住") || lower.contains("房租") || lower.contains("话费") || lower.contains("电费") -> "housing"
                lower.contains("医疗") || lower.contains("健康") || lower.contains("医院") || lower.contains("药") -> "health"
                lower.contains("旅行") || lower.contains("住宿") || lower.contains("酒店") || lower.contains("机票") -> "travel"
                lower.contains("其他") -> "other"
                else -> null
            }
        }
    }
}
