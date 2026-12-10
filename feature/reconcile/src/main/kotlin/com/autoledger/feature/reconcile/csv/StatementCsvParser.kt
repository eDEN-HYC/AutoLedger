package com.autoledger.feature.reconcile.csv

import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.TransactionType
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

enum class StatementDialect {
    WECHAT_CSV,
    ALIPAY_CSV,
    MASTERCARD_BANK_CSV,
}

data class ParsedStatementRow(
    val dialect: StatementDialect,
    val occurredAtEpochMs: Long,
    val txType: TransactionType,
    val merchant: String,
    val itemDescription: String,
    val originalCurrency: String,
    val originalAmountRaw: String,
    val billingCurrency: String?,
    val billingAmountRaw: String?,
    val foreignFeeRaw: String?,
    val accountRaw: String?,
    val externalOrderId: String?,
) {
    fun toRawTransactionEvent(): RawTransactionEvent {
        val canonical = buildString {
            append("[STMT:${txType.name}] ")
            append("MERCHANT=${sanitizePipe(merchant)}")
            append("|ORIG=$originalCurrency $originalAmountRaw")
            if (!billingCurrency.isNullOrBlank() && !billingAmountRaw.isNullOrBlank()) {
                append("|BILL=$billingCurrency $billingAmountRaw")
            }
            if (!foreignFeeRaw.isNullOrBlank() && foreignFeeRaw != "0" && foreignFeeRaw != "0.00") {
                append("|FEE=$foreignFeeRaw")
            }
            if (!accountRaw.isNullOrBlank()) {
                append("|ACC=${sanitizePipe(accountRaw)}")
            }
            if (itemDescription.isNotBlank()) {
                append("|ITEM=${sanitizePipe(itemDescription)}")
            }
        }

        val dedupSeed = if (!externalOrderId.isNullOrBlank()) {
            "CSV|${dialect.name}|ORDER|$externalOrderId|${txType.name}"
        } else {
            "CSV|${dialect.name}|ROW|$occurredAtEpochMs|$canonical"
        }

        return RawTransactionEvent(
            sourceChannel = CaptureChannel.CSV_IMPORT,
            sourceHash = sha256(dedupSeed),
            sourceOrigin = dialect.name,
            capturedAtEpochMs = occurredAtEpochMs,
            rawTitle = dialect.name,
            rawBody = canonical,
        )
    }

    private fun sanitizePipe(value: String): String =
        value.replace("|", " ").replace(Regex("\\s+"), " ").trim()

    private fun sha256(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

data class CsvParseOutput(
    val dialect: StatementDialect,
    val rows: List<ParsedStatementRow>,
    val skippedRowCount: Int,
)

/**
 * 微信 / 支付宝 / 万事达境外双币 CSV 对账单解析器（纯 Kotlin/JVM，支持单元测试）：
 * 1. 自动识别 UTF-8（含 BOM）与 GB18030/GBK（解决支付宝官方导出账单默认 GBK 乱码问题）。
 * 2. 自动跳过微信/支付宝文件头部的统计元数据说明行，精确定位表头。
 * 3. RFC 4180 引号字段解析（支持字段内含逗号，如 `"1,234.56"` 或 `"GOOGLE, INC."`）。
 */
object StatementCsvParser {

    private val dateTimeFormatters = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    )
    private val dateOnlyFormatters = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
    )

    fun decodeBytesAutoCharset(bytes: ByteArray): String {
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // 严格尝试 UTF-8 解码，若存在非法字节序列则自动回退 GB18030（兼容 GBK/GB2312）
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching {
            utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrElse {
            String(bytes, Charset.forName("GB18030"))
        }
    }

    fun parse(
        bytes: ByteArray,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<CsvParseOutput> = runCatching {
        val tableRows: List<List<String>> = if (isZipArchive(bytes)) {
            parseXlsxToRows(bytes)
        } else {
            val content = decodeBytesAutoCharset(bytes)
            content.lines().map { parseCsvLine(it.trimEnd('\r')).map { cell -> cell.trim() } }
        }

        val headerIndex = findHeaderRowIndex(tableRows)
            ?: error("未能识别账单表头（支持微信支付 CSV/XLSX、支付宝 CSV 与万事达/银行双币账单）")

        val headers = tableRows[headerIndex].map { it.trim() }
        val dialect = detectDialect(headers)
            ?: error("不支持的账单表头格式：${headers.joinToString(",")}")

        val rows = mutableListOf<ParsedStatementRow>()
        var skipped = 0

        for (i in (headerIndex + 1) until tableRows.size) {
            val cols = tableRows[i].map { it.trim() }
            if (cols.all { it.isBlank() } || cols.firstOrNull()?.startsWith("-----") == true) continue
            if (cols.size < 4) {
                skipped++
                continue
            }

            val parsed = when (dialect) {
                StatementDialect.WECHAT_CSV -> parseWeChatRow(headers, cols, zoneId)
                StatementDialect.ALIPAY_CSV -> parseAlipayRow(headers, cols, zoneId)
                StatementDialect.MASTERCARD_BANK_CSV -> parseMastercardBankRow(headers, cols, zoneId)
            }
            if (parsed != null) {
                rows += parsed
            } else {
                skipped++
            }
        }

        // 按交易时间正序排列，确保先支出后退款、先预授权后入账
        CsvParseOutput(
            dialect = dialect,
            rows = rows.sortedBy { it.occurredAtEpochMs },
            skippedRowCount = skipped,
        )
    }

    private fun isZipArchive(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun parseXlsxToRows(bytes: ByteArray): List<List<String>> {
        var sharedStringsBytes: ByteArray? = null
        var sheetBytes: ByteArray? = null

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase()
                when {
                    name == "xl/sharedstrings.xml" -> sharedStringsBytes = zis.readBytes()
                    name == "xl/worksheets/sheet1.xml" -> sheetBytes = zis.readBytes()
                    sheetBytes == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                        sheetBytes = zis.readBytes()
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val worksheet = sheetBytes ?: error("XLSX 文件中未找到有效工作表（xl/worksheets/sheet1.xml）")
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val builder = dbf.newDocumentBuilder()

        val sharedStrings = mutableListOf<String>()
        sharedStringsBytes?.let { ssBytes ->
            val doc = builder.parse(ByteArrayInputStream(ssBytes))
            val siNodes = doc.getElementsByTagName("si")
            for (i in 0 until siNodes.length) {
                val si = siNodes.item(i) as? Element ?: continue
                val tNodes = si.getElementsByTagName("t")
                val sb = StringBuilder()
                for (j in 0 until tNodes.length) {
                    sb.append(tNodes.item(j).textContent.orEmpty())
                }
                sharedStrings += sb.toString()
            }
        }

        val sheetDoc = builder.parse(ByteArrayInputStream(worksheet))
        val rowNodes = sheetDoc.getElementsByTagName("row")
        val result = ArrayList<List<String>>(rowNodes.length)

        for (rIdx in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(rIdx) as? Element ?: continue
            val cellNodes = rowEl.getElementsByTagName("c")
            if (cellNodes.length == 0) continue

            val rowCells = mutableListOf<String>()
            for (cIdx in 0 until cellNodes.length) {
                val cellEl = cellNodes.item(cIdx) as? Element ?: continue
                val ref = cellEl.getAttribute("r")
                val targetCol = parseColumnIndex(ref) ?: rowCells.size
                while (rowCells.size < targetCol) {
                    rowCells += ""
                }
                val cellType = cellEl.getAttribute("t")
                val value = when (cellType) {
                    "s" -> {
                        val idx = cellEl.getElementsByTagName("v").item(0)?.textContent?.trim()?.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    "inlineStr" -> {
                        val tNodes = cellEl.getElementsByTagName("t")
                        buildString {
                            for (k in 0 until tNodes.length) {
                                append(tNodes.item(k).textContent.orEmpty())
                            }
                        }
                    }
                    else -> cellEl.getElementsByTagName("v").item(0)?.textContent.orEmpty()
                }
                rowCells += value.trim()
            }
            result += rowCells
        }
        return result
    }

    private fun parseColumnIndex(cellRef: String): Int? {
        if (cellRef.isBlank()) return null
        var col = 0
        var hasLetters = false
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
                hasLetters = true
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
                hasLetters = true
            } else {
                break
            }
        }
        return if (hasLetters) col - 1 else null
    }

    private fun findHeaderRowIndex(rows: List<List<String>>): Int? {
        for (i in rows.indices) {
            val joined = rows[i].joinToString(",")
            val looksWeChat = joined.contains("交易时间") && joined.contains("交易对方") && joined.contains("金额(元)")
            val looksAlipay = joined.contains("交易时间") && joined.contains("交易对方") && joined.contains("商品说明")
            val looksBank = (joined.contains("原币金额") || joined.contains("Original Amount", ignoreCase = true)) &&
                (joined.contains("入账金额") || joined.contains("Billing Amount", ignoreCase = true))
            if (looksWeChat || looksAlipay || looksBank) return i
        }
        return null
    }

    private fun detectDialect(headers: List<String>): StatementDialect? {
        val headerSet = headers.map { it.trim() }.toSet()
        return when {
            "金额(元)" in headerSet && "支付方式" in headerSet -> StatementDialect.WECHAT_CSV
            "商品说明" in headerSet && ("收/付款方式" in headerSet || "资金状态" in headerSet) -> StatementDialect.ALIPAY_CSV
            headers.any { it.contains("原币", ignoreCase = true) || it.contains("Original Amount", ignoreCase = true) } ->
                StatementDialect.MASTERCARD_BANK_CSV
            else -> null
        }
    }

    private fun parseWeChatRow(
        headers: List<String>,
        cols: List<String>,
        zoneId: ZoneId,
    ): ParsedStatementRow? {
        fun col(name: String): String = headers.indexOf(name).takeIf { it >= 0 }?.let { cols.getOrNull(it) }.orEmpty().trim()

        val timeMs = parseEpochMs(col("交易时间"), zoneId) ?: return null
        val direction = col("收/支")
        val status = col("当前状态")
        val txCategoryType = col("交易类型")
        val rawAmount = cleanAmountString(col("金额(元)")) ?: return null

        val txType = when {
            txCategoryType.contains("退款") || (status.contains("退款") && direction != "支出") -> TransactionType.REFUND
            direction == "/" || direction.contains("中性") ||
                txCategoryType.contains("零钱充值") || txCategoryType.contains("零钱提现") ||
                txCategoryType.contains("零钱通") || txCategoryType.contains("提现") ||
                txCategoryType.contains("信用卡还款") -> TransactionType.TRANSFER
            direction == "支出" -> TransactionType.EXPENSE
            direction == "收入" -> TransactionType.INCOME
            else -> return null
        }

        val merchant = col("交易对方").let { counterParty ->
            if (txType == TransactionType.TRANSFER && txCategoryType.isNotBlank() && !counterParty.contains(txCategoryType)) {
                "$txCategoryType-$counterParty"
            } else {
                counterParty
            }
        }

        val weChatItem = buildList {
            col("商品").takeUnless { it.isBlank() || it == "/" }?.let { add(it) }
            col("备注").takeUnless { it.isBlank() || it == "/" }?.let { remark ->
                if (none { it.contains(remark, ignoreCase = true) }) add(remark)
            }
        }.joinToString(" · ")

        return ParsedStatementRow(
            dialect = StatementDialect.WECHAT_CSV,
            occurredAtEpochMs = timeMs,
            txType = txType,
            merchant = merchant,
            itemDescription = weChatItem,
            originalCurrency = "CNY",
            originalAmountRaw = rawAmount,
            billingCurrency = "CNY",
            billingAmountRaw = rawAmount,
            foreignFeeRaw = null,
            accountRaw = col("支付方式").takeUnless { it == "/" },
            externalOrderId = col("交易单号").trim('\t').ifBlank { null },
        )
    }

    private fun parseAlipayRow(
        headers: List<String>,
        cols: List<String>,
        zoneId: ZoneId,
    ): ParsedStatementRow? {
        fun col(vararg names: String): String =
            names.firstNotNullOfOrNull { name ->
                headers.indexOf(name).takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim()
            }.orEmpty()

        val timeMs = parseEpochMs(col("交易时间", "交易创建时间"), zoneId) ?: return null
        val direction = col("收/支")
        val status = col("交易状态")
        if (status.contains("交易关闭")) return null

        val rawAmount = cleanAmountString(col("金额", "金额（元）")) ?: return null
        val itemName = col("商品说明", "商品名称")
        val counterParty = col("交易对方")
        val isOwnWalletCounterParty = counterParty.isBlank() || counterParty == "/" ||
            counterParty.contains("支付宝") || counterParty.contains("余额") || counterParty.contains("银行")
        val isInternalTransfer = direction == "不计收支" || direction == "/" ||
            itemName.contains("余额宝") || counterParty.contains("余额宝") ||
            itemName.contains("花呗还款") || itemName.contains("信用卡还款") || itemName.contains("借呗还款") ||
            itemName.contains("零钱充值") || itemName.contains("零钱提现") ||
            itemName.contains("支付宝余额充值") || itemName.contains("支付宝提现") ||
            itemName.contains("余额提现") || itemName.contains("提现-") ||
            (isOwnWalletCounterParty && (itemName.contains("提现") || itemName.contains("充值")))
        val txType = when {
            status.contains("退款") && direction != "支出" -> TransactionType.REFUND
            isInternalTransfer -> TransactionType.TRANSFER
            direction == "支出" -> TransactionType.EXPENSE
            direction == "收入" -> TransactionType.INCOME
            else -> return null
        }

        val alipayItem = buildList {
            col("商品说明", "商品名称").takeUnless { it.isBlank() || it == "/" }?.let { add(it) }
            col("备注").takeUnless { it.isBlank() || it == "/" }?.let { remark ->
                if (none { it.contains(remark, ignoreCase = true) }) add(remark)
            }
        }.joinToString(" · ")

        return ParsedStatementRow(
            dialect = StatementDialect.ALIPAY_CSV,
            occurredAtEpochMs = timeMs,
            txType = txType,
            merchant = col("交易对方"),
            itemDescription = alipayItem,
            originalCurrency = "CNY",
            originalAmountRaw = rawAmount,
            billingCurrency = "CNY",
            billingAmountRaw = rawAmount,
            foreignFeeRaw = null,
            accountRaw = col("收/付款方式").ifBlank { null },
            externalOrderId = col("交易订单号", "交易号").trim('\t').ifBlank { null },
        )
    }

    private fun parseMastercardBankRow(
        headers: List<String>,
        cols: List<String>,
        zoneId: ZoneId,
    ): ParsedStatementRow? {
        fun col(vararg names: String): String {
            for (name in names) {
                val idx = headers.indexOfFirst { it.equals(name, ignoreCase = true) || it.contains(name, ignoreCase = true) }
                if (idx >= 0) return cols.getOrNull(idx).orEmpty().trim()
            }
            return ""
        }

        val timeMs = parseEpochMs(col("交易日期", "交易时间", "Transaction Date", "Date"), zoneId) ?: return null
        val origAmtStr = col("原币金额", "Original Amount")
        val billAmtStr = col("入账金额", "Billing Amount")
        val isRefund = origAmtStr.startsWith("-") || billAmtStr.startsWith("-") ||
            col("交易类型", "Type").contains("退", ignoreCase = true) ||
            col("交易类型", "Type").contains("refund", ignoreCase = true)

        val cleanOrig = cleanAmountString(origAmtStr) ?: return null
        val cleanBill = cleanAmountString(billAmtStr)
        val origCur = normalizeIso(col("原币种", "Original Currency").ifBlank { "USD" })
        val billCur = normalizeIso(col("入账币种", "Billing Currency").ifBlank { "CNY" })
        val fee = cleanAmountString(col("手续费", "境外手续费", "Fee"))
        val cardLast4 = col("卡尾号", "卡号末四位", "Card Last4").filter { it.isDigit() }.takeLast(4)

        return ParsedStatementRow(
            dialect = StatementDialect.MASTERCARD_BANK_CSV,
            occurredAtEpochMs = timeMs,
            txType = if (isRefund) TransactionType.REFUND else TransactionType.EXPENSE,
            merchant = col("商户名称", "交易描述", "Merchant", "Description"),
            itemDescription = "",
            originalCurrency = origCur,
            originalAmountRaw = cleanOrig,
            billingCurrency = if (cleanBill != null) billCur else null,
            billingAmountRaw = cleanBill,
            foreignFeeRaw = fee,
            accountRaw = cardLast4.takeIf { it.length == 4 }?.let { "CARD_$it" },
            externalOrderId = col("参考号", "Reference", "交易流水号").ifBlank { null },
        )
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = ArrayList<String>(12)
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result += current.toString()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        result += current.toString()
        return result
    }

    private fun parseEpochMs(raw: String, zoneId: ZoneId): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        for (fmt in dateTimeFormatters) {
            runCatching {
                return LocalDateTime.parse(trimmed, fmt).atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        for (fmt in dateOnlyFormatters) {
            runCatching {
                return LocalDate.parse(trimmed, fmt).atStartOfDay(zoneId).toInstant().toEpochMilli()
            }
        }
        // 微信官方导出的 .xlsx 文件中「交易时间」为 Excel 序列日期浮点数（如 46365.79005787037 = 2026-12-09 18:57:41）
        val serial = trimmed.toDoubleOrNull()
        if (serial != null && serial >= 20_000.0 && serial <= 80_000.0) {
            val wholeDays = kotlin.math.floor(serial).toLong()
            val fracSeconds = kotlin.math.round((serial - wholeDays) * 86_400.0).toLong()
            return LocalDate.of(1899, 12, 30)
                .atStartOfDay()
                .plusDays(wholeDays)
                .plusSeconds(fracSeconds)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }
        return null
    }

    private fun cleanAmountString(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("+")
            .removePrefix("-")
            .replace("¥", "")
            .replace("￥", "")
            .replace("$", "")
            .replace(",", "")
            .trim()
        return cleaned.takeIf { it.isNotEmpty() && Regex("^\\d+(?:\\.\\d{1,3})?$").matches(it) }
    }

    private fun normalizeIso(token: String): String = when (token.trim().uppercase()) {
        "RMB", "人民币" -> "CNY"
        else -> token.trim().uppercase().take(3)
    }
}
