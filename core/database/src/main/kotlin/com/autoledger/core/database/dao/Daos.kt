package com.autoledger.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.autoledger.core.database.entity.AccountEntity
import com.autoledger.core.database.entity.CategoryEntity
import com.autoledger.core.database.entity.SkippedEventEntity
import com.autoledger.core.database.entity.TransactionEntity
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import kotlinx.coroutines.flow.Flow

data class CategoryNetExpenseRow(
    @ColumnInfo(name = "category_id") val categoryId: String?,
    @ColumnInfo(name = "billing_currency") val billingCurrency: String,
    @ColumnInfo(name = "net_expense_minor") val netExpenseMinor: Long,
)

@Dao
interface TransactionDao {

    /**
     * 使用 Room @Upsert（先 INSERT 冲突时 UPDATE），避免 SQLite INSERT OR REPLACE 触发
     * ForeignKey(onDelete = CASCADE) 导致手动修改分类/详情时误删 transaction_source_events 证据链。
     */
    @Upsert
    suspend fun upsert(transaction: TransactionEntity)

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransactionEntity?

    @Query(
        """
        SELECT * FROM transactions
        WHERE occurred_at_epoch_ms BETWEEN :startEpochMs AND :endEpochMs
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    fun observeInRange(startEpochMs: Long, endEpochMs: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE needs_review = 1 ORDER BY occurred_at_epoch_ms DESC")
    fun observeNeedsReview(): Flow<List<TransactionEntity>>

    /**
     * 四通道去重候选查询：
     * - 消费类：调用方传入 2–5 分钟时间窗
     * - 退款类：调用方传入 1–5 天时间窗
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE tx_type = :txType
          AND original_currency = :originalCurrency
          AND original_amount_minor = :originalAmountMinor
          AND occurred_at_epoch_ms BETWEEN :windowStartEpochMs AND :windowEndEpochMs
        ORDER BY ABS(occurred_at_epoch_ms - :targetEpochMs) ASC
        LIMIT 10
        """
    )
    suspend fun findDedupCandidates(
        txType: TransactionType,
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<TransactionEntity>

    /**
     * 预授权核销候选查询（万事达境外支付 7–14 天窗口）：
     * 按卡尾号/账户标识过滤所有 PENDING_AUTH 记录，交由领域层做商户名模糊匹配与金额校验。
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE status = :pendingStatus
          AND (:accountIdentifier IS NULL OR account_identifier = :accountIdentifier)
          AND occurred_at_epoch_ms BETWEEN :windowStartEpochMs AND :windowEndEpochMs
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    suspend fun findPendingAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        pendingStatus: TransactionStatus = TransactionStatus.PENDING_AUTH,
    ): List<TransactionEntity>

    /**
     * 已入账支出候选查询（用于「完成扣款」与已核销/已入账预授权记录二次补录去重，避免重复建单）。
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE status = 'SETTLED'
          AND tx_type = 'EXPENSE'
          AND (:accountIdentifier IS NULL OR account_identifier = :accountIdentifier)
          AND occurred_at_epoch_ms BETWEEN :windowStartEpochMs AND :windowEndEpochMs
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    suspend fun findSettledAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<TransactionEntity>

    /**
     * 退款自动关联原支出订单查询（默认回溯 30 天内同原币与同金额的支出记录）。
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE tx_type = 'EXPENSE'
          AND status != 'VOIDED'
          AND original_currency = :originalCurrency
          AND original_amount_minor = :originalAmountMinor
          AND occurred_at_epoch_ms BETWEEN :windowStartEpochMs AND :windowEndEpochMs
        ORDER BY occurred_at_epoch_ms DESC
        LIMIT 10
        """
    )
    suspend fun findRecentExpensesForRefundLink(
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<TransactionEntity>

    /**
     * 查找短时间窗内已有真实金额的退款记录（供无金额「退款到账通知」反向交叉核实归并，避免重复生成 0 元草稿）。
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE tx_type = 'REFUND'
          AND status != 'VOIDED'
          AND original_currency = :originalCurrency
          AND original_amount_minor > 0
          AND occurred_at_epoch_ms BETWEEN :windowStartEpochMs AND :windowEndEpochMs
        ORDER BY ABS(occurred_at_epoch_ms - :targetEpochMs) ASC
        LIMIT 5
        """
    )
    suspend fun findRecentRefundsInWindow(
        originalCurrency: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<TransactionEntity>

    /**
     * 月度分类净支出统计：
     * 1. 仅统计 SETTLED（自动排除 PENDING_AUTH 与 VOIDED）。
     * 2. REFUND 默认冲减原分类支出（而非虚增收入）。
     * 3. 优先使用 billing_amount_minor（若为本币消费则等同 original_amount_minor）并叠加境外手续费。
     */
    @Query(
        """
        SELECT
            category_id,
            billing_currency,
            SUM(
                CASE
                    WHEN tx_type = 'EXPENSE' THEN COALESCE(billing_amount_minor, original_amount_minor) + foreign_fee_minor
                    WHEN tx_type = 'REFUND' THEN -(COALESCE(billing_amount_minor, original_amount_minor))
                    ELSE 0
                END
            ) AS net_expense_minor
        FROM transactions
        WHERE status = 'SETTLED'
          AND tx_type IN ('EXPENSE', 'REFUND')
          AND occurred_at_epoch_ms BETWEEN :startEpochMs AND :endEpochMs
        GROUP BY category_id, billing_currency
        """
    )
    fun observeNetExpenseByCategory(
        startEpochMs: Long,
        endEpochMs: Long,
    ): Flow<List<CategoryNetExpenseRow>>

    @Query("SELECT * FROM transactions WHERE tx_type = 'TRANSFER'")
    suspend fun findAllTransfers(): List<TransactionEntity>

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TransactionSourceEventDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(event: TransactionSourceEventEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM transaction_source_events WHERE source_hash = :sourceHash)")
    suspend fun existsBySourceHash(sourceHash: String): Boolean

    @Query("SELECT * FROM transaction_source_events WHERE transaction_id = :transactionId ORDER BY captured_at_epoch_ms ASC")
    suspend fun getForTransaction(transactionId: String): List<TransactionSourceEventEntity>

    @Query(
        """
        SELECT DISTINCT transaction_id FROM transaction_source_events
        WHERE desensitized_snippet LIKE '%' || :query || '%'
           OR source_origin LIKE '%' || :query || '%'
        """
    )
    fun observeTransactionIdsMatchingSnippet(query: String): Flow<List<String>>
}

@Dao
interface AccountDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE is_archived = 0 ORDER BY display_name ASC")
    fun observeActiveAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE identifier = :identifier LIMIT 1")
    suspend fun findByIdentifier(identifier: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE card_last4 = :last4 AND is_archived = 0 LIMIT 1")
    suspend fun findByCardLast4(last4: String): AccountEntity?
}

@Dao
interface CategoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(categories: List<CategoryEntity>)

    @Query("SELECT * FROM categories WHERE applicable_type = :type ORDER BY sort_order ASC")
    fun observeByType(type: TransactionType): Flow<List<CategoryEntity>>
}

@Dao
interface SkippedEventDao {

    @Insert
    suspend fun insert(log: SkippedEventEntity)

    @Query("SELECT * FROM skipped_events ORDER BY occurred_at_epoch_ms DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<SkippedEventEntity>>

    /** 滚动保留最近 N 条诊断日志，避免占用存储 */
    @Query(
        """
        DELETE FROM skipped_events
        WHERE id NOT IN (
            SELECT id FROM skipped_events ORDER BY occurred_at_epoch_ms DESC LIMIT :keepCount
        )
        """
    )
    suspend fun pruneOldLogs(keepCount: Int = 500)
}
