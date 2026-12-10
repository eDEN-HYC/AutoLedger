package com.autoledger.core.rules.engine

import com.autoledger.core.model.Account
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.Money
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.model.ParseConfidence
import com.autoledger.core.rules.model.ParseResult
import com.autoledger.core.rules.model.ParsedTransaction
import com.autoledger.core.rules.model.ParsingRule
import com.autoledger.core.rules.model.RuleSetConfig
import com.autoledger.core.rules.parser.AmountCurrencyParser
import com.autoledger.core.rules.parser.TextDesensitizer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 可选账户查询回调：用于根据卡尾号反查发卡行归属地与默认结算币种，辅助消歧 $ / ¥。
 */
fun interface AccountResolver {
    suspend fun findByCardLast4(last4: String): Account?
}

/**
 * 外部化 JSON 规则引擎：
 * - 支持热更新、JSON 导入导出。
 * - 先过滤排除规则与营销干扰尾句，再按优先级命中规则并提取命名分组。
 * - 自动判定预授权状态（关键词 / $0~$1 验卡）并精确计算 BigDecimal 汇率。
 */
class RuleEngine(
    initialConfig: RuleSetConfig = DefaultRuleSetProvider.defaultConfig(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Volatile
    private var config: RuleSetConfig = initialConfig

    @Volatile
    private var sortedEnabledRules: List<ParsingRule> = initialConfig.rules
        .filter { it.enabled }
        .sortedByDescending { it.priority }

    fun currentConfig(): RuleSetConfig = config

    fun exportJson(): String = json.encodeToString(config)

    fun reloadFromJson(rawJson: String): Result<RuleSetConfig> = runCatching {
        val parsed = json.decodeFromString<RuleSetConfig>(rawJson)
        updateConfig(parsed)
        parsed
    }

    fun updateConfig(newConfig: RuleSetConfig) {
        config = newConfig
        sortedEnabledRules = newConfig.rules
            .filter { it.enabled }
            .sortedByDescending { it.priority }
    }

    suspend fun evaluate(
        event: RawTransactionEvent,
        accountResolver: AccountResolver? = null,
    ): ParseResult {
        val cleanedBody = stripMarketingTails(event.rawBody, config.marketingTailPatterns)
        val combinedText = if (event.rawTitle.isNotBlank()) {
            "${event.rawTitle}\n$cleanedBody"
        } else {
            cleanedBody
        }
        val snippet = TextDesensitizer.desensitize(combinedText)

        val candidateRules = sortedEnabledRules.filter { rule ->
            event.sourceChannel in rule.channels && matchesOrigin(rule, event.sourceOrigin, combinedText)
        }

        if (candidateRules.isEmpty()) {
            return ParseResult.Skipped(
                reason = "NO_RULE_FOR_CHANNEL_OR_ORIGIN",
                desensitizedSnippet = snippet,
            )
        }

        var firstExclusionReason: String? = null
        for (rule in candidateRules) {
            if (matchesAny(rule.excludePatterns, combinedText)) {
                if (firstExclusionReason == null) {
                    firstExclusionReason = "EXCLUDED_BY_RULE:${rule.id}"
                }
                continue
            }

            if (rule.titlePattern != null) {
                val titleRegex = Regex(rule.titlePattern, RegexOption.IGNORE_CASE)
                if (!titleRegex.containsMatchIn(event.rawTitle)) continue
            }

            val bodyRegex = Regex(rule.bodyPattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val match = bodyRegex.find(cleanedBody) ?: bodyRegex.find(combinedText) ?: continue

            val parsed = extractParsedTransaction(
                rule = rule,
                match = match,
                event = event,
                fullText = combinedText,
                accountResolver = accountResolver,
            ) ?: continue

            return ParseResult.Matched(
                parsed = parsed,
                desensitizedSnippet = snippet,
            )
        }

        return ParseResult.Skipped(
            reason = firstExclusionReason ?: "NO_PATTERN_MATCHED",
            desensitizedSnippet = snippet,
        )
    }

    private suspend fun extractParsedTransaction(
        rule: ParsingRule,
        match: MatchResult,
        event: RawTransactionEvent,
        fullText: String,
        accountResolver: AccountResolver?,
    ): ParsedTransaction? {
        val cardLast4 = match.groupOrNull("cardLast4")?.filter { it.isDigit() }?.takeLast(4)
        val rawAccount = match.groupOrNull("account")?.trim()
        val resolvedAccount = cardLast4?.let { accountResolver?.findByCardLast4(it) }

        val issuerCountry = resolvedAccount?.issuerCountryCode ?: rule.issuerCountryCode
        val defaultCurrency = rule.defaultCurrency
            ?: resolvedAccount?.defaultBillingCurrency
            ?: config.defaultBillingCurrency

        val rawAmountStr = match.firstGroupOrNull("amount", "amount2", "amount3", "amount4")
        val rawCurrencyStr = match.groupOrNull("currency")
        val rawBillingAmountStr = match.groupOrNull("billingAmount")
        val rawBillingCurrencyStr = match.groupOrNull("billingCurrency")

        val originalMoney: Money = when {
            !rawAmountStr.isNullOrBlank() -> AmountCurrencyParser.parseMoney(
                rawNumber = rawAmountStr,
                rawCurrencyToken = rawCurrencyStr,
                fullText = fullText,
                issuerCountryCode = issuerCountry,
                defaultCurrency = defaultCurrency,
            )
            !rawBillingAmountStr.isNullOrBlank() -> AmountCurrencyParser.parseMoney(
                rawNumber = rawBillingAmountStr,
                rawCurrencyToken = rawBillingCurrencyStr,
                fullText = fullText,
                issuerCountryCode = issuerCountry,
                defaultCurrency = config.defaultBillingCurrency,
            )
            rule.allowZeroAmountDraft -> Money(minorUnits = 0L, currencyCode = defaultCurrency)
            else -> null
        } ?: return null

        val billingMoney: Money? = when {
            !rawBillingAmountStr.isNullOrBlank() -> AmountCurrencyParser.parseMoney(
                rawNumber = rawBillingAmountStr,
                rawCurrencyToken = rawBillingCurrencyStr,
                fullText = fullText,
                issuerCountryCode = issuerCountry,
                defaultCurrency = resolvedAccount?.defaultBillingCurrency ?: config.defaultBillingCurrency,
            )
            originalMoney.currencyCode == config.defaultBillingCurrency -> originalMoney
            else -> null
        }

        val exchangeRate: BigDecimal? = computeExchangeRate(originalMoney, billingMoney)

        val foreignFeeMinor: Long = match.groupOrNull("foreignFee")?.let { feeRaw ->
            val feeCurrency = billingMoney?.currencyCode ?: config.defaultBillingCurrency
            AmountCurrencyParser.parseMoney(
                rawNumber = feeRaw,
                rawCurrencyToken = feeCurrency,
                fullText = fullText,
                issuerCountryCode = issuerCountry,
                defaultCurrency = feeCurrency,
            )?.minorUnits
        } ?: 0L

        val status = resolveStatus(
            rule = rule,
            fullText = fullText,
            originalMoney = originalMoney,
        )

        val accountIdentifier = normalizeAccountIdentifier(
            rawAccount = rawAccount,
            cardLast4 = cardLast4,
            fixedAccountIdentifier = rule.fixedAccountIdentifier,
            sourceOrigin = event.sourceOrigin,
        )

        val merchant = match.firstGroupOrNull("merchant", "merchant2", "merchant3")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: rule.defaultMerchant.orEmpty()

        val item = match.groupOrNull("item")?.trim().orEmpty()
        val preAuthTimeHint = match.groupOrNull("preAuthTime")?.trim()

        val isBillingEstimated = billingMoney != null &&
            status == TransactionStatus.PENDING_AUTH &&
            originalMoney.currencyCode != billingMoney.currencyCode

        return ParsedTransaction(
            ruleId = rule.id,
            txType = rule.txType,
            status = status,
            isSettlementConfirmation = rule.isSettlementConfirmation,
            isBankSideSource = rule.isBankSideSource,
            occurredAtEpochMs = event.capturedAtEpochMs,
            originalAmount = originalMoney,
            billingAmount = billingMoney,
            isBillingAmountEstimated = isBillingEstimated,
            exchangeRate = exchangeRate,
            foreignFeeMinor = foreignFeeMinor,
            accountIdentifier = accountIdentifier,
            cardLast4 = cardLast4,
            merchantName = merchant,
            itemDescription = item,
            preAuthTimeHint = preAuthTimeHint,
            confidence = if (rule.allowZeroAmountDraft && originalMoney.minorUnits == 0L) {
                ParseConfidence.LOW
            } else {
                ParseConfidence.HIGH
            },
        )
    }

    private fun resolveStatus(
        rule: ParsingRule,
        fullText: String,
        originalMoney: Money,
    ): TransactionStatus {
        rule.statusOverride?.let { return it }

        val lower = fullText.lowercase()
        if (config.voidKeywords.any { lower.contains(it.lowercase()) }) {
            return TransactionStatus.VOIDED
        }
        if (config.preAuthKeywords.any { lower.contains(it.lowercase()) }) {
            return TransactionStatus.PENDING_AUTH
        }

        // 境外卡 $0 / $1 验卡自动识别为 PENDING_AUTH（默认不计入真实支出）
        val isZeroOrOneForeignCardCheck = rule.txType == TransactionType.EXPENSE &&
            originalMoney.currencyCode in setOf("USD", "SGD", "EUR", "GBP", "HKD", "AUD", "CAD") &&
            (originalMoney.minorUnits == 0L || originalMoney.minorUnits == 100L)
        if (isZeroOrOneForeignCardCheck) {
            return TransactionStatus.PENDING_AUTH
        }

        return TransactionStatus.SETTLED
    }

    private fun computeExchangeRate(original: Money, billing: Money?): BigDecimal? {
        if (billing == null) return null
        if (original.currencyCode == billing.currencyCode) return BigDecimal.ONE
        if (original.minorUnits == 0L) return null
        val origMajor = CurrencyMinorUnit.toBigDecimal(original.minorUnits, original.currencyCode)
        val billMajor = CurrencyMinorUnit.toBigDecimal(billing.minorUnits, billing.currencyCode)
        return billMajor.divide(origMajor, 6, RoundingMode.HALF_UP)
    }

    private fun normalizeAccountIdentifier(
        rawAccount: String?,
        cardLast4: String?,
        fixedAccountIdentifier: String?,
        sourceOrigin: String,
    ): String? {
        if (!cardLast4.isNullOrBlank()) return "CARD_$cardLast4"
        if (!rawAccount.isNullOrBlank()) {
            // 若付款方式文案中包含 4 位尾号（如「招商银行借记卡(4681)」），提取尾号统一归口为 CARD_4681
            val embeddedLast4 = Regex("\\(?(\\d{4})\\)?").find(rawAccount)?.groupValues?.get(1)
            if (embeddedLast4 != null) return "CARD_$embeddedLast4"

            return when {
                rawAccount.contains("零钱通") -> "WECHAT_LQT"
                rawAccount.contains("零钱") -> "WECHAT_BALANCE"
                rawAccount.contains("花呗") -> "ALIPAY_HUABEI"
                rawAccount.contains("余额宝") -> "ALIPAY_YEB"
                rawAccount.contains("亲情卡") -> "ALIPAY_FAMILY_CARD"
                rawAccount.contains("余额") && sourceOrigin.contains("Alipay", ignoreCase = true) -> "ALIPAY_BALANCE"
                else -> rawAccount
            }
        }
        return fixedAccountIdentifier
    }

    private fun matchesOrigin(rule: ParsingRule, sourceOrigin: String, fullText: String): Boolean {
        if (rule.originPatterns.isEmpty()) return true
        return rule.originPatterns.any { pattern ->
            val regex = Regex(pattern, RegexOption.IGNORE_CASE)
            regex.containsMatchIn(sourceOrigin) || regex.containsMatchIn(fullText)
        }
    }

    private fun matchesAny(patterns: List<String>, text: String): Boolean =
        patterns.any { Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(text) }

    private fun stripMarketingTails(body: String, tailPatterns: List<String>): String {
        var cleaned = body.trim()
        for (pattern in tailPatterns) {
            cleaned = cleaned.replace(Regex(pattern, RegexOption.IGNORE_CASE), "").trim()
        }
        return cleaned
    }

    private fun MatchResult.groupOrNull(name: String): String? =
        runCatching { groups[name]?.value }.getOrNull()

    private fun MatchResult.firstGroupOrNull(vararg names: String): String? =
        names.firstNotNullOfOrNull { name -> groupOrNull(name)?.takeIf { it.isNotBlank() } }
}
