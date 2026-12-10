package com.autoledger.app

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.MerchantCategoryClassifier
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import com.autoledger.feature.ui.overlay.QuickConfirmNotifier
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class AutoLedgerApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var pipelineCoordinator: CapturePipelineCoordinator
    @Inject lateinit var quickConfirmNotifier: QuickConfirmNotifier
    @Inject lateinit var transactionDao: TransactionDao

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        pipelineCoordinator.startIfNeeded()
        quickConfirmNotifier.startObserving()
        repairMisclassifiedMerchantRecharges()
    }

    /**
     * 幂等修复历史版本因「商品说明含充值」被误判为 TRANSFER 的第三方商户充值支出（如趣智校园、校园卡/话费/水电充值等）。
     * 严格排除真正的自有账户内部互转（零钱/余额宝/支付宝余额/信用卡或花呗还款/银行互转/提现）。
     */
    private fun repairMisclassifiedMerchantRecharges() {
        appScope.launch {
            runCatching {
                val ownTransferKeywords = listOf(
                    "零钱", "余额宝", "支付宝", "微信", "花呗", "信用卡", "借呗",
                    "银行", "储蓄卡", "账户互转", "内部互转", "提现", "还款",
                    "转账", "转入", "转出", "资金归集",
                )
                val transfers = transactionDao.findAllTransfers()
                val now = System.currentTimeMillis()
                var fixedCount = 0
                for (tx in transfers) {
                    val merchant = tx.merchantName.trim()
                    if (merchant.isBlank()) continue
                    val combined = "$merchant ${tx.itemDescription}"
                    if (ownTransferKeywords.any { combined.contains(it) }) continue
                    val isMerchantRecharge = merchant.contains("趣智") ||
                        tx.itemDescription.contains("趣智") ||
                        merchant.contains("充值") ||
                        tx.itemDescription.contains("充值")
                    if (!isMerchantRecharge) continue

                    val classified = MerchantCategoryClassifier.classify(
                        txType = TransactionType.EXPENSE,
                        merchantName = tx.merchantName,
                        itemDescription = tx.itemDescription,
                        note = tx.note,
                    )
                    transactionDao.update(
                        tx.copy(
                            txType = TransactionType.EXPENSE,
                            categoryId = classified.categoryId,
                            updatedAtEpochMs = now,
                        )
                    )
                    fixedCount++
                }
                if (fixedCount > 0) {
                    Log.i("AutoLedgerApp", "Repaired $fixedCount misclassified merchant recharge TRANSFER -> EXPENSE")
                }
            }
        }
    }
}
