package com.autoledger.feature.capture.sms

import android.content.Context
import android.provider.Telephony
import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class SmsBackfillSummary(
    val totalScanned: Int,
    val createdCount: Int,
    val mergedCount: Int,
    val settledPreAuthCount: Int,
    val duplicateIgnoredCount: Int,
    val skippedCount: Int,
)

/**
 * 历史银行短信补录器：
 * - 按时间正序（ASC）读取系统收件箱中的银行动账短信，确保「预授权冻结」早于次日「完成扣款」进入状态机，
 *   从而在历史补录时同样能够完美核销 PENDING_AUTH -> SETTLED。
 * - 双重查重机制：先通过 SmsDeduplicationStore（短信 `_id` + 内容指纹时间窗）与数据库 `source_hash` 幂等校验，
 *   避免重复点击补录或实时监听已入账短信被反复导入。
 */
@Singleton
class HistoricalSmsBackfillScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val coordinator: CapturePipelineCoordinator,
    private val smsDedupStore: SmsDeduplicationStore,
    private val sourceEventDao: TransactionSourceEventDao,
) {

    suspend fun backfillRange(
        startEpochMs: Long,
        endEpochMs: Long = System.currentTimeMillis(),
    ): SmsBackfillSummary = withContext(Dispatchers.IO) {
        var scanned = 0
        var created = 0
        var merged = 0
        var settled = 0
        var duplicate = 0
        var skipped = 0

        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val selection = "${Telephony.Sms.DATE} BETWEEN ? AND ?"
        val selectionArgs = arrayOf(startEpochMs.toString(), endEpochMs.toString())
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addressIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)

            while (cursor.moveToNext()) {
                val smsId = cursor.getLong(idIdx)
                val sender = cursor.getString(addressIdx)?.trim().orEmpty()
                val body = cursor.getString(bodyIdx)?.trim().orEmpty()
                val dateMs = cursor.getLong(dateIdx)
                if (body.isBlank() || !FinancialSmsPreFilter.isCandidate(sender, body)) continue

                scanned++
                val sourceHash = SourceHashGenerator.forSms(sender, dateMs, body)
                if (smsDedupStore.isDuplicate(smsId, sender, dateMs, body) ||
                    sourceEventDao.existsBySourceHash(sourceHash)
                ) {
                    smsDedupStore.markProcessed(smsId, sender, dateMs, body)
                    duplicate++
                    continue
                }

                val event = RawTransactionEvent(
                    sourceChannel = CaptureChannel.SMS,
                    sourceHash = sourceHash,
                    sourceOrigin = sender,
                    capturedAtEpochMs = dateMs,
                    rawBody = body,
                )

                val outcome = coordinator.processEvent(event)
                smsDedupStore.markProcessed(smsId, sender, dateMs, body)
                when (outcome) {
                    is FusionOutcome.Created -> created++
                    is FusionOutcome.Merged -> merged++
                    is FusionOutcome.SettledPreAuth -> settled++
                    is FusionOutcome.DuplicateIgnored -> duplicate++
                    is FusionOutcome.Skipped -> skipped++
                }
            }
        }

        SmsBackfillSummary(
            totalScanned = scanned,
            createdCount = created,
            mergedCount = merged,
            settledPreAuthCount = settled,
            duplicateIgnoredCount = duplicate,
            skippedCount = skipped,
        )
    }
}
