package com.autoledger.feature.capture.pipeline

import com.autoledger.core.model.CaptureChannel
import java.security.MessageDigest

/**
 * 统一幂等指纹生成器：
 * - 无障碍读屏：按 30 秒时间桶分桶，避免停留在支付成功页时 UI 重绘导致重复记账，同时不误伤 1 分钟后的同金额二次消费。
 * - 通知栏：按通知 postTime + 归一化内容哈希，防止 Android 通知重发或展开重推重复入账。
 * - 短信（实时 & 历史补录共用）：按发件人 + 短信时间戳（秒级）+ 归一化正文哈希，保证历史补录与实时监听 100% 幂等。
 */
object SourceHashGenerator {

    fun forAccessibility(
        packageName: String,
        normalizedPayload: String,
        capturedAtEpochMs: Long,
        bucketMs: Long = 30_000L,
    ): String {
        val bucket = capturedAtEpochMs / bucketMs
        return sha256("${CaptureChannel.ACCESSIBILITY.name}|$packageName|$bucket|${normalize(normalizedPayload)}")
    }

    /**
     * 当账单详情页包含明确交易单号或支付时间戳时，使用确定性主键生成永久幂等指纹，
     * 防止用户多次点开同一笔历史账单详情导致重复记账。
     */
    fun forAccessibilityStable(
        packageName: String,
        stableKey: String,
        normalizedPayload: String,
    ): String = sha256("${CaptureChannel.ACCESSIBILITY.name}|STABLE|$packageName|${normalize(stableKey)}|${normalize(normalizedPayload)}")

    fun forNotification(
        packageName: String,
        postTimeEpochMs: Long,
        title: String,
        body: String,
    ): String {
        val bucket = postTimeEpochMs / 10_000L
        return sha256("${CaptureChannel.NOTIFICATION.name}|$packageName|$bucket|${normalize(title)}|${normalize(body)}")
    }

    fun forSms(
        sender: String,
        smsTimestampEpochMs: Long,
        body: String,
    ): String {
        // 实时广播与系统短信收件箱时间戳可能存在数秒偏差，取 60 秒时间桶并归一化发件人号码（去除 +86/0086）
        val minuteBucket = smsTimestampEpochMs / 60_000L
        return sha256("${CaptureChannel.SMS.name}|${normalizeSmsSender(sender)}|$minuteBucket|${normalize(body)}")
    }

    /**
     * 跨分钟边界与 `+86` 前缀无关的短信内容指纹，供 SmsDeduplicationStore 配合 ±15 分钟时间窗查重。
     */
    fun forSmsContentKey(
        sender: String,
        body: String,
    ): String = sha256("SMS_CONTENT|${normalizeSmsSender(sender)}|${normalize(body)}")

    fun normalizeSmsSender(sender: String): String {
        val compact = sender.trim().replace(Regex("[\\s-]+"), "")
        return when {
            compact.startsWith("+86") -> compact.removePrefix("+86")
            compact.startsWith("0086") -> compact.removePrefix("0086")
            else -> compact
        }.lowercase()
    }

    private fun normalize(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }
}
