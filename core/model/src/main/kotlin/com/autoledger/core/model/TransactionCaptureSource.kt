package com.autoledger.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 可插拔的数据采集源统一接口。
 * 便于独立开关无障碍 / 通知监听 / 短信 / IMAP / CSV / OCR，也方便未来扩展新采集源。
 */
interface TransactionCaptureSource {
    /** 采集源唯一标识（如 "accessibility_wechat_alipay", "notification_listener", "sms_receiver", "imap_sync"） */
    val sourceId: String

    /** 所属采集通道 */
    val channel: CaptureChannel

    /** 实时运行与权限健康状态 */
    val status: StateFlow<CaptureSourceStatus>

    /** 产出的标准化原始事件流 */
    val events: Flow<RawTransactionEvent>

    /** 启动或启用采集源 */
    suspend fun start()

    /** 停止或暂停采集源 */
    suspend fun stop()
}

data class CaptureSourceStatus(
    val isEnabledByUser: Boolean = false,
    val isPermissionGranted: Boolean = false,
    val isRunning: Boolean = false,
    val lastEventEpochMs: Long? = null,
    val diagnosticMessage: String? = null,
)
