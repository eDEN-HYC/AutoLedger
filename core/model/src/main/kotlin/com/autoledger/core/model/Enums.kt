package com.autoledger.core.model

import kotlinx.serialization.Serializable

/**
 * 交易方向与类型。
 * REFUND 在月度统计中默认冲减原分类支出（而非虚增收入），并支持关联原订单。
 */
@Serializable
enum class TransactionType {
    EXPENSE,
    INCOME,
    REFUND,
    TRANSFER,
}

/**
 * 预授权与入账状态机（重点针对万事达境外支付）。
 * - PENDING_AUTH：预授权挂起或 $0/$1 验卡，默认不计入真实支出。
 * - SETTLED：已正式入账，计入真实支出/收入/退款。
 * - VOIDED：预授权已撤销或交易已取消，不计入统计。
 */
@Serializable
enum class TransactionStatus {
    PENDING_AUTH,
    SETTLED,
    VOIDED,
}

/**
 * 采集通道枚举。
 */
@Serializable
enum class CaptureChannel {
    ACCESSIBILITY,
    NOTIFICATION,
    SMS,
    IMAP_EMAIL,
    CSV_IMPORT,
    PDF_IMPORT,
    OCR_SCREENSHOT,
    MANUAL,
}

/**
 * 字段级来源追踪（用于四通道去重与字段融合引擎）：
 * - 商户名与商品明细：优先采信 ACCESSIBILITY / NOTIFICATION（支付 App 侧）
 * - 卡尾号、本币折算额、清算汇率与境外手续费：优先采信 IMAP_EMAIL / CSV_IMPORT / PDF_IMPORT / SMS / 银行通知
 */
@Serializable
data class FieldProvenance(
    val merchantSource: CaptureChannel? = null,
    val accountSource: CaptureChannel? = null,
    val originalAmountSource: CaptureChannel? = null,
    val billingAmountSource: CaptureChannel? = null,
    val exchangeRateSource: CaptureChannel? = null,
    val statusSource: CaptureChannel? = null,
)
