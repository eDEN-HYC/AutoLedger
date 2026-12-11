package com.autoledger.feature.reconcile.ocr

/**
 * 带二维坐标的离线 OCR 文本行，用于在截图里还原左右对齐的「标签 - 值」结构（如 `付款方式   招商银行借记卡(1234)`）。
 */
data class OcrPositionedLine(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int,
) {
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/**
 * 离线截图 OCR 文本重建器：
 * 将同一水平行的 OCR 文本按 X 坐标从左到右拼接，避免左右双栏账单详情页（左列标签、右列数值）错位。
 */
object OcrTextNormalizer {

    fun reconstructLines(lines: List<OcrPositionedLine>): String {
        val valid = lines.filter { it.text.isNotBlank() }.sortedBy { it.centerY }
        if (valid.isEmpty()) return ""

        val rows = mutableListOf<MutableList<OcrPositionedLine>>()
        for (line in valid) {
            val matchingRow = rows.lastOrNull { row ->
                val anchor = row.first()
                val tolerance = maxOf(anchor.height, line.height) * 0.6
                kotlin.math.abs(line.centerY - anchor.centerY) <= tolerance
            }
            if (matchingRow != null) {
                matchingRow += line
            } else {
                rows += mutableListOf(line)
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString(" ") { it.text.trim() }
        }
    }

    /**
     * 检测 OCR 截图文本归属来源（微信 / 支付宝 / 通用银行账单截图），便于复用现有规则集。
     */
    fun inferSourceOrigin(ocrText: String): String = when {
        ocrText.contains("微信支付") || ocrText.contains("零钱通") || ocrText.contains("服务商户") -> "com.tencent.mm"
        ocrText.contains("支付宝") || ocrText.contains("花呗") || ocrText.contains("余额宝") -> "com.eg.android.AlipayGphone"
        ocrText.contains("招商银行") || ocrText.contains("掌上生活") -> "cmb.pb"
        ocrText.contains("工商银行") -> "com.icbc"
        else -> "ocr_screenshot"
    }
}
