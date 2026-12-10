package com.autoledger.core.model

import java.math.BigDecimal

/**
 * 统一事件总线原始事件：
 * 所有 TransactionCaptureSource（无障碍、通知、短信、IMAP、CSV/PDF、OCR）均向融合引擎提交此结构。
 */
data class RawTransactionEvent(
    /** 采集通道 */
    val sourceChannel: CaptureChannel,
    /**
     * 幂等去重指纹（例如：SHA-256(channel + packageName/sender + normalizedText + timeBucket)），
     * 防止无障碍页面刷新、通知重发或重复导入导致重复入账。
     */
    val sourceHash: String,
    /** 来源 App 包名、短信发件号码或邮箱发件人 */
    val sourceOrigin: String,
    /** 原始事件时间戳（Epoch 毫秒） */
    val capturedAtEpochMs: Long,
    /** 原始文本标题（如通知标题、邮件主题、页面标题） */
    val rawTitle: String = "",
    /** 原始文本正文（如通知内容、短信正文、无障碍节点拼接文本） */
    val rawBody: String,
    /** 可选：结构化附加线索（如无障碍提取到的 viewId->text 映射、发卡行规则预设等） */
    val extras: Map<String, String> = emptyMap(),
)

/**
 * 核心交易领域模型（支持双币种、预授权状态机、退款冲减关联、多源字段融合）。
 */
data class Transaction(
    val id: String,
    val txType: TransactionType,
    val status: TransactionStatus,
    val occurredAtEpochMs: Long,

    // --- 双金额与多币种 ---
    val originalAmount: Money,
    /** 本币暂估或最终入账金额（最小货币单位）；若尚无本币折算则为 null */
    val billingAmount: Money? = null,
    /** true 表示本币金额为本地暂估，false 表示已由银行短信/邮件/账单确认入账 */
    val isBillingAmountEstimated: Boolean = false,
    /** 精确汇率（billing / original），严禁使用 Double */
    val exchangeRate: BigDecimal? = null,
    /** 境外手续费（以 billingCurrency 最小货币单位计，默认为 0） */
    val foreignFeeMinor: Long = 0L,

    // --- 账户、商户与分类 ---
    /** 账户标识，如 WECHAT_BALANCE / ALIPAY_HUABEI / CARD_8842 */
    val accountIdentifier: String? = null,
    val accountId: String? = null,
    val merchantName: String = "",
    val itemDescription: String = "",
    val categoryId: String? = null,
    val note: String = "",

    // --- 退款/转账关联与审核状态 ---
    /** 退款关联的原支出交易 ID，或内部转账对应的另一端交易 ID */
    val linkedTransactionId: String? = null,
    /** 是否需要用户人工确认（如待核销退款、低置信度解析、预授权变更） */
    val needsReview: Boolean = false,

    // --- 多源追踪 ---
    val primarySourceChannel: CaptureChannel,
    val fieldProvenance: FieldProvenance = FieldProvenance(),
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * 账户模型（用于识别扣款渠道、卡尾号归属地与歧义货币符号推断）。
 */
data class Account(
    val id: String,
    /** 展示名称，如「招行万事达全币种 *8842」「微信零钱」「支付宝花呗」 */
    val displayName: String,
    /** 规则匹配标识，如 CARD_8842 / WECHAT_BALANCE / ALIPAY_HUABEI */
    val identifier: String,
    /** 卡尾号（银行卡/信用卡适用，4 位数字） */
    val cardLast4: String? = null,
    /** 默认结算币种 ISO 4217（如 CNY / USD / HKD） */
    val defaultBillingCurrency: String = "CNY",
    /** 发卡行归属国家/地区码（如 CN / US / HK / JP / TW），用于辅助消歧 $ / ¥ */
    val issuerCountryCode: String = "CN",
    val isCreditCard: Boolean = false,
    val isArchived: Boolean = false,
)

/**
 * 分类模型。
 */
data class Category(
    val id: String,
    val name: String,
    val applicableType: TransactionType,
    val parentId: String? = null,
    val iconKey: String = "category_default",
    val sortOrder: Int = 0,
    val isSystemDefault: Boolean = false,
)

/**
 * 脱敏的「跳过/未匹配事件」诊断日志，方便用户排查漏记并快速补充规则。
 */
data class SkippedEventLog(
    val id: Long = 0L,
    val sourceChannel: CaptureChannel,
    val sourceOrigin: String,
    val skipReason: String,
    /** 脱敏后的片段（卡号中段/手机号/验证码等已打码） */
    val desensitizedSnippet: String,
    val occurredAtEpochMs: Long,
)
