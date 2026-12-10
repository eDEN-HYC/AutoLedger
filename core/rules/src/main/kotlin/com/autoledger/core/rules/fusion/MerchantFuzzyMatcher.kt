package com.autoledger.core.rules.fusion

/**
 * 商户名模糊匹配器：
 * 专门处理境外卡预授权与正式入账时商户后缀变化的问题，例如：
 * - 预授权：`GOOGLE*GOOGLE*ONE 01M  SINGAPORE     SGP`
 * - 扣款：  `GOOGLE*GOOGLE*ONE 01M\8 MARINA BOULEVARD`
 *
 * 综合「归一化前缀重合度」与「核心词元 Jaccard/重叠率」输出 [0.0, 1.0] 相似度分值。
 */
object MerchantFuzzyMatcher {

    private val separatorRegex = Regex("[\\s\\p{Punct}·—–（）()【】\\[\\]\\\\/*]+")

    fun normalize(raw: String): String =
        raw.trim().lowercase().replace(separatorRegex, "")

    fun tokenize(raw: String): Set<String> =
        raw.trim()
            .lowercase()
            .split(separatorRegex)
            .filter { it.length >= 2 }
            .toSet()

    fun similarity(a: String, b: String): Double {
        val normA = normalize(a)
        val normB = normalize(b)
        if (normA.isEmpty() || normB.isEmpty()) return 0.0
        if (normA == normB) return 1.0
        if (normA.contains(normB) || normB.contains(normA)) {
            val minLen = minOf(normA.length, normB.length)
            if (minLen >= 4) return 0.92
        }

        // 1. 公共前缀得分（针对 "GOOGLE*GOOGLE*ONE 01M ..." 后缀变更为地址/城市名的场景）
        val commonPrefixLen = commonPrefixLength(normA, normB)
        val shorterLen = minOf(normA.length, normB.length)
        val prefixScore = if (commonPrefixLen >= 6) {
            (commonPrefixLen.toDouble() / shorterLen.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        // 2. 词元重叠率（Overlap Coefficient）
        val tokensA = tokenize(a)
        val tokensB = tokenize(b)
        val tokenScore = if (tokensA.isNotEmpty() && tokensB.isNotEmpty()) {
            val intersection = tokensA.intersect(tokensB).size.toDouble()
            val minTokens = minOf(tokensA.size, tokensB.size).toDouble()
            intersection / minTokens
        } else {
            0.0
        }

        return maxOf(prefixScore, tokenScore)
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        val limit = minOf(a.length, b.length)
        var i = 0
        while (i < limit && a[i] == b[i]) {
            i++
        }
        return i
    }
}
