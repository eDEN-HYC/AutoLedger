package com.autoledger.feature.capture.accessibility

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * 不可变屏幕文本节点快照（脱离 Android Framework，方便纯 JVM 单元测试验证微信/支付宝页面提取逻辑）。
 */
data class ScreenNodeSnapshot(
    val text: String,
    val contentDescription: String = "",
    val viewId: String = "",
    val depth: Int = 0,
) {
    val displayText: String
        get() = text.ifBlank { contentDescription }.trim()
}

/**
 * 端侧 OCR 识别出的带二维坐标文本行，用于将双栏账单详情还原为标准行。
 */
data class OcrBoxLine(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int,
) {
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

data class ExtractedPaymentScreen(
    val packageName: String,
    val merchant: String,
    val amountWithCurrency: String,
    val paymentMethod: String?,
    val isRefund: Boolean = false,
    val isIncome: Boolean = false,
    val isTransfer: Boolean = false,
    val occurredAtEpochMs: Long? = null,
    val orderId: String? = null,
    val itemDescription: String? = null,
) {
    /**
     * 序列化为规则引擎约定的标准文本，交由 wechat_a11y_* / alipay_a11y_* 规则处理。
     */
    fun toCanonicalRuleText(): String = buildString {
        appendLine(
            when {
                isRefund -> "退款成功"
                isTransfer -> "内部转账"
                isIncome -> "收款成功"
                else -> "支付成功"
            }
        )
        appendLine("商户：$merchant")
        appendLine("实付：$amountWithCurrency")
        if (!paymentMethod.isNullOrBlank()) {
            appendLine("付款方式：$paymentMethod")
        }
        if (!itemDescription.isNullOrBlank()) {
            append("商品：$itemDescription")
        }
    }.trim()
}

/**
 * 微信（com.tencent.mm）与支付宝（com.eg.android.AlipayGphone）支付成功页 / 支付弹窗 / 账单详情页只读提取器。
 * - 同时兼容无障碍节点树（单列节点）与端侧 OCR 重建文本（双栏 `标签 值` 同行）。
 * - 自动识别银行卡/零钱/零钱通/余额宝/信用卡还款等内部账户互转（TRANSFER），不误记为消费支出。
 * - 严格排除「已优惠」「立减」「红包抵扣」「余额」「服务费」与多笔账单列表页统计数字。
 */
object PaymentNodeExtractor {

    const val PKG_WECHAT = "com.tencent.mm"
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"

    private val paySuccessAnchors = setOf(
        "支付成功", "付款成功", "交易成功", "支付完成", "已支付", "已付款", "付款完成",
        "对方已收钱", "对方已收款", "已转账", "已扣款", "交易完成", "已领完", "已领取",
    )
    private val incomeAnchors = setOf(
        "已存入零钱", "收款成功", "已收钱", "已入账",
    )
    private val transferKeywords = listOf(
        "零钱充值", "零钱提现", "提现到", "充值到零钱",
        "零钱通转入", "转入零钱通", "零钱通转出", "从零钱通转出", "转出到零钱", "转出到银行卡",
        "信用卡还款", "还信用卡", "花呗还款", "白条还款", "账单还款",
        "余额宝转入", "余额宝转出", "转入余额宝", "支付宝余额充值", "余额提现",
        "转账到银行卡", "转到银行卡", "银行卡转账", "跨行转账", "他行转账",
        "本人银行卡", "本人账户", "账户互转", "同名转账", "资金归集",
    )
    private val transferStatusAnchors = setOf(
        "提现成功", "提现已到账", "已提现", "转入成功", "转出成功", "还款成功", "已还款",
    )
    private val bankTransferContextLabels = setOf(
        "提现银行", "收款银行", "扣款银行", "转入账户", "转出账户", "还款银行",
    )
    private val billDetailAnchors = setOf(
        "账单详情", "微信支付凭证", "当前状态", "付款金额", "实付金额", "收款方",
        "支付时间", "交易时间", "转账时间", "提现时间", "充值时间", "转入时间", "转出时间",
        "到账时间", "还款时间", "申请时间", "交易单号", "转账单号", "商户全称",
        "支付方式", "付款方式", "提现银行", "收款银行", "扣款银行", "已到账",
    )
    private val refundAnchors = setOf(
        "退款成功", "退款到账", "已全额退款", "已部分退款", "已退款", "已退回", "退款入账",
    )
    private val loadingKeywords = listOf("加载中", "加載中", "加截中", "正在加载", "loading")

    // 独立金额节点：¥38.00 / ￥149.59 / -38.00 / −38.00 / - 38.00 / -¥38.00 / +19.90 / 38.00元
    private val standaloneAmountRegex = Regex(
        "^([+\\-−–—])?\\s*([¥￥$€£]|(?:CNY|USD|SGD|HKD|EUR|GBP|JPY|TWD)\\s?)?\\s*([\\d,]+(?:\\.\\d{1,2})?)元?$"
    )
    // 行内带前缀的金额节点：实付 ¥38.00 / 已支付￥15.00 / 付款金额：38.00元
    private val inlineAmountRegex = Regex(
        "(?:实付|已支付|已付款|付款金额|支付金额|退款金额|提现金额|充值金额|转账金额|还款金额|金额)[:：\\s]*([+\\-−–—])?\\s*([¥￥$€£]|(?:CNY|USD|SGD|HKD|EUR|GBP|JPY|TWD)\\s?)?\\s*([\\d,]+(?:\\.\\d{1,2})?)元?"
    )
    // 带货币符号的任意金额子串（如 "微信支付 ¥15.00"）
    private val currencyPrefixedAmountRegex = Regex("([+\\-−–—])?\\s*([¥￥$€£])\\s?([\\d,]+(?:\\.\\d{1,2})?)")

    private val dateTimeCnRegex = Regex(
        "(20\\d{2})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日\\s*(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?"
    )
    private val dateTimeIsoRegex = Regex(
        "(20\\d{2})[-/](\\d{1,2})[-/](\\d{1,2})\\s+(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?"
    )

    private val noiseContextKeywords = listOf(
        "优惠", "立减", "红包", "抵扣", "积分", "余额", "可用额度", "原价", "省", "满减", "代金券",
        "服务费", "手续费", "单号", "KB/s", "MB/s", "°C",
    )
    private val paymentMethodKeywords = listOf(
        "零钱通", "零钱", "花呗", "余额宝", "亲情卡",
        "银行", "信用卡", "借记卡", "储蓄卡", "Mastercard", "万事达", "Visa",
    )
    private val primaryMerchantLabels = setOf("收款方", "收款商户", "对方账户")
    private val secondaryMerchantLabels = setOf("商户全称", "商户")
    private val itemLabels = setOf("商品说明", "商品", "转账说明")
    private val paymentMethodLabels = setOf(
        "付款方式", "支付方式", "扣款方式", "退款方式", "退款去向", "入账方式",
        "提现银行", "收款银行", "扣款银行", "转入账户", "转出账户", "还款银行",
    )
    private val orderIdLabels = setOf("交易单号", "转账单号", "退款单号", "提现单号", "充值单号", "订单号")
    private val timeLabels = setOf(
        "支付时间", "交易时间", "转账时间", "收款时间", "退款时间", "创建时间",
        "提现时间", "充值时间", "转入时间", "转出时间", "到账时间", "还款时间", "申请时间",
    )

    private val nonMerchantUiTokens = setOf(
        "完成", "返回", "关闭", "账单详情", "全部账单", "微信支付", "微信支付凭证", "支付宝",
        "¥", "￥", "当前状态", "账单服务", "常见问题", "对订单有疑惑", "联系商户",
        "支付时间", "交易时间", "转账时间", "收款时间", "退款时间", "提现时间", "充值时间",
        "转入时间", "转出时间", "到账时间", "还款时间", "申请时间",
        "支付方式", "付款方式", "提现银行", "收款银行", "扣款银行", "转入账户", "转出账户",
        "交易单号", "商户单号", "转账单号", "提现单号", "充值单号", "收单机构", "清算机构",
        "查看往来记录", "电子凭证", "申请开票", "申请电子回单", "商品", "商品说明", "商户全称",
        "收款方", "定位到聊天位置", "转账说明", "服务", "服务费", "手续费", "X", "✕",
    )

    /**
     * 隐私白名单：仅在微信/支付宝的支付、账单、钱包、转账、WebView 账单页允许端侧内存 OCR 兜底，
     * 绝不对普通微信聊天页（LauncherUI / ChattingUI）或朋友圈（SnsTimeLineUI）触发截屏。
     */
    fun isOcrFallbackAllowed(packageName: String, activityClassName: String): Boolean {
        if (activityClassName.isBlank()) return false
        val lower = activityClassName.lowercase()
        return when (packageName) {
            PKG_WECHAT -> {
                if (lower.contains("launcherui") ||
                    lower.contains("chatting") ||
                    lower.contains("sns") ||
                    lower.contains("finder") ||
                    lower.contains("contact") ||
                    lower.contains("setting")
                ) {
                    false
                } else {
                    lower.contains("mmwebviewui") ||
                        lower.contains("uipagefragmentactivity") ||
                        lower.contains("wallet") ||
                        lower.contains("pay") ||
                        lower.contains("remittance") ||
                        lower.contains("bill") ||
                        lower.contains("order") ||
                        lower.contains("collect") ||
                        lower.contains("honeypay") ||
                        lower.contains("luckymoney")
                }
            }
            PKG_ALIPAY -> {
                lower.contains("pay") ||
                    lower.contains("bill") ||
                    lower.contains("trade") ||
                    lower.contains("order") ||
                    lower.contains("result") ||
                    lower.contains("cashier") ||
                    lower.contains("msp") ||
                    lower.contains("detail") ||
                    lower.contains("nebula") ||
                    lower.contains("h5activity")
            }
            else -> false
        }
    }

    /**
     * 将 ML Kit OCR 返回的带坐标行按 Y 轴归组、X 轴排序重建为双栏对齐文本快照。
     */
    fun buildSnapshotsFromOcr(lines: List<OcrBoxLine>): List<ScreenNodeSnapshot> {
        val valid = lines.filter { it.text.isNotBlank() }.sortedBy { it.centerY }
        if (valid.isEmpty()) return emptyList()

        val rows = mutableListOf<MutableList<OcrBoxLine>>()
        for (line in valid) {
            val matchingRow = rows.lastOrNull { row ->
                val anchor = row.first()
                val tolerance = maxOf(anchor.height, line.height) * 0.65
                abs(line.centerY - anchor.centerY) <= tolerance
            }
            if (matchingRow != null) {
                matchingRow += line
            } else {
                rows += mutableListOf(line)
            }
        }

        return rows.map { row ->
            val merged = row.sortedBy { it.left }.joinToString(" ") { it.text.trim() }
            ScreenNodeSnapshot(text = merged)
        }
    }

    /**
     * 判断 OCR 捕获到的页面是否正处于 WebView「加载中」过渡态（避免消耗冷却时间导致漏记）。
     */
    fun isLoadingPlaceholder(nodes: List<ScreenNodeSnapshot>): Boolean {
        val lines = nodes.map { it.displayText }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return true
        val hasBillField = lines.any { line ->
            billDetailAnchors.any { line.contains(it) } ||
                paySuccessAnchors.any { line.contains(it) } ||
                refundAnchors.any { line.contains(it) }
        }
        if (hasBillField) return false
        if (lines.any { line -> loadingKeywords.any { line.contains(it, ignoreCase = true) } }) return true
        return lines.size <= 2
    }

    /**
     * 判断页面是否为多笔「账单列表」页（如微信 `账单 | 筛选交易 | 收支统计 | 支出¥... 收入¥...`）。
     */
    fun isBillListScreen(nodes: List<ScreenNodeSnapshot>): Boolean {
        val lines = nodes.map { it.displayText }.filter { it.isNotBlank() }
        val hasStrongSingleBillField = lines.any {
            it.contains("当前状态") || it.contains("交易单号") || it.contains("转账单号") ||
                it.contains("提现单号") || it.contains("充值单号") ||
                it.contains("付款方式") || it.contains("支付方式") || it.contains("支付时间") ||
                it.contains("提现银行") || it.contains("收款银行") || it.contains("提现时间") || it.contains("充值时间")
        }
        if (hasStrongSingleBillField) return false
        return lines.any {
            it.contains("收支统计") || it.contains("筛选交易") || it.contains("查找交易") ||
                it.contains("全部交易类型") || it.contains("月账单")
        } || (lines.any { it.contains("支出") } && lines.any { it.contains("收入") } && lines.any { it.contains("筛选") || it.contains("统计") })
    }

    fun looksPaymentRelated(nodes: List<ScreenNodeSnapshot>): Boolean {
        if (isBillListScreen(nodes)) return false
        val lines = nodes.map { it.displayText }.filter { it.isNotBlank() }
        return lines.any { line ->
            paySuccessAnchors.any { line.contains(it) } ||
                billDetailAnchors.any { line.contains(it) } ||
                refundAnchors.any { line.contains(it) } ||
                incomeAnchors.any { line.contains(it) } ||
                transferStatusAnchors.any { line.contains(it) } ||
                transferKeywords.any { line.contains(it) }
        }
    }

    fun extract(
        packageName: String,
        nodes: List<ScreenNodeSnapshot>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ExtractedPaymentScreen? {
        if (packageName != PKG_WECHAT && packageName != PKG_ALIPAY) return null

        val lines = nodes.map { it.displayText }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return null

        // 排除“输入密码/确认付款”尚未真正支付完成的弹窗
        val isPendingPasswordPrompt = lines.any {
            it.contains("请输入支付密码") || it.contains("指纹支付") || it.contains("面容支付") || it.contains("立即付款")
        }
        val hasSuccessAnchor = lines.any { line -> paySuccessAnchors.any { line.contains(it) } }
        val isRefund = lines.any { line -> refundAnchors.any { line.contains(it) } }
        val hasIncomeAnchor = lines.any { line ->
            !line.contains("对方已收钱") && !line.contains("对方已收款") && incomeAnchors.any { line.contains(it) }
        }
        val hasTransferKeyword = lines.any { line ->
            transferKeywords.any { line.contains(it) } || transferStatusAnchors.any { line.contains(it) }
        }
        val hasBankTransferContext = lines.any { line ->
            bankTransferContextLabels.any { line.contains(it) }
        }
        val hasArrivedStatus = lines.any { it.contains("已到账") || it.contains("处理中") }

        if (isPendingPasswordPrompt && !hasSuccessAnchor && !isRefund && !hasTransferKeyword) return null

        // 排除多笔账单列表页
        if (isBillListScreen(nodes)) return null

        val hasStrongSingleBillField = lines.any {
            it.contains("当前状态") || it.contains("交易单号") || it.contains("转账单号") ||
                it.contains("提现单号") || it.contains("充值单号") ||
                it.contains("付款方式") || it.contains("支付方式") || it.contains("支付时间") ||
                it.contains("提现银行") || it.contains("收款银行") || it.contains("提现时间") || it.contains("充值时间")
        }

        val isPayScreen = isRefund ||
            hasSuccessAnchor ||
            hasTransferKeyword ||
            (hasBankTransferContext && (hasArrivedStatus || hasStrongSingleBillField)) ||
            (hasIncomeAnchor && hasStrongSingleBillField) ||
            (lines.any { line -> billDetailAnchors.any { line.contains(it) } } &&
                (hasStrongSingleBillField || lines.any { it.contains("支付") || it.contains("付款") || it.contains("扣款") || it.contains("完成") || it.contains("到账") }))

        if (!isPayScreen) return null

        val amountWithSign = extractPaidAmount(lines) ?: return null

        // 微信「已全额退款」的原支出详情页金额带负号（如 -19.90），不应误判为退款入账；
        // 真正的退款入账页金额带正号（+19.90）或商户标题含「退款」/「退款到账」。
        val effectiveIsRefund = isRefund && (
            amountWithSign.sign != "-" ||
                lines.any { it.contains("-退款") || it.contains("退款到账") || it.contains("退款入账") }
            )

        val isTransfer = !effectiveIsRefund && (
            hasTransferKeyword ||
                hasBankTransferContext ||
                (hasArrivedStatus && lines.any { it.contains("银行") || it.contains("储蓄卡") || it.contains("信用卡") })
            )
        val isIncome = !effectiveIsRefund && !isTransfer && !hasSuccessAnchor && (
            amountWithSign.sign == "+" || (hasIncomeAnchor && amountWithSign.sign != "-")
            )

        val paymentMethod = extractPaymentMethod(lines)
        val itemDescription = extractItemDescription(lines)
        val merchant = extractMerchant(lines, amountWithSign.amount, paymentMethod, itemDescription)
            ?: when {
                isTransfer -> if (packageName == PKG_WECHAT) "微信账户互转" else "支付宝账户互转"
                packageName == PKG_WECHAT -> "微信支付商户"
                else -> "支付宝商户"
            }
        val occurredAtEpochMs = extractPaymentTimeEpochMs(lines, zoneId)
        val orderId = extractOrderId(lines)

        return ExtractedPaymentScreen(
            packageName = packageName,
            merchant = merchant,
            amountWithCurrency = amountWithSign.amount,
            paymentMethod = paymentMethod,
            isRefund = effectiveIsRefund,
            isIncome = isIncome,
            isTransfer = isTransfer,
            occurredAtEpochMs = occurredAtEpochMs,
            orderId = orderId,
            itemDescription = itemDescription,
        )
    }

    private data class ParsedAmount(
        val amount: String,
        val sign: String,
    )

    private fun normalizeSign(raw: String): String = when (raw.trim()) {
        "+", "＋" -> "+"
        "-", "−", "–", "—" -> "-"
        else -> ""
    }

    private fun extractPaidAmount(lines: List<String>): ParsedAmount? {
        // 策略 1：行内明确标注「实付 / 已支付 / 付款金额 / 提现金额 / 充值金额 / 退款金额」的节点
        for (line in lines) {
            if (isNoiseLine(line)) continue
            val inlineMatch = inlineAmountRegex.find(line)
            if (inlineMatch != null) {
                val sign = normalizeSign(inlineMatch.groupValues[1])
                val cur = inlineMatch.groupValues[2].trim().ifEmpty { "¥" }
                val num = inlineMatch.groupValues[3]
                return ParsedAmount("$cur$num", sign)
            }
        }

        // 策略 2：独立的带货币符号或正负号金额节点（如 "¥38.00"、"￥149.59"、微信账单详情 "-38.00"、"+20.00"、"38.00元"）
        for (i in lines.indices) {
            val line = lines[i]
            val prev = lines.getOrNull(i - 1).orEmpty()
            if (isNoiseLine(line) || isNoiseLine(prev)) continue
            if (line.contains(':') || line.contains('：')) continue

            val match = standaloneAmountRegex.matchEntire(line)
            if (match != null) {
                val sign = normalizeSign(match.groupValues[1])
                val currency = match.groupValues[2].trim()
                val num = match.groupValues[3]
                val hasTwoDecimals = Regex(".*\\.\\d{2}$").matches(num)
                if (currency.isNotEmpty() || line.endsWith("元") || (sign.isNotEmpty() && num.contains('.')) || hasTwoDecimals) {
                    val normalizedCurrency = currency.ifEmpty { "¥" }
                    return ParsedAmount("$normalizedCurrency$num", sign)
                }
            }
        }

        // 策略 3：货币符号或正负号与数字拆在两个相邻 TextView（如 ["¥", "38.00"] 或 ["-", "38.00"]）
        for (i in 0 until lines.size - 1) {
            val cur = lines[i]
            val next = lines[i + 1]
            if ((cur == "¥" || cur == "￥" || cur == "$" || cur == "-" || cur == "−" || cur == "+") &&
                Regex("^[\\d,]+(?:\\.\\d{1,2})?$").matches(next)
            ) {
                val prev = lines.getOrNull(i - 1).orEmpty()
                if (!isNoiseLine(prev)) {
                    val sign = normalizeSign(cur)
                    val sym = if (sign.isNotEmpty()) "¥" else cur
                    return ParsedAmount("$sym$next", sign)
                }
            }
        }

        // 策略 4：兜底匹配非干扰行内带货币符号的金额（如 "已向星巴克付款 ¥38.00"）
        for (line in lines) {
            if (isNoiseLine(line)) continue
            val m = currencyPrefixedAmountRegex.find(line)
            if (m != null) {
                val sign = normalizeSign(m.groupValues[1])
                return ParsedAmount("${m.groupValues[2]}${m.groupValues[3]}", sign)
            }
        }

        return null
    }

    private fun extractPaymentMethod(lines: List<String>): String? {
        for (i in 0 until lines.size - 1) {
            if (lines[i] in paymentMethodLabels) {
                val value = lines[i + 1]
                if (value.isNotBlank() && value !in primaryMerchantLabels && value !in secondaryMerchantLabels && !isNoiseLine(value)) {
                    return value
                }
            }
        }
        for (line in lines) {
            val inline = Regex("(?:付款方式|支付方式|扣款方式|退款方式|退款去向|入账方式|提现银行|收款银行|扣款银行|转入账户|转出账户|还款银行)[:：\\s]+(.+)")
                .find(line)?.groupValues?.get(1)?.trim()
            if (!inline.isNullOrBlank() && !isNoiseLine(inline)) return inline
        }
        return lines.firstOrNull { line ->
            line.length <= 28 &&
                !isNoiseLine(line) &&
                !line.contains("当前状态") &&
                !line.contains("账单") &&
                paymentMethodKeywords.any { line.contains(it, ignoreCase = true) }
        }
    }

    private fun extractItemDescription(lines: List<String>): String? {
        for (i in 0 until lines.size - 1) {
            if (lines[i] in itemLabels) {
                val candidate = lines[i + 1].trim()
                if (candidate.isNotBlank() && candidate !in nonMerchantUiTokens) return candidate
            }
        }
        for (line in lines) {
            val inline = Regex("^(?:商品说明|商品|转账说明)[:：\\s]+(.+)$").find(line)?.groupValues?.get(1)?.trim()
            if (!inline.isNullOrBlank()) return inline
        }
        return null
    }

    private fun extractMerchant(
        lines: List<String>,
        extractedAmount: String,
        paymentMethod: String?,
        itemDescription: String?,
    ): String? {
        // 1. 明确「收款方 / 收款商户 / 对方账户」标签
        for (i in 0 until lines.size - 1) {
            if (lines[i] in primaryMerchantLabels) {
                val candidate = lines[i + 1]
                if (candidate.isNotBlank() && candidate != extractedAmount && candidate != paymentMethod) {
                    return candidate
                }
            }
        }
        for (line in lines) {
            val inline = Regex("^(?:收款方|收款商户|对方账户)[:：\\s]+(.+)$").find(line)?.groupValues?.get(1)?.trim()
            if (!inline.isNullOrBlank() && inline != extractedAmount) return inline
        }

        // 2. 紧邻金额上方的商户标题行（微信账单详情顶部最干净的商户简称，如「星巴克咖啡」「零钱充值」「零钱提现」）
        val numPart = extractedAmount.replace(Regex("^[¥￥$€£A-Z\\s]+"), "")
        val amountIndex = lines.indexOfFirst { it.contains(numPart) }
        if (amountIndex > 0) {
            for (idx in (amountIndex - 1) downTo maxOf(0, amountIndex - 3)) {
                val candidate = lines[idx]
                if (isPlausibleMerchantLine(candidate, paymentMethod)) {
                    return candidate
                }
            }
        }

        // 3. 回退「商户全称 / 商户」
        for (i in 0 until lines.size - 1) {
            if (lines[i] in secondaryMerchantLabels) {
                val candidate = lines[i + 1]
                if (candidate.isNotBlank() && candidate != extractedAmount && candidate != paymentMethod) {
                    return candidate
                }
            }
        }
        for (line in lines) {
            val inline = Regex("^(?:商户全称|商户)[:：\\s]+(.+)$").find(line)?.groupValues?.get(1)?.trim()
            if (!inline.isNullOrBlank() && inline != extractedAmount) return inline
        }

        // 4. 最后回退商品说明
        return itemDescription?.takeIf { it.isNotBlank() }
    }

    private fun extractPaymentTimeEpochMs(lines: List<String>, zoneId: ZoneId): Long? {
        val prioritized = buildList {
            for (i in lines.indices) {
                val line = lines[i]
                if (timeLabels.any { line.contains(it) }) {
                    add(line)
                    lines.getOrNull(i + 1)?.let { add(it) }
                }
            }
            addAll(lines)
        }
        for (line in prioritized) {
            parseDateTime(line, zoneId)?.let { return it }
        }
        return null
    }

    private fun parseDateTime(text: String, zoneId: ZoneId): Long? {
        val m = dateTimeCnRegex.find(text) ?: dateTimeIsoRegex.find(text) ?: return null
        return runCatching {
            val year = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt()
            val day = m.groupValues[3].toInt()
            val hour = m.groupValues[4].toInt()
            val minute = m.groupValues[5].toInt()
            val second = m.groupValues[6].takeIf { it.isNotBlank() }?.toInt() ?: 0
            LocalDateTime.of(year, month, day, hour, minute, second)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    private fun extractOrderId(lines: List<String>): String? {
        for (i in lines.indices) {
            val line = lines[i]
            if (line in orderIdLabels) {
                val next = lines.getOrNull(i + 1)?.replace("\\s+".toRegex(), "").orEmpty()
                if (Regex("^[A-Za-z0-9]{12,48}$").matches(next)) return next
            }
            val inline = Regex("(?:交易单号|转账单号|退款单号|提现单号|充值单号|订单号)[:：\\s]+([A-Za-z0-9\\s]{12,52})")
                .find(line)?.groupValues?.get(1)?.replace("\\s+".toRegex(), "")
            if (!inline.isNullOrBlank() && inline.length in 12..48) return inline
        }
        return null
    }

    private fun isPlausibleMerchantLine(line: String, paymentMethod: String?): Boolean {
        if (line.length !in 2..40) return false
        if (line == paymentMethod) return false
        if (line in paySuccessAnchors || line in billDetailAnchors || line in refundAnchors || line in incomeAnchors || line in transferStatusAnchors) return false
        if (line in nonMerchantUiTokens) return false
        if (nonMerchantUiTokens.any { token -> token.length >= 3 && line.startsWith("$token ") }) return false
        if (isNoiseLine(line)) return false
        if (standaloneAmountRegex.matches(line)) return false
        if (Regex("^\\d{1,2}[:：]\\d{2}$").matches(line)) return false
        if (Regex("^[\\d.%]+$").matches(line)) return false
        return true
    }

    private fun isNoiseLine(line: String): Boolean =
        noiseContextKeywords.any { line.contains(it) }
}
