package com.autoledger.feature.capture.sms

import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmsDeduplicationTest {

    @Test
    fun normalizesSenderPrefixAndDeduplicatesAcrossMinuteBoundary() {
        val tracker = SmsDedupTracker()
        val body = "您尾号1234的信用卡于12月10日10:00消费USD 20.00（商户OPENAI）。"

        // 实时短信在 10:00:59 到达（带 +86 前缀）
        val realtimeTs = 1_765_332_059_000L
        assertThat(tracker.isDuplicate(null, "+86 95555", realtimeTs, body)).isFalse()
        tracker.markProcessed(null, "+86 95555", realtimeTs, body)

        // 收件箱补录在 10:01:04（跨分钟边界，无 +86 前缀）应判定为重复
        val inboxTs = realtimeTs + 5_000L
        assertThat(tracker.isDuplicate(1001L, "95555", inboxTs, body)).isTrue()

        // 相同发件人规范化一致
        assertThat(SourceHashGenerator.normalizeSmsSender("+86 95555"))
            .isEqualTo(SourceHashGenerator.normalizeSmsSender("95555"))
    }

    @Test
    fun deduplicatesRepeatedBackfillBySmsId() {
        val tracker = SmsDedupTracker()
        val body = "【招商银行】您账户1234于12月10日支出人民币35.00元。"
        val ts = 1_765_332_000_000L

        assertThat(tracker.isDuplicate(42L, "95555", ts, body)).isFalse()
        tracker.markProcessed(42L, "95555", ts, body)

        // 即使间隔很久再次扫描同一条收件箱短信 _id=42，也会被直接跳过
        assertThat(tracker.isDuplicate(42L, "95555", ts + 3_600_000L, body)).isTrue()

        // 不同 _id 且超过 15 分钟时间窗的另一笔短信不被误杀
        assertThat(tracker.isDuplicate(43L, "95555", ts + 20L * 60_000L, body)).isFalse()
    }
}
