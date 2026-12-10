package com.autoledger.core.database.mapper

import com.autoledger.core.database.entity.AccountEntity
import com.autoledger.core.database.entity.CategoryEntity
import com.autoledger.core.database.entity.SkippedEventEntity
import com.autoledger.core.database.entity.TransactionEntity
import com.autoledger.core.model.Account
import com.autoledger.core.model.Category
import com.autoledger.core.model.Money
import com.autoledger.core.model.SkippedEventLog
import com.autoledger.core.model.Transaction

/**
 * 商户名归一化：去除空白与标点并转为小写，用于预授权核销与退款模糊匹配。
 */
fun normalizeMerchantName(raw: String): String =
    raw.trim()
        .lowercase()
        .replace(Regex("[\\s\\p{Punct}·—–（）()【】\\[\\]]+"), "")

fun TransactionEntity.toDomain(): Transaction = Transaction(
    id = id,
    txType = txType,
    status = status,
    occurredAtEpochMs = occurredAtEpochMs,
    originalAmount = Money(minorUnits = originalAmountMinor, currencyCode = originalCurrency),
    billingAmount = billingAmountMinor?.let { Money(minorUnits = it, currencyCode = billingCurrency) },
    isBillingAmountEstimated = isBillingAmountEstimated,
    exchangeRate = exchangeRate,
    foreignFeeMinor = foreignFeeMinor,
    accountIdentifier = accountIdentifier,
    accountId = accountId,
    merchantName = merchantName,
    itemDescription = itemDescription,
    categoryId = categoryId,
    note = note,
    linkedTransactionId = linkedTransactionId,
    needsReview = needsReview,
    primarySourceChannel = primarySourceChannel,
    fieldProvenance = fieldProvenance,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    txType = txType,
    status = status,
    occurredAtEpochMs = occurredAtEpochMs,
    originalAmountMinor = originalAmount.minorUnits,
    originalCurrency = originalAmount.currencyCode,
    billingAmountMinor = billingAmount?.minorUnits,
    billingCurrency = billingAmount?.currencyCode ?: originalAmount.currencyCode,
    isBillingAmountEstimated = isBillingAmountEstimated,
    exchangeRate = exchangeRate,
    foreignFeeMinor = foreignFeeMinor,
    accountIdentifier = accountIdentifier,
    accountId = accountId,
    merchantName = merchantName,
    merchantNormalized = normalizeMerchantName(merchantName),
    itemDescription = itemDescription,
    categoryId = categoryId,
    note = note,
    linkedTransactionId = linkedTransactionId,
    needsReview = needsReview,
    primarySourceChannel = primarySourceChannel,
    fieldProvenance = fieldProvenance,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    displayName = displayName,
    identifier = identifier,
    cardLast4 = cardLast4,
    defaultBillingCurrency = defaultBillingCurrency,
    issuerCountryCode = issuerCountryCode,
    isCreditCard = isCreditCard,
    isArchived = isArchived,
)

fun Account.toEntity(): AccountEntity = AccountEntity(
    id = id,
    displayName = displayName,
    identifier = identifier,
    cardLast4 = cardLast4,
    defaultBillingCurrency = defaultBillingCurrency,
    issuerCountryCode = issuerCountryCode,
    isCreditCard = isCreditCard,
    isArchived = isArchived,
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    applicableType = applicableType,
    parentId = parentId,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isSystemDefault = isSystemDefault,
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    applicableType = applicableType,
    parentId = parentId,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isSystemDefault = isSystemDefault,
)

fun SkippedEventEntity.toDomain(): SkippedEventLog = SkippedEventLog(
    id = id,
    sourceChannel = sourceChannel,
    sourceOrigin = sourceOrigin,
    skipReason = skipReason,
    desensitizedSnippet = desensitizedSnippet,
    occurredAtEpochMs = occurredAtEpochMs,
)

fun SkippedEventLog.toEntity(): SkippedEventEntity = SkippedEventEntity(
    id = id,
    sourceChannel = sourceChannel,
    sourceOrigin = sourceOrigin,
    skipReason = skipReason,
    desensitizedSnippet = desensitizedSnippet,
    occurredAtEpochMs = occurredAtEpochMs,
)
