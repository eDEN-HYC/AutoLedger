package com.autoledger.core.rules.parser

import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.Money
import java.math.BigDecimal

/**
 * 高精度金额与多币种解析器：
 * 1. 全链路严禁 Float/Double，直接解析为 BigDecimal -> minor units Long。
 * 2. 优先匹配 3 位 ISO 4217 货币代码；遇歧义符号（$ / ¥）时结合发卡行归属地、文本语言与账户默认币种推断。
 * 3. 正确处理无小数币种（JPY / KRW / TWD）、千分位（1,234.56）与欧美逗号小数（1.234,56 / 28,99）。
 */
object AmountCurrencyParser {

    private val isoCodeRegex = Regex("\\b(CNY|RMB|USD|EUR|GBP|JPY|HKD|MOP|TWD|SGD|AUD|CAD|NZD|CHF|KRW|THB|MYR|PHP|VND|IDR|KWD|BHD|OMR|JOD)\\b", RegexOption.IGNORE_CASE)

    private val chineseCurrencyMap: Map<String, String> = mapOf(
        "人民币" to "CNY",
        "元" to "CNY",
        "美元" to "USD",
        "美金" to "USD",
        "欧元" to "EUR",
        "英镑" to "GBP",
        "日元" to "JPY",
        "日圆" to "JPY",
        "港币" to "HKD",
        "港元" to "HKD",
        "澳门元" to "MOP",
        "新台币" to "TWD",
        "台币" to "TWD",
        "新加坡元" to "SGD",
        "新元" to "SGD",
        "澳元" to "AUD",
        "加元" to "CAD",
        "韩元" to "KRW",
        "泰铢" to "THB",
        "马币" to "MYR",
        "林吉特" to "MYR",
    )

    private val unambiguousSymbolMap: Map<String, String> = mapOf(
        "US$" to "USD",
        "USD$" to "USD",
        "HK$" to "HKD",
        "NT$" to "TWD",
        "S$" to "SGD",
        "SG$" to "SGD",
        "A$" to "AUD",
        "AU$" to "AUD",
        "C$" to "CAD",
        "CA$" to "CAD",
        "NZ$" to "NZD",
        "€" to "EUR",
        "£" to "GBP",
        "₩" to "KRW",
        "฿" to "THB",
        "₫" to "VND",
        "CHF" to "CHF",
        "RM" to "MYR",
        "JP¥" to "JPY",
        "CN¥" to "CNY",
    )

    /**
     * 解析数值字符串为精确 BigDecimal。
     * 支持：
     * - `1,234.56` -> `1234.56`
     * - `1.234,56` -> `1234.56`（欧洲千分位点 + 逗号小数）
     * - `28,99` -> `28.99`（欧洲逗号小数）
     * - `1,500` -> `1500`（千分位整数）
     */
    fun parseDecimal(rawNumber: String): BigDecimal? {
        val cleaned = rawNumber.trim()
            .replace(" ", "")
            .replace("\u00A0", "")
            .replace("'", "")
        if (cleaned.isEmpty()) return null

        val lastDot = cleaned.lastIndexOf('.')
        val lastComma = cleaned.lastIndexOf(',')

        val normalized = when {
            // 同时存在点与逗号：位置更靠后者为小数点
            lastDot >= 0 && lastComma >= 0 -> {
                if (lastComma > lastDot) {
                    // 1.234,56 -> 1234.56
                    cleaned.replace(".", "").replace(",", ".")
                } else {
                    // 1,234.56 -> 1234.56
                    cleaned.replace(",", "")
                }
            }
            // 仅有逗号：若逗号后恰好 1~2 位数字且仅出现一次，视为欧洲逗号小数（如 28,99）；
            // 若逗号后为 3 位数字（如 1,500 或 1,234,567），视为千分位分隔符。
            lastComma >= 0 -> {
                val commaCount = cleaned.count { it == ',' }
                val digitsAfterLastComma = cleaned.length - lastComma - 1
                if (commaCount == 1 && digitsAfterLastComma in 1..2) {
                    cleaned.replace(",", ".")
                } else {
                    cleaned.replace(",", "")
                }
            }
            // 仅有多个点（如 1.234.567）：视为千分位
            cleaned.count { it == '.' } > 1 -> cleaned.replace(".", "")
            else -> cleaned
        }

        return runCatching { BigDecimal(normalized) }.getOrNull()
    }

