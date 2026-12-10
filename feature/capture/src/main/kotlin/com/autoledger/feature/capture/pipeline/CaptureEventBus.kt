package com.autoledger.feature.capture.pipeline

import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.rules.fusion.FusionOutcome
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 进程内统一事件总线：
 * 解耦系统组件（NotificationListenerService / AccessibilityService / BroadcastReceiver / WorkManager）
 * 与融合入库引擎，避免因服务生命周期波动丢失事件。
 */
@Singleton
class CaptureEventBus @Inject constructor() {

    private val _rawEvents = MutableSharedFlow<RawTransactionEvent>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val rawEvents: SharedFlow<RawTransactionEvent> = _rawEvents.asSharedFlow()

    private val _fusionOutcomes = MutableSharedFlow<FusionOutcome>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val fusionOutcomes: SharedFlow<FusionOutcome> = _fusionOutcomes.asSharedFlow()

    fun emitRaw(event: RawTransactionEvent): Boolean = _rawEvents.tryEmit(event)

    suspend fun emitRawSuspend(event: RawTransactionEvent) {
        _rawEvents.emit(event)
    }

    suspend fun emitOutcome(outcome: FusionOutcome) {
        _fusionOutcomes.emit(outcome)
    }
}
