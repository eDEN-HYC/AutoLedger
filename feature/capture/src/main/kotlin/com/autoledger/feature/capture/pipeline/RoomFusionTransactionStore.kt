package com.autoledger.feature.capture.pipeline

import androidx.room.withTransaction
import com.autoledger.core.database.AutoLedgerDatabase
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.database.mapper.toDomain
import com.autoledger.core.database.mapper.toEntity
import com.autoledger.core.model.Account
import com.autoledger.core.model.SkippedEventLog
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.AccountResolver
import com.autoledger.core.rules.fusion.FusionTransactionStore
import com.autoledger.core.rules.fusion.SourceEventRecord
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 基于 Room + SQLCipher 的融合存储实现：
 * 所有写操作（新建交易 / 合并交易 + 写入唯一 sourceHash 证据记录）均在单一数据库事务内原子完成。
 */
@Singleton
class RoomFusionTransactionStore @Inject constructor(
    private val database: AutoLedgerDatabase,
) : FusionTransactionStore, AccountResolver {

    private val txDao get() = database.transactionDao()
    private val sourceEventDao get() = database.transactionSourceEventDao()
    private val accountDao get() = database.accountDao()
    private val skippedEventDao get() = database.skippedEventDao()

    override suspend fun existsBySourceHash(sourceHash: String): Boolean =
        sourceEventDao.existsBySourceHash(sourceHash)

    override suspend fun findDedupCandidates(
        txType: TransactionType,
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = txDao.findDedupCandidates(
        txType = txType,
        originalCurrency = originalCurrency,
        originalAmountMinor = originalAmountMinor,
        windowStartEpochMs = windowStartEpochMs,
        windowEndEpochMs = windowEndEpochMs,
        targetEpochMs = targetEpochMs,
    ).map { it.toDomain() }

    override suspend fun findPendingAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = txDao.findPendingAuthCandidates(
        accountIdentifier = accountIdentifier,
        windowStartEpochMs = windowStartEpochMs,
        windowEndEpochMs = windowEndEpochMs,
    ).map { it.toDomain() }

    override suspend fun findSettledAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = txDao.findSettledAuthCandidates(
        accountIdentifier = accountIdentifier,
        windowStartEpochMs = windowStartEpochMs,
        windowEndEpochMs = windowEndEpochMs,
    ).map { it.toDomain() }

    override suspend fun findRecentExpensesForRefundLink(
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = txDao.findRecentExpensesForRefundLink(
        originalCurrency = originalCurrency,
        originalAmountMinor = originalAmountMinor,
        windowStartEpochMs = windowStartEpochMs,
        windowEndEpochMs = windowEndEpochMs,
    ).map { it.toDomain() }

    override suspend fun findRecentRefundsInWindow(
        originalCurrency: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = txDao.findRecentRefundsInWindow(
        originalCurrency = originalCurrency,
        windowStartEpochMs = windowStartEpochMs,
        windowEndEpochMs = windowEndEpochMs,
        targetEpochMs = targetEpochMs,
    ).map { it.toDomain() }

    override suspend fun saveNewTransaction(
        transaction: Transaction,
        sourceEvent: SourceEventRecord,
    ) {
        database.withTransaction {
            // 先查重再先写父表 transactions，后写子表 transaction_source_events，严格满足外键约束
            if (sourceEventDao.existsBySourceHash(sourceEvent.sourceHash)) return@withTransaction
            txDao.upsert(transaction.toEntity())
            sourceEventDao.insertIfAbsent(sourceEvent.toEntity())
        }
    }

    override suspend fun updateMergedTransaction(
        transaction: Transaction,
        sourceEvent: SourceEventRecord,
    ) {
        database.withTransaction {
            if (sourceEventDao.existsBySourceHash(sourceEvent.sourceHash)) return@withTransaction
            txDao.upsert(transaction.toEntity())
            sourceEventDao.insertIfAbsent(sourceEvent.toEntity())
        }
    }

    override suspend fun recordSkippedEvent(log: SkippedEventLog) {
        database.withTransaction {
            skippedEventDao.insert(log.toEntity())
            skippedEventDao.pruneOldLogs(keepCount = 500)
        }
    }

    override suspend fun markExpenseNoteRefunded(expenseId: String, nowEpochMs: Long) {
        database.withTransaction {
            val entity = txDao.getById(expenseId) ?: return@withTransaction
            val updatedNote = com.autoledger.core.rules.fusion.TransactionFusionEngine.appendRefundedNote(entity.note)
            if (updatedNote != entity.note) {
                txDao.upsert(entity.copy(note = updatedNote, updatedAtEpochMs = nowEpochMs))
            }
        }
    }

    override suspend fun findByCardLast4(last4: String): Account? =
        accountDao.findByCardLast4(last4)?.toDomain()

    private fun SourceEventRecord.toEntity(): TransactionSourceEventEntity =
        TransactionSourceEventEntity(
            transactionId = transactionId,
            sourceChannel = sourceChannel,
            sourceHash = sourceHash,
            sourceOrigin = sourceOrigin,
            capturedAtEpochMs = capturedAtEpochMs,
            desensitizedSnippet = desensitizedSnippet,
            matchedRuleId = matchedRuleId,
        )
}