    /**
     * 推断 3 位 ISO 4217 货币代码。
     * 优先级：
     * 1. 明确的 3 位 ISO 代码（RMB 自动归一化为 CNY）
     * 2. 无歧义多字符符号与单字符符号（HK$ / NT$ / S$ / € / £ / ₩）
     * 3. 中文货币名称（人民币 / 美元 / 日元 / 新台币 / 新元 等）
     * 4. 歧义符号（$ / ¥ / ￥）：结合 fullText 上下文、发卡行归属地与默认币种推断
     * 5. 回退到 defaultCurrency
     */
    fun resolveCurrency(
        rawCurrencyToken: String?,
        fullText: String = "",
        issuerCountryCode: String = "CN",
        defaultCurrency: String = "CNY",
    ): String {
        val token = rawCurrencyToken?.trim().orEmpty()

        // 1. 优先匹配 3 位 ISO 代码
        isoCodeRegex.find(token)?.groupValues?.get(1)?.let { code ->
            return normalizeIso(code)
        }

        // 2. 无歧义符号（按长度降序匹配，防止 $ 截断 HK$ / NT$ / S$）
        for ((symbol, iso) in unambiguousSymbolMap.entries.sortedByDescending { it.key.length }) {
            if (token.equals(symbol, ignoreCase = true) || token.contains(symbol, ignoreCase = true)) {
                return iso
            }
        }

        // 3. 中文币种名称
        for ((cnName, iso) in chineseCurrencyMap.entries.sortedByDescending { it.key.length }) {
            if (token.contains(cnName)) return iso
        }

        // 4. 歧义符号处理：$ 与 ¥/￥
        if (token == "$") {
            return disambiguateDollar(fullText, issuerCountryCode)
        }
        if (token == "¥" || token == "￥") {
            return disambiguateYenYuan(fullText, issuerCountryCode)
        }

        // 5. 若 token 为空，尝试在全文中寻找明确 ISO 代码或中文币种
        if (token.isEmpty()) {
            isoCodeRegex.find(fullText)?.groupValues?.get(1)?.let { return normalizeIso(it) }
        }

        return normalizeIso(defaultCurrency)
    }

    fun parseMoney(
        rawNumber: String,
        rawCurrencyToken: String?,
        fullText: String = "",
        issuerCountryCode: String = "CN",
        defaultCurrency: String = "CNY",
    ): Money? {
        val decimal = parseDecimal(rawNumber) ?: return null
        val currency = resolveCurrency(
            rawCurrencyToken = rawCurrencyToken,
            fullText = fullText,
            issuerCountryCode = issuerCountryCode,
            defaultCurrency = defaultCurrency,
        )
        val minorUnits = runCatching { CurrencyMinorUnit.toMinorUnits(decimal, currency) }.getOrNull()
            ?: return null
        return Money(minorUnits = minorUnits, currencyCode = currency)
    }

    private fun disambiguateDollar(fullText: String, issuerCountryCode: String): String {
        val upper = fullText.uppercase()
        return when {
            upper.contains("SINGAPORE") || upper.contains("SGP") || fullText.contains("新加坡") -> "SGD"
            upper.contains("HONG KONG") || upper.contains("HKG") || fullText.contains("香港") -> "HKD"
            upper.contains("TAIWAN") || upper.contains("TWN") || fullText.contains("台湾") || fullText.contains("台北") -> "TWD"
            upper.contains("AUSTRALIA") || upper.contains("AUS") -> "AUD"
            upper.contains("CANADA") || upper.contains("CAN") -> "CAD"
            issuerCountryCode.equals("HK", ignoreCase = true) -> "HKD"
            issuerCountryCode.equals("TW", ignoreCase = true) -> "TWD"
            issuerCountryCode.equals("SG", ignoreCase = true) -> "SGD"
            issuerCountryCode.equals("AU", ignoreCase = true) -> "AUD"
            issuerCountryCode.equals("CA", ignoreCase = true) -> "CAD"
            else -> "USD"
        }
    }

    private fun disambiguateYenYuan(fullText: String, issuerCountryCode: String): String {
        val upper = fullText.uppercase()
        val hasJapaneseKana = fullText.any { ch ->
            ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF'
        }
        return when {
            hasJapaneseKana || upper.contains("TOKYO") || upper.contains("OSAKA") ||
                upper.contains("JAPAN") || upper.contains("JPN") || fullText.contains("日本") ||
                fullText.contains("日元") -> "JPY"
            issuerCountryCode.equals("JP", ignoreCase = true) -> "JPY"
            else -> "CNY"
        }
    }

    private fun normalizeIso(code: String): String {
        val upper = code.trim().uppercase()
        return if (upper == "RMB") "CNY" else upper
    }
}
