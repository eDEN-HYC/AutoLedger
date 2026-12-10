package com.autoledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.FieldProvenance
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import java.math.BigDecimal

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["occurred_at_epoch_ms"]),
        Index(value = ["status", "occurred_at_epoch_ms"]),
        Index(value = ["tx_type", "original_currency", "original_amount_minor", "occurred_at_epoch_ms"]),
        Index(value = ["account_identifier", "status", "occurred_at_epoch_ms"]),
        Index(value = ["linked_transaction_id"]),
        Index(value = ["needs_review"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "tx_type")
    val txType: TransactionType,

    @ColumnInfo(name = "status")
    val status: TransactionStatus,

    @ColumnInfo(name = "occurred_at_epoch_ms")
    val occurredAtEpochMs: Long,

    // --- 双金额与多币种（严禁 Float/Double） ---
    @ColumnInfo(name = "original_amount_minor")
    val originalAmountMinor: Long,

    @ColumnInfo(name = "original_currency")
    val originalCurrency: String,

    @ColumnInfo(name = "billing_amount_minor")
    val billingAmountMinor: Long?,

    @ColumnInfo(name = "billing_currency")
    val billingCurrency: String,

    @ColumnInfo(name = "is_billing_amount_estimated")
    val isBillingAmountEstimated: Boolean,

    @ColumnInfo(name = "exchange_rate")
    val exchangeRate: BigDecimal?,

    @ColumnInfo(name = "foreign_fee_minor")
    val foreignFeeMinor: Long,

    // --- 账户、商户与分类 ---
    @ColumnInfo(name = "account_identifier")
    val accountIdentifier: String?,

    @ColumnInfo(name = "account_id")
    val accountId: String?,

    @ColumnInfo(name = "merchant_name")
    val merchantName: String,

    /** 归一化商户名（去空格/标点、转小写），供预授权核销与退款模糊匹配使用 */
    @ColumnInfo(name = "merchant_normalized")
    val merchantNormalized: String,

    @ColumnInfo(name = "item_description")
    val itemDescription: String,

    @ColumnInfo(name = "category_id")
    val categoryId: String?,

    @ColumnInfo(name = "note")
    val note: String,

    // --- 关联与人工审核 ---
    @ColumnInfo(name = "linked_transaction_id")
    val linkedTransactionId: String?,

    @ColumnInfo(name = "needs_review")
    val needsReview: Boolean,

    // --- 多源追踪 ---
    @ColumnInfo(name = "primary_source_channel")
    val primarySourceChannel: CaptureChannel,

    @ColumnInfo(name = "field_provenance_json")
    val fieldProvenance: FieldProvenance,

    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,

    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

/**
 * 每条交易关联的原始采集证据表（1 对 N）：
 * 1. 通过 source_hash 唯一索引彻底阻止无障碍页面刷新或系统通知重发造成的重复入账。
 * 2. 完整保留同一笔交易被哪些通道捕获与合并的历史轨迹，便于对账审计。
 */
@Entity(
    tableName = "transaction_source_events",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["transaction_id"]),
        Index(value = ["source_hash"], unique = true),
        Index(value = ["captured_at_epoch_ms"]),
    ],
)
data class TransactionSourceEventEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "transaction_id")
    val transactionId: String,

    @ColumnInfo(name = "source_channel")
    val sourceChannel: CaptureChannel,

    @ColumnInfo(name = "source_hash")
    val sourceHash: String,

    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String,

    @ColumnInfo(name = "captured_at_epoch_ms")
    val capturedAtEpochMs: Long,

    @ColumnInfo(name = "desensitized_snippet")
    val desensitizedSnippet: String,

    @ColumnInfo(name = "matched_rule_id")
    val matchedRuleId: String?,
)

@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["identifier"], unique = true),
        Index(value = ["card_last4"]),
    ],
)
data class AccountEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "display_name")
    val displayName: String,

    @ColumnInfo(name = "identifier")
    val identifier: String,

    @ColumnInfo(name = "card_last4")
    val cardLast4: String?,

    @ColumnInfo(name = "default_billing_currency")
    val defaultBillingCurrency: String,

    @ColumnInfo(name = "issuer_country_code")
    val issuerCountryCode: String,

    @ColumnInfo(name = "is_credit_card")
    val isCreditCard: Boolean,

    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean,
)

@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["applicable_type", "sort_order"]),
    ],
)
data class CategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "applicable_type")
    val applicableType: TransactionType,

    @ColumnInfo(name = "parent_id")
    val parentId: String?,

    @ColumnInfo(name = "icon_key")
    val iconKey: String,

    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,

    @ColumnInfo(name = "is_system_default")
    val isSystemDefault: Boolean,
)

/**
 * 跳过/未匹配事件的脱敏诊断日志表，内置滚动清理（如仅保留最近 500 条）。
 */
@Entity(
    tableName = "skipped_events",
    indices = [
        Index(value = ["occurred_at_epoch_ms"]),
        Index(value = ["source_channel"]),
    ],
)
data class SkippedEventEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "source_channel")
    val sourceChannel: CaptureChannel,

    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String,

    @ColumnInfo(name = "skip_reason")
    val skipReason: String,

    @ColumnInfo(name = "desensitized_snippet")
    val desensitizedSnippet: String,

    @ColumnInfo(name = "occurred_at_epoch_ms")
    val occurredAtEpochMs: Long,
)
