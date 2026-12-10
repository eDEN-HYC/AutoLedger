package com.autoledger.core.rules.parser

/**
 * 日志与诊断快照脱敏器：
 * 在落库到 skipped_events 或 transaction_source_events 前，自动掩码敏感数字（长卡号、手机号、验证码）。
 */
object TextDesensitizer {

    private val longCardNumberRegex = Regex("(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)")
    private val cnPhoneRegex = Regex("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)")
    private val otpCodeRegex = Regex("(验证码|校验码|动态码|OTP|code)[：:\\s]*(\\d{4,8})", RegexOption.IGNORE_CASE)

    fun desensitize(raw: String, maxLength: Int = 240): String {
        var result = raw.replace(Regex("[\\r\\n]+"), " ").trim()
        result = longCardNumberRegex.replace(result) { "${it.groupValues[1]}****${it.groupValues[2]}" }
        result = cnPhoneRegex.replace(result) { "${it.groupValues[1]}****${it.groupValues[2]}" }
        result = otpCodeRegex.replace(result) { "${it.groupValues[1]}:******" }
        return if (result.length > maxLength) result.take(maxLength) + "…" else result
    }
}
