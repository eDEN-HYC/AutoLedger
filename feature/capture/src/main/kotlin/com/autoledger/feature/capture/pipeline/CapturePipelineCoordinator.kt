package com.autoledger.feature.capture.pipeline

import android.util.Log
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 实时采集管线调度器：
 * - 串行化消费 CaptureEventBus 中的 RawTransactionEvent（使用 Mutex 保证同毫秒到达的
 *   「无障碍 + 通知 + 银行短信」严格按序进入去重融合器，彻底消除并发竞态导致重复建单）。
 */
@Singleton
class CapturePipelineCoordinator @Inject constructor(
    private val eventBus: CaptureEventBus,
    private val fusionEngine: TransactionFusionEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ingestMutex = Mutex()

    @Volatile
    private var collectorJob: Job? = null

    fun startIfNeeded() {
        if (collectorJob?.isActive == true) return
        collectorJob = scope.launch {
            eventBus.rawEvents.collect { event ->
                processEvent(event)
            }
        }
    }

    /**
     * 供 BroadcastReceiver.goAsync() 或 WorkManager 直接同步等待单条事件处理完成。
     */
    suspend fun processEvent(event: RawTransactionEvent): FusionOutcome =
        ingestMutex.withLock {
            val outcome = fusionEngine.ingest(event)
            runCatching {
                val summary = when (outcome) {
                    is FusionOutcome.Created -> "CREATED id=${outcome.transaction.id} merchant=${outcome.transaction.merchantName} amt=${outcome.transaction.originalAmount.toPlainString()}"
                    is FusionOutcome.Merged -> "MERGED id=${outcome.transaction.id} merchant=${outcome.transaction.merchantName}"
                    is FusionOutcome.SettledPreAuth -> "SETTLED_PREAUTH id=${outcome.transaction.id} merchant=${outcome.transaction.merchantName}"
                    is FusionOutcome.DuplicateIgnored -> "DUPLICATE_IGNORED hash=${outcome.sourceHash.take(12)}"
                    is FusionOutcome.Skipped -> "SKIPPED reason=${outcome.reason}"
                }
                Log.i("AutoLedgerA11y", "PIPELINE ch=${event.sourceChannel} origin=${event.sourceOrigin} -> $summary")
            }
            eventBus.emitOutcome(outcome)
            outcome
        }
}
