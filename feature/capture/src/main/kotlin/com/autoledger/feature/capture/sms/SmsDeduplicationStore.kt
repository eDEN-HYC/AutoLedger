package com.autoledger.feature.capture.sms

import android.content.Context
import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * 持久化短信去重存储：
 * 1. 按系统收件箱唯一 `_id` 查重，确保「历史短信补录」重复执行时不会反复导入同一条短信（即使原交易被编辑、合并或删除）。
 * 2. 按「归一化发件人 + 归一化正文」指纹配合 ±15 分钟时间窗查重，彻底消除实时广播（SMSC 时间戳）与
 *    收件箱补录（本地接收时间戳 / `+86` 前缀差异）跨分钟边界导致的重复入账。
 */
@Singleton
class SmsDeduplicationStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val tracker = SmsDedupTracker()

    init {
        loadFromPrefs()
    }

    @Synchronized
    fun isDuplicate(
        smsId: Long?,
        sender: String,
        timestampMs: Long,
        body: String,
    ): Boolean = tracker.isDuplicate(smsId, sender, timestampMs, body)

    @Synchronized
    fun markProcessed(
        smsId: Long?,
        sender: String,
        timestampMs: Long,
        body: String,
    ) {
        val changed = tracker.markProcessed(smsId, sender, timestampMs, body)
        if (changed) {
            persistToPrefs()
        }
    }

    private fun loadFromPrefs() {
        val idsJson = prefs.getString(KEY_SMS_IDS, null)
        if (!idsJson.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(idsJson)
                val ids = ArrayList<Long>(arr.length())
                for (i in 0 until arr.length()) {
                    ids += arr.optLong(i, -1L)
                }
                tracker.restoreIds(ids.filter { it >= 0L })
            }
        }
        val fpJson = prefs.getString(KEY_CONTENT_FPS, null)
        if (!fpJson.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(fpJson)
                val pairs = mutableListOf<Pair<String, Long>>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    pairs += key to obj.optLong(key, 0L)
                }
                tracker.restoreFingerprints(pairs)
            }
        }
    }

    private fun persistToPrefs() {
        val idArray = JSONArray()
        tracker.snapshotIds().forEach { idArray.put(it) }
        val fpObj = JSONObject()
        tracker.snapshotFingerprints().forEach { (key, ts) -> fpObj.put(key, ts) }
        prefs.edit()
            .putString(KEY_SMS_IDS, idArray.toString())
            .putString(KEY_CONTENT_FPS, fpObj.toString())
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "autoledger_sms_dedup"
        private const val KEY_SMS_IDS = "processed_sms_ids_v1"
        private const val KEY_CONTENT_FPS = "processed_sms_content_fps_v1"
    }
}

/**
 * 纯 Kotlin 内存去重状态机（便于 JVM 单元测试）。
 */
internal class SmsDedupTracker(
    private val maxEntries: Int = 3000,
    private val contentWindowMs: Long = 15L * 60L * 1000L,
) {
    private val processedIds = LinkedHashSet<Long>()
    private val contentFingerprints = LinkedHashMap<String, Long>()

    fun isDuplicate(
        smsId: Long?,
        sender: String,
        timestampMs: Long,
        body: String,
    ): Boolean {
        if (smsId != null && smsId >= 0L && smsId in processedIds) {
            return true
        }
        val contentKey = SourceHashGenerator.forSmsContentKey(sender, body)
        val prevTs = contentFingerprints[contentKey] ?: return false
        return abs(timestampMs - prevTs) <= contentWindowMs
    }

    fun markProcessed(
        smsId: Long?,
        sender: String,
        timestampMs: Long,
        body: String,
    ): Boolean {
        var changed = false
        if (smsId != null && smsId >= 0L) {
            if (processedIds.remove(smsId)) {
                processedIds.add(smsId)
            } else {
                processedIds.add(smsId)
                changed = true
            }
            while (processedIds.size > maxEntries) {
                val oldest = processedIds.first()
                processedIds.remove(oldest)
            }
        }

        val contentKey = SourceHashGenerator.forSmsContentKey(sender, body)
        val prev = contentFingerprints.remove(contentKey)
        contentFingerprints[contentKey] = timestampMs
        if (prev != timestampMs) {
            changed = true
        }
        while (contentFingerprints.size > maxEntries) {
            val oldestKey = contentFingerprints.entries.first().key
            contentFingerprints.remove(oldestKey)
        }
        return changed
    }

    fun restoreIds(ids: List<Long>) {
        processedIds.clear()
        ids.takeLast(maxEntries).forEach { processedIds.add(it) }
    }

    fun restoreFingerprints(entries: List<Pair<String, Long>>) {
        contentFingerprints.clear()
        entries.takeLast(maxEntries).forEach { (k, v) -> contentFingerprints[k] = v }
    }

    fun snapshotIds(): List<Long> = processedIds.toList()

    fun snapshotFingerprints(): Map<String, Long> = LinkedHashMap(contentFingerprints)
}
