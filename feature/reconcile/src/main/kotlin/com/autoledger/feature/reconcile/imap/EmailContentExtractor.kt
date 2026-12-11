package com.autoledger.feature.reconcile.imap

import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import java.security.MessageDigest

/**
 * 银行交易提醒邮件 / HTML 电子对账单文本清洗与逐行拆分器（纯 Kotlin，便于单元测试）：
 * 1. 安全剥离 <style>/<script>/HTML 标签并还原常见 HTML 实体，把表格 <tr>/<td> 转为结构化行。
 * 2. 支持单笔交易提醒邮件（整封送入规则引擎）与多笔电子对账单邮件（拆分出每笔双币消费行，自动触发预授权核销与汇率校准）。
 */
object EmailContentExtractor {

    private val scriptStyleRegex = Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val rowCloseRegex = Regex("</(tr|p|div|li|br\\s*/?)>", RegexOption.IGNORE_CASE)
    private val cellCloseRegex = Regex("</(td|th)>", RegexOption.IGNORE_CASE)
    private val htmlTagRegex = Regex("<[^>]+>")

    /**
     * 匹配电子对账单中的双币行，例如：
     * `12/01  EXAMPLE*CLOUD SERVICE 01M  1234  SGD 28.99  CNY 149.59`
     * 或 `2026-12-01 | EXAMPLE*CLOUD SERVICE 01M | 1234 | SGD28.99 | 人民币149.59`
     */
    private val dualCurrencyBillRowRegex = Regex(
        "(?<date>(?:\\d{4}[-/])?\\d{1,2}[-/]\\d{1,2})\\s+(?<merchant>.+?)\\s+(?:(?<cardLast4>\\d{4})\\s+)?(?<origCur>USD|SGD|EUR|GBP|JPY|HKD|TWD|AUD|CAD|KRW|MYR|THB)\\s?(?<origAmt>[\\d,]+(?:\\.\\d{1,3})?)\\s+(?<billCur>CNY|RMB|人民币)\\s?(?<billAmt>[\\d,]+(?:\\.\\d{1,2})?)",
        RegexOption.IGNORE_CASE,
    )

    fun htmlToCleanText(html: String): String {
        var text = scriptStyleRegex.replace(html, "\n")
        text = cellCloseRegex.replace(text, "  ")
        text = rowCloseRegex.replace(text, "\n")
        text = htmlTagRegex.replace(text, "")
        text = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&yen;", "¥")
            .replace("&#165;", "¥")
            .replace(Regex("[ \\t]{2,}"), "  ")
            .replace(Regex("\\n{2,}"), "\n")
            .trim()
        return text
    }

    /**
     * 将单封邮件转为 1 条或多条 RawTransactionEvent：
     * - 若识别到多笔双币电子账单明细行，则逐行生成标准 `[STMT:EXPENSE]` 事件以精准校准汇率与核销预授权；
     * - 否则将整封清洗后的邮件作为单笔交易提醒事件送入规则引擎。
     */
    fun toRawEvents(
        messageId: String,
        sender: String,
        subject: String,
        sentAtEpochMs: Long,
        cleanedBody: String,
        fallbackCardLast4: String? = null,
    ): List<RawTransactionEvent> {
        val statementLines = cleanedBody.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val dualMatches = statementLines.mapNotNull { line ->
            dualCurrencyBillRowRegex.find(line)?.let { line to it }
        }

        if (dualMatches.isNotEmpty()) {
            return dualMatches.mapIndexed { index, (_, match) ->
                val merchant = match.groups["merchant"]?.value?.trim().orEmpty()
                val card4 = match.groups["cardLast4"]?.value ?: fallbackCardLast4
                val origCur = normalizeIso(match.groups["origCur"]?.value ?: "USD")
                val origAmt = match.groups["origAmt"]?.value.orEmpty()
                val billCur = normalizeIso(match.groups["billCur"]?.value ?: "CNY")
                val billAmt = match.groups["billAmt"]?.value.orEmpty()
                val accountPart = card4?.let { "|ACC=CARD_$it" }.orEmpty()
                val canonical = "[STMT:EXPENSE] MERCHANT=$merchant|ORIG=$origCur $origAmt|BILL=$billCur $billAmt$accountPart"

                RawTransactionEvent(
                    sourceChannel = CaptureChannel.IMAP_EMAIL,
                    sourceHash = sha256("IMAP_STMT|$messageId|$index|$canonical"),
                    sourceOrigin = sender,
                    capturedAtEpochMs = sentAtEpochMs,
                    rawTitle = subject,
                    rawBody = canonical,
                )
            }
        }

        return listOf(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.IMAP_EMAIL,
                sourceHash = singleMessageSourceHash(messageId, sender, sentAtEpochMs),
                sourceOrigin = sender,
                capturedAtEpochMs = sentAtEpochMs,
                rawTitle = subject,
                rawBody = cleanedBody,
            )
        )
    }

    fun singleMessageSourceHash(messageId: String, sender: String, sentAtEpochMs: Long): String =
        sha256("IMAP_MSG|$messageId|$sender|$sentAtEpochMs")

    private fun normalizeIso(token: String): String = when (token.trim().uppercase()) {
        "RMB", "人民币" -> "CNY"
        else -> token.trim().uppercase()
    }

    private fun sha256(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
