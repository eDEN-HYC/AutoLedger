package com.autoledger.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/**
 * 货币精度与最小货币单位（minor units）换算工具。
 * 全链路严禁 Float / Double，统一使用 Long（最小货币单位）或 BigDecimal。
 */
object CurrencyMinorUnit {

    /**
     * 常见无小数或 3 位小数币种显式表，避免不同 Android 设备 ICU/JVM 数据差异。
     * 注意：TWD（新台币）在日常消费与信用卡账单中通常按整数（0 位小数）入账，
     * 若遇小数（如 100.50 TWD），[fromBigDecimal] 会按 [fractionDigits] 配置进行精确换算。
     */
    private val explicitFractionDigits: Map<String, Int> = mapOf(
        // 0 位小数币种
        "JPY" to 0,
        "KRW" to 0,
        "TWD" to 0,
        "VND" to 0,
        "IDR" to 0,
        "CLP" to 0,
        "HUF" to 0,
        "ISK" to 0,
        // 2 位小数主流币种
        "CNY" to 2,
        "USD" to 2,
        "EUR" to 2,
        "GBP" to 2,
        "HKD" to 2,
        "MOP" to 2,
        "SGD" to 2,
        "AUD" to 2,
        "CAD" to 2,
        "NZD" to 2,
        "CHF" to 2,
        "THB" to 2,
        "MYR" to 2,
        "PHP" to 2,
        // 3 位小数币种
        "KWD" to 3,
        "BHD" to 3,
        "OMR" to 3,
        "JOD" to 3,
    )

    fun fractionDigits(currencyCode: String): Int {
        val code = currencyCode.trim().uppercase()
        explicitFractionDigits[code]?.let { return it }
        return runCatching {
            Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0)
        }.getOrDefault(2)
    }

    /**
     * 将精确十进制金额转换为最小货币单位 Long。
     * 例如：12.34 CNY -> 1234L；1500 JPY -> 1500L。
     */
    fun toMinorUnits(amount: BigDecimal, currencyCode: String): Long {
        val scale = fractionDigits(currencyCode)
        return amount
            .setScale(scale, RoundingMode.HALF_UP)
            .movePointRight(scale)
            .longValueExact()
    }

    /**
     * 将最小货币单位 Long 还原为精确 BigDecimal。
     */
    fun toBigDecimal(minorUnits: Long, currencyCode: String): BigDecimal {
        val scale = fractionDigits(currencyCode)
        return BigDecimal.valueOf(minorUnits, scale)
    }

    /**
     * 按精确汇率将原币金额折算为本币最小货币单位（仅用于暂估展示，绝不覆盖银行入账值）。
     */
    fun convertMinorUnits(
        originalMinorUnits: Long,
        originalCurrency: String,
        exchangeRate: BigDecimal,
        billingCurrency: String,
    ): Long {
        val originalMajor = toBigDecimal(originalMinorUnits, originalCurrency)
        val billingMajor = originalMajor.multiply(exchangeRate)
        return toMinorUnits(billingMajor, billingCurrency)
    }

    fun formatPlain(minorUnits: Long, currencyCode: String): String {
        val code = currencyCode.trim().uppercase()
        return "${toBigDecimal(minorUnits, code).toPlainString()} $code"
    }
}

/**
 * 不可变货币金额值对象。
 */
data class Money(
    val minorUnits: Long,
    val currencyCode: String,
) {
    init {
        require(currencyCode.length == 3 && currencyCode == currencyCode.uppercase()) {
            "currencyCode must be a 3-letter uppercase ISO 4217 code, got: $currencyCode"
        }
    }

    fun toBigDecimal(): BigDecimal = CurrencyMinorUnit.toBigDecimal(minorUnits, currencyCode)

    fun toPlainString(): String = CurrencyMinorUnit.formatPlain(minorUnits, currencyCode)
}
