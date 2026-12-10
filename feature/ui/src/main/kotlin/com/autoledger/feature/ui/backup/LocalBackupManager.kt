package com.autoledger.feature.ui.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.autoledger.core.database.AutoLedgerDatabase
import com.autoledger.core.database.entity.AccountEntity
import com.autoledger.core.database.entity.CategoryEntity
import com.autoledger.core.database.entity.TransactionEntity
import com.autoledger.core.database.mapper.normalizeMerchantName
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.FieldProvenance
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.RuleEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class PortableBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val rulesJson: String,
    val accounts: List<BackupAccountDto>,
    val categories: List<BackupCategoryDto>,
    val transactions: List<BackupTransactionDto>,
)

@Serializable
data class BackupAccountDto(
    val id: String,
    val displayName: String,
    val identifier: String,
    val cardLast4: String?,
    val defaultBillingCurrency: String,
    val issuerCountryCode: String,
    val isCreditCard: Boolean,
    val isArchived: Boolean,
)

@Serializable
data class BackupCategoryDto(
    val id: String,
    val name: String,
    val applicableType: TransactionType,
    val parentId: String?,
    val iconKey: String,
    val sortOrder: Int,
    val isSystemDefault: Boolean,
)

@Serializable
data class BackupTransactionDto(
    val id: String,
    val txType: TransactionType,
    val status: TransactionStatus,
    val occurredAtEpochMs: Long,
    val originalAmountMinor: Long,
    val originalCurrency: String,
    val billingAmountMinor: Long?,
    val billingCurrency: String,
    val isBillingAmountEstimated: Boolean,
    val exchangeRateDecimal: String?,
    val foreignFeeMinor: Long,
    val accountIdentifier: String?,
    val accountId: String?,
    val merchantName: String,
    val itemDescription: String,
    val categoryId: String?,
    val note: String,
    val linkedTransactionId: String?,
    val needsReview: Boolean,
    val primarySourceChannel: CaptureChannel,
    val fieldProvenance: FieldProvenance,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class RestoreSummary(
    val restoredTransactions: Int,
    val restoredAccounts: Int,
    val restoredCategories: Int,
)

/**
 * 本地 SAF 与 WebDAV 共用的加密快照导出/恢复管理器（全链路整数 minorUnits + 精确十进制汇率字符串）。
 */
@Singleton
class LocalBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AutoLedgerDatabase,
    private val ruleEngine: RuleEngine,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun createEncryptedBackupBytes(passphrase: CharArray): ByteArray = withContext(Dispatchers.IO) {
        val accounts = database.accountDao().observeActiveAccounts().first().map {
            BackupAccountDto(
                id = it.id,
                displayName = it.displayName,
                identifier = it.identifier,
                cardLast4 = it.cardLast4,
                defaultBillingCurrency = it.defaultBillingCurrency,
                issuerCountryCode = it.issuerCountryCode,
                isCreditCard = it.isCreditCard,
                isArchived = it.isArchived,
            )
        }
        val categories = TransactionType.entries.flatMap { type ->
            database.categoryDao().observeByType(type).first()
        }.map {
            BackupCategoryDto(
                id = it.id,
                name = it.name,
                applicableType = it.applicableType,
                parentId = it.parentId,
                iconKey = it.iconKey,
                sortOrder = it.sortOrder,
                isSystemDefault = it.isSystemDefault,
            )
        }
        val transactions = database.transactionDao().observeInRange(0L, Long.MAX_VALUE).first().map {
            BackupTransactionDto(
                id = it.id,
                txType = it.txType,
                status = it.status,
                occurredAtEpochMs = it.occurredAtEpochMs,
                originalAmountMinor = it.originalAmountMinor,
                originalCurrency = it.originalCurrency,
                billingAmountMinor = it.billingAmountMinor,
                billingCurrency = it.billingCurrency,
                isBillingAmountEstimated = it.isBillingAmountEstimated,
                exchangeRateDecimal = it.exchangeRate?.toPlainString(),
                foreignFeeMinor = it.foreignFeeMinor,
                accountIdentifier = it.accountIdentifier,
                accountId = it.accountId,
                merchantName = it.merchantName,
                itemDescription = it.itemDescription,
                categoryId = it.categoryId,
                note = it.note,
                linkedTransactionId = it.linkedTransactionId,
                needsReview = it.needsReview,
                primarySourceChannel = it.primarySourceChannel,
                fieldProvenance = it.fieldProvenance,
                createdAtEpochMs = it.createdAtEpochMs,
                updatedAtEpochMs = it.updatedAtEpochMs,
            )
        }

        val payload = PortableBackupPayload(
            exportedAtEpochMs = System.currentTimeMillis(),
            rulesJson = ruleEngine.exportJson(),
            accounts = accounts,
            categories = categories,
            transactions = transactions,
        )
        BackupCrypto.encrypt(json.encodeToString(payload), passphrase)
    }

    suspend fun exportToSafUri(uri: Uri, passphrase: CharArray): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = createEncryptedBackupBytes(passphrase)
            val out = context.contentResolver.openOutputStream(uri) ?: error("无法写入所选 SAF 目标文件")
            out.use { it.write(bytes) }
            bytes.size
        }
    }

    suspend fun restoreFromEncryptedBytes(encryptedBytes: ByteArray, passphrase: CharArray): Result<RestoreSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val plainJson = BackupCrypto.decrypt(encryptedBytes, passphrase)
                val payload = json.decodeFromString<PortableBackupPayload>(plainJson)

                ruleEngine.reloadFromJson(payload.rulesJson)

                database.withTransaction {
                    payload.accounts.forEach { acc ->
                        database.accountDao().upsert(
                            AccountEntity(
                                id = acc.id,
                                displayName = acc.displayName,
                                identifier = acc.identifier,
                                cardLast4 = acc.cardLast4,
                                defaultBillingCurrency = acc.defaultBillingCurrency,
                                issuerCountryCode = acc.issuerCountryCode,
                                isCreditCard = acc.isCreditCard,
                                isArchived = acc.isArchived,
                            )
                        )
                    }
                    database.categoryDao().upsertAll(
                        payload.categories.map { cat ->
                            CategoryEntity(
                                id = cat.id,
                                name = cat.name,
                                applicableType = cat.applicableType,
                                parentId = cat.parentId,
                                iconKey = cat.iconKey,
                                sortOrder = cat.sortOrder,
                                isSystemDefault = cat.isSystemDefault,
                            )
                        }
                    )
                    payload.transactions.forEach { tx ->
                        database.transactionDao().upsert(
                            TransactionEntity(
                                id = tx.id,
                                txType = tx.txType,
                                status = tx.status,
                                occurredAtEpochMs = tx.occurredAtEpochMs,
                                originalAmountMinor = tx.originalAmountMinor,
                                originalCurrency = tx.originalCurrency,
                                billingAmountMinor = tx.billingAmountMinor,
                                billingCurrency = tx.billingCurrency,
                                isBillingAmountEstimated = tx.isBillingAmountEstimated,
                                exchangeRate = tx.exchangeRateDecimal?.let(::BigDecimal),
                                foreignFeeMinor = tx.foreignFeeMinor,
                                accountIdentifier = tx.accountIdentifier,
                                accountId = tx.accountId,
                                merchantName = tx.merchantName,
                                merchantNormalized = normalizeMerchantName(tx.merchantName),
                                itemDescription = tx.itemDescription,
                                categoryId = tx.categoryId,
                                note = tx.note,
                                linkedTransactionId = tx.linkedTransactionId,
                                needsReview = tx.needsReview,
                                primarySourceChannel = tx.primarySourceChannel,
                                fieldProvenance = tx.fieldProvenance,
                                createdAtEpochMs = tx.createdAtEpochMs,
                                updatedAtEpochMs = tx.updatedAtEpochMs,
                            )
                        )
                    }
                }

                RestoreSummary(
                    restoredTransactions = payload.transactions.size,
                    restoredAccounts = payload.accounts.size,
                    restoredCategories = payload.categories.size,
                )
            }
        }

    suspend fun restoreFromSafUri(uri: Uri, passphrase: CharArray): Result<RestoreSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选备份文件")
                val bytes = input.use { it.readBytes() }
                restoreFromEncryptedBytes(bytes, passphrase).getOrThrow()
            }
        }
}
