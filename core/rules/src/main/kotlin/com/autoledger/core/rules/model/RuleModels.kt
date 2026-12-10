package com.autoledger.core.rules.model

import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.Money
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/**
 * 可热更新、可导入导出的 JSON 规则集顶层配置。
 */
@Serializable
data class RuleSetConfig(
    val version: Int = 1,
    val defaultBillingCurrency: String = "CNY",
    val preAuthKeywords: List<String> = listOf(
        "预授权", "预授权冻结", "预冻结", "冻结", "押金",
        "pre-auth", "preauth", "authorization", "pending", "card check", "verification",
    ),
    val voidKeywords: List<String> = listOf(
        "预授权撤销", "预授权解冻", "撤销", "已取消", "voided", "reversed", "cancelled",
    ),
    val marketingTailPatterns: List<String> = listOf(
        "点击查看.*$",
        "查看详情.*$",
        "立享.*?优惠.*$",
        "领(?:取)?(?:红包|优惠券|积分|奖励).*$",
        "请留意后续扣款通知[。.]?$",
        "回复.*?退订.*$",
    ),
    val rules: List<ParsingRule> = emptyList(),
)

/**
 * 单条声明式解析规则（支持通知、短信、无障碍拼接文本、邮件与 OCR）。
 *
 * 正则命名分组约定：
 * - `amount`: 原币实付金额（必填或由 billingAmount 回退）
 * - `currency`: 原币币种代码或符号（如 SGD / USD / ¥ / $ / 人民币）
 * - `billingAmount`: 本币折算/入账金额
 * - `billingCurrency`: 本币币种（默认 CNY）
 * - `merchant`: 商户名称
 * - `account`: 账户或付款方式（如 零钱 / 花呗 / 招商银行信用卡(8842)）
 * - `cardLast4`: 4 位卡尾号
 * - `foreignFee`: 境外手续费
 * - `preAuthTime`: 结算文案中附带的原始预授权时间线索（如 `12月01日18:15`）
 * - `item`: 商品明细
 */
@Serializable
data class ParsingRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    /** 数值越大优先级越高 */
    val priority: Int = 100,
    val channels: List<CaptureChannel>,
    /** 匹配 sourceOrigin（包名/发件人）或正文头部关键词；为空表示不限制 */
    val originPatterns: List<String> = emptyList(),
    /** 匹配标题（可选） */
    val titlePattern: String? = null,
    /** 主匹配正则（支持命名捕获组） */
    val bodyPattern: String,
    /** 命中任意排除正则则直接跳过（如微信折叠摘要、验证码、纯余额查询、广告） */
    val excludePatterns: List<String> = emptyList(),
    val txType: TransactionType,
    /** 显式指定状态（例如预授权冻结规则直接设为 PENDING_AUTH，完成扣款规则设为 SETTLED） */
    val statusOverride: TransactionStatus? = null,
    /** 该规则是否是明确结算指令（用于触发 7–14 天预授权核销） */
    val isSettlementConfirmation: Boolean = false,
    /** 规则级默认币种与发卡行国家（用于消歧 $ / ¥） */
    val defaultCurrency: String? = null,
    val issuerCountryCode: String = "CN",
    /** 若正则未提取到 account，可使用固定账户标识（如 WECHAT_BALANCE） */
    val fixedAccountIdentifier: String? = null,
    /** 若正则未提取到 merchant，可使用默认商户名（如 Google Play） */
    val defaultMerchant: String? = null,
    /** 是否属于支付 App 侧（用于字段融合优先级：支付 App 优先商户名，银行侧优先卡尾号与汇率） */
    val isBankSideSource: Boolean = false,
    /** 允许无金额通知生成 0 元待复核草稿（如微信「退款到账通知」、拼多多/淘宝无金额退款审核通知） */
    val allowZeroAmountDraft: Boolean = false,
)

enum class ParseConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

/**
 * 规则引擎解析出的结构化交易草稿。
 */
data class ParsedTransaction(
    val ruleId: String,
    val txType: TransactionType,
    val status: TransactionStatus,
    val isSettlementConfirmation: Boolean,
    val isBankSideSource: Boolean,
    val occurredAtEpochMs: Long,
    val originalAmount: Money,
    val billingAmount: Money? = null,
    val isBillingAmountEstimated: Boolean = false,
    val exchangeRate: BigDecimal? = null,
    val foreignFeeMinor: Long = 0L,
    val accountIdentifier: String? = null,
    val cardLast4: String? = null,
    val merchantName: String = "",
    val itemDescription: String = "",
    val preAuthTimeHint: String? = null,
    val confidence: ParseConfidence = ParseConfidence.HIGH,
)

sealed interface ParseResult {
    data class Matched(
        val parsed: ParsedTransaction,
        val desensitizedSnippet: String,
    ) : ParseResult

    data class Skipped(
        val reason: String,
        val desensitizedSnippet: String,
    ) : ParseResult
}
