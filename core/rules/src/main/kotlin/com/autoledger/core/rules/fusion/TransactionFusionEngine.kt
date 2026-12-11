package com.autoledger.core.rules.fusion

import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.FieldProvenance
import com.autoledger.core.model.Money
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.SkippedEventLog
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.AccountResolver
import com.autoledger.core.rules.engine.MerchantCategoryClassifier
import com.autoledger.core.rules.engine.RuleEngine
import com.autoledger.core.rules.model.ParseResult
import com.autoledger.core.rules.model.ParsedTransaction
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * 融合引擎所需的持久化存储抽象（纯领域接口，由 :core:database Room 仓库实现，单测中用内存 Fake 实现）。
 */
interface FusionTransactionStore {
    suspend fun existsBySourceHash(sourceHash: String): Boolean

    suspend fun findDedupCandidates(
        txType: TransactionType,
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction>

    suspend fun findPendingAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction>

    suspend fun findSettledAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = emptyList()

    suspend fun findRecentExpensesForRefundLink(
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction>

    suspend fun findRecentRefundsInWindow(
        originalCurrency: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = emptyList()

    suspend fun saveNewTransaction(
        transaction: Transaction,
        sourceEvent: SourceEventRecord,
    )

    suspend fun updateMergedTransaction(
        transaction: Transaction,
        sourceEvent: SourceEventRecord,
    )

    suspend fun recordSkippedEvent(log: SkippedEventLog)

    /** 仅在原支出账单备注上追加「已退款」（不撤销/不删除原扣款） */
    suspend fun markExpenseNoteRefunded(expenseId: String, nowEpochMs: Long) {}
}

data class SourceEventRecord(
    val transactionId: String,
    val sourceChannel: CaptureChannel,
    val sourceHash: String,
    val sourceOrigin: String,
    val capturedAtEpochMs: Long,
    val desensitizedSnippet: String,
    val matchedRuleId: String?,
)

data class FusionPolicy(
    /** 消费/收入/转账跨通道去重时间窗（默认 5 分钟，2–5 分钟可配） */
    val expenseDedupWindowMs: Long = 5L * 60L * 1000L,
    /** 跨账户内部转账自动配对时间窗（默认 10 分钟：如 A 卡支出 + B 卡同额入账，或银行扣款短信 + 微信零钱充值/提现） */
    val transferPairWindowMs: Long = 10L * 60L * 1000L,
    /** 退款跨通道去重时间窗（默认 5 天，1–5 天可配） */
    val refundDedupWindowMs: Long = 5L * 24L * 60L * 60L * 1000L,
    /** 万事达境外预授权核销窗口（默认 14 天，7–14 天可配） */
    val preAuthSettlementWindowMs: Long = 14L * 24L * 60L * 60L * 1000L,
    /** 退款自动关联原支出订单回溯窗口（默认 30 天） */
    val refundLinkLookbackMs: Long = 30L * 24L * 60L * 60L * 1000L,
    /** 预授权核销允许的商户名最低相似度 */
    val preAuthMerchantMinSimilarity: Double = 0.45,
)

sealed interface FusionOutcome {
    data class Created(val transaction: Transaction) : FusionOutcome
    data class Merged(val transaction: Transaction) : FusionOutcome
    data class SettledPreAuth(val transaction: Transaction) : FusionOutcome
    data class DuplicateIgnored(val sourceHash: String) : FusionOutcome
    data class Skipped(val reason: String) : FusionOutcome
}

/**
 * 四通道去重与字段融合引擎：
 * 1. 基于 sourceHash 严格幂等（杜绝无障碍刷新与安卓通知重发导致的重复记账）。
 * 2. 预授权状态机核销（7–14 天窗）：按「同卡尾号 + 商户模糊匹配 + 金额/本币金额校验」将 PENDING_AUTH 转为 SETTLED，
 *    同时保留原币金额并更新最终本币金额与精确汇率。
 * 3. 跨通道去重与字段优先级合并：
 *    - 消费类 2–5 分钟时间窗；退款类 1–5 天时间窗（信息不足时标 needsReview=true 提示用户确认）。
 *    - 商户名与商品明细以「无障碍 / 支付 App 通知」为准；
 *    - 卡尾号、本币折算额、清算汇率与境外手续费以「邮件 / 账单导入 / 银行短信 / 银行通知」为准。
 */
class TransactionFusionEngine(
    private val ruleEngine: RuleEngine,
    private val store: FusionTransactionStore,
    private val accountResolver: AccountResolver? = null,
    private val policy: FusionPolicy = FusionPolicy(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun ingest(event: RawTransactionEvent): FusionOutcome {
        // Step 1: sourceHash 幂等检查
        if (store.existsBySourceHash(event.sourceHash)) {
            return FusionOutcome.DuplicateIgnored(event.sourceHash)
        }

        // Step 2: 规则引擎解析
        val parseResult = ruleEngine.evaluate(event, accountResolver)
        val matched = when (parseResult) {
            is ParseResult.Skipped -> {
                store.recordSkippedEvent(
                    SkippedEventLog(
                        sourceChannel = event.sourceChannel,
                        sourceOrigin = event.sourceOrigin,
                        skipReason = parseResult.reason,
                        desensitizedSnippet = parseResult.desensitizedSnippet,
                        occurredAtEpochMs = event.capturedAtEpochMs,
                    )
                )
                return FusionOutcome.Skipped(parseResult.reason)
            }
            is ParseResult.Matched -> parseResult
        }

        val parsed = matched.parsed
        val now = clockEpochMs()

        // Step 3: 优先检查是否命中 7–14 天内的 PENDING_AUTH 预授权核销；
        // 若该笔预授权此前已核销为 SETTLED（例如二次补录或历史迁移），同样归并而非重复新建。
        if (parsed.txType == TransactionType.EXPENSE && parsed.status == TransactionStatus.SETTLED) {
            val pendingMatch = findBestPendingAuthMatch(parsed)
            if (pendingMatch != null) {
                val settled = settlePreAuthTransaction(
                    existing = pendingMatch,
                    incoming = parsed,
                    incomingChannel = event.sourceChannel,
                    nowEpochMs = now,
                )
                store.updateMergedTransaction(
                    transaction = settled,
                    sourceEvent = SourceEventRecord(
                        transactionId = settled.id,
                        sourceChannel = event.sourceChannel,
                        sourceHash = event.sourceHash,
                        sourceOrigin = event.sourceOrigin,
                        capturedAtEpochMs = event.capturedAtEpochMs,
                        desensitizedSnippet = matched.desensitizedSnippet,
                        matchedRuleId = parsed.ruleId,
                    ),
                )
                return FusionOutcome.SettledPreAuth(settled)
            }

            if (parsed.isSettlementConfirmation) {
                val settledMatch = findBestSettledAuthMatch(
                    incoming = parsed,
                    windowStart = parsed.occurredAtEpochMs - policy.preAuthSettlementWindowMs,
                    windowEnd = parsed.occurredAtEpochMs + policy.expenseDedupWindowMs,
                )
                if (settledMatch != null) {
                    val settled = settlePreAuthTransaction(
                        existing = settledMatch,
                        incoming = parsed,
                        incomingChannel = event.sourceChannel,
                        nowEpochMs = now,
                    )
                    store.updateMergedTransaction(
                        transaction = settled,
                        sourceEvent = SourceEventRecord(
                            transactionId = settled.id,
                            sourceChannel = event.sourceChannel,
                            sourceHash = event.sourceHash,
                            sourceOrigin = event.sourceOrigin,
                            capturedAtEpochMs = event.capturedAtEpochMs,
                            desensitizedSnippet = matched.desensitizedSnippet,
                            matchedRuleId = parsed.ruleId,
                        ),
                    )
                    return FusionOutcome.Merged(settled)
                }
            }
        } else if (parsed.txType == TransactionType.EXPENSE && parsed.status == TransactionStatus.PENDING_AUTH) {
            // 若结算扣款短信先于预授权冻结短信到达/补录，直接归并进已入账记录（保留原币外币金额与 SETTLED 状态）
            val settledMatch = findBestSettledAuthMatch(
                incoming = parsed,
                windowStart = parsed.occurredAtEpochMs - policy.expenseDedupWindowMs,
                windowEnd = parsed.occurredAtEpochMs + policy.preAuthSettlementWindowMs,
            )
            if (settledMatch != null) {
                val merged = mergeTransactions(
                    existing = settledMatch,
                    incoming = parsed,
                    incomingChannel = event.sourceChannel,
                    nowEpochMs = now,
                )
                store.updateMergedTransaction(
                    transaction = merged,
                    sourceEvent = SourceEventRecord(
                        transactionId = merged.id,
                        sourceChannel = event.sourceChannel,
                        sourceHash = event.sourceHash,
                        sourceOrigin = event.sourceOrigin,
                        capturedAtEpochMs = event.capturedAtEpochMs,
                        desensitizedSnippet = matched.desensitizedSnippet,
                        matchedRuleId = parsed.ruleId,
                    ),
                )
                return FusionOutcome.Merged(merged)
            }
        }

        // Step 3.5: 跨账户内部转账智能配对与升级（如招行卡转出 + 工行卡同额入账，或银行扣款短信 + 微信零钱充值/提现）
        val transferPairTarget = findCrossAccountTransferCandidate(parsed)
        if (transferPairTarget != null) {
            val upgraded = mergeAsInternalTransfer(
                existing = transferPairTarget,
                incoming = parsed,
                incomingChannel = event.sourceChannel,
                nowEpochMs = now,
            )
            store.updateMergedTransaction(
                transaction = upgraded,
                sourceEvent = SourceEventRecord(
                    transactionId = upgraded.id,
                    sourceChannel = event.sourceChannel,
                    sourceHash = event.sourceHash,
                    sourceOrigin = event.sourceOrigin,
                    capturedAtEpochMs = event.capturedAtEpochMs,
                    desensitizedSnippet = matched.desensitizedSnippet,
                    matchedRuleId = parsed.ruleId,
                ),
            )
            return FusionOutcome.Merged(upgraded)
        }

        // Step 4: 跨通道时间窗去重与字段融合
        val isZeroAmountRefundDraft = parsed.txType == TransactionType.REFUND && parsed.originalAmount.minorUnits == 0L
        val dedupWindow = when {
            isZeroAmountRefundDraft -> policy.transferPairWindowMs
            parsed.txType == TransactionType.REFUND -> policy.refundDedupWindowMs
            else -> policy.expenseDedupWindowMs
        }
        val candidates = store.findDedupCandidates(
            txType = parsed.txType,
            originalCurrency = parsed.originalAmount.currencyCode,
            originalAmountMinor = parsed.originalAmount.minorUnits,
            windowStartEpochMs = parsed.occurredAtEpochMs - dedupWindow,
            windowEndEpochMs = parsed.occurredAtEpochMs + dedupWindow,
            targetEpochMs = parsed.occurredAtEpochMs,
        )

        var dedupTarget = selectDedupCandidate(candidates, parsed)

        // 若无金额退款通知到达（如微信「退款到账通知」），且 ±10 分钟内已有带金额的真实退款（如拼多多/淘宝退款 397.00 元），
        // 直接反向交叉核实归并，挂载微信到账证据链而不另建 0 元草稿。
        if (dedupTarget == null && isZeroAmountRefundDraft) {
            dedupTarget = store.findRecentRefundsInWindow(
                originalCurrency = parsed.originalAmount.currencyCode,
                windowStartEpochMs = parsed.occurredAtEpochMs - policy.transferPairWindowMs,
                windowEndEpochMs = parsed.occurredAtEpochMs + policy.transferPairWindowMs,
                targetEpochMs = parsed.occurredAtEpochMs,
            ).firstOrNull()
        }

        // 若有金额的真实退款到达（短信/账单/带金额通知），优先补全 5 天内尚未填金额的 0 元退款草稿
        if (dedupTarget == null && parsed.txType == TransactionType.REFUND && parsed.originalAmount.minorUnits > 0L) {
            val zeroDrafts = store.findDedupCandidates(
                txType = TransactionType.REFUND,
                originalCurrency = parsed.originalAmount.currencyCode,
                originalAmountMinor = 0L,
                windowStartEpochMs = parsed.occurredAtEpochMs - policy.refundDedupWindowMs,
                windowEndEpochMs = parsed.occurredAtEpochMs + policy.expenseDedupWindowMs,
                targetEpochMs = parsed.occurredAtEpochMs,
            )
            dedupTarget = zeroDrafts.firstOrNull { it.needsReview }
        }

        if (dedupTarget != null) {
            val upgradingZeroRefundDraft = dedupTarget.txType == TransactionType.REFUND &&
                dedupTarget.originalAmount.minorUnits == 0L &&
                parsed.originalAmount.minorUnits > 0L

            var merged = mergeTransactions(
                existing = dedupTarget,
                incoming = parsed,
                incomingChannel = event.sourceChannel,
                nowEpochMs = now,
            )

            var autoMarkExpenseId: String? = null
            if (upgradingZeroRefundDraft && merged.linkedTransactionId == null) {
                val refundCandidates = store.findRecentExpensesForRefundLink(
                    originalCurrency = merged.originalAmount.currencyCode,
                    originalAmountMinor = merged.originalAmount.minorUnits,
                    windowStartEpochMs = merged.occurredAtEpochMs - policy.refundLinkLookbackMs,
                    windowEndEpochMs = merged.occurredAtEpochMs,
                )
                val unmarked = refundCandidates.filter { !it.note.contains("已退款") }
                when {
                    unmarked.size == 1 -> {
                        val target = unmarked.single()
                        autoMarkExpenseId = target.id
                        merged = merged.copy(linkedTransactionId = target.id, needsReview = false)
                    }
                    unmarked.size > 1 -> {
                        // 存在多笔同金额未标记支出，保持 needsReview = true 交由前端弹窗提示用户手动选择
                        merged = merged.copy(linkedTransactionId = null, needsReview = true)
                    }
                }
            }

            store.updateMergedTransaction(
                transaction = merged,
                sourceEvent = SourceEventRecord(
                    transactionId = merged.id,
                    sourceChannel = event.sourceChannel,
                    sourceHash = event.sourceHash,
                    sourceOrigin = event.sourceOrigin,
                    capturedAtEpochMs = event.capturedAtEpochMs,
                    desensitizedSnippet = matched.desensitizedSnippet,
                    matchedRuleId = parsed.ruleId,
                ),
            )
            if (autoMarkExpenseId != null) {
                store.markExpenseNoteRefunded(autoMarkExpenseId, now)
            }
            return FusionOutcome.Merged(merged)
        }

        // Step 5: 新建交易记录（若是带金额 REFUND，则对比 30 天内同金额原支出：
        // - 唯一匹配：自动将原支出备注追加「已退款」（不撤销原扣款）并建立关联；
        // - 多笔匹配：不自动修改，置 needsReview=true 由 UI 弹窗提示用户手动选择。）
        val refundCandidates = if (parsed.txType == TransactionType.REFUND && parsed.originalAmount.minorUnits > 0L) {
            store.findRecentExpensesForRefundLink(
                originalCurrency = parsed.originalAmount.currencyCode,
                originalAmountMinor = parsed.originalAmount.minorUnits,
                windowStartEpochMs = parsed.occurredAtEpochMs - policy.refundLinkLookbackMs,
                windowEndEpochMs = parsed.occurredAtEpochMs,
            )
        } else {
            emptyList()
        }
        val unmarkedRefundCandidates = refundCandidates.filter { !it.note.contains("已退款") }
        val hasMultipleRefundMatches = unmarkedRefundCandidates.size > 1
        val autoMarkExpense = if (unmarkedRefundCandidates.size == 1) unmarkedRefundCandidates.single() else null
        val linkedExpense = when {
            autoMarkExpense != null -> autoMarkExpense
            hasMultipleRefundMatches -> null
            else -> refundCandidates.firstOrNull()
        }
        val linkedExpenseId = linkedExpense?.id

        val effectiveBilling = parsed.billingAmount ?: linkedExpense?.billingAmount
        val effectiveBillingEstimated = if (parsed.billingAmount == null && linkedExpense?.billingAmount != null) {
            true
        } else {
            parsed.isBillingAmountEstimated
        }
        val effectiveRate = parsed.exchangeRate ?: linkedExpense?.exchangeRate
        val effectiveAccount = parsed.accountIdentifier ?: linkedExpense?.accountIdentifier
        val effectiveMerchant = when {
            parsed.merchantName.isBlank() && linkedExpense != null -> linkedExpense.merchantName
            parsed.merchantName.equals("Google Play", ignoreCase = true) && linkedExpense != null && linkedExpense.merchantName.isNotBlank() ->
                linkedExpense.merchantName
            else -> parsed.merchantName
        }

        val autoClass = MerchantCategoryClassifier.classify(
            txType = parsed.txType,
            merchantName = effectiveMerchant,
            itemDescription = parsed.itemDescription,
            rawText = event.rawBody,
        )

        val newId = idGenerator()
        val newTx = Transaction(
            id = newId,
            txType = parsed.txType,
            status = parsed.status,
            occurredAtEpochMs = parsed.occurredAtEpochMs,
            originalAmount = parsed.originalAmount,
            billingAmount = effectiveBilling,
            isBillingAmountEstimated = effectiveBillingEstimated,
            exchangeRate = effectiveRate,
            foreignFeeMinor = parsed.foreignFeeMinor,
            accountIdentifier = effectiveAccount,
            merchantName = effectiveMerchant,
            itemDescription = parsed.itemDescription,
            categoryId = autoClass.categoryId,
            note = if (isZeroAmountRefundDraft) {
                "通知未含金额，请点击补充退款金额（或等待账单/短信自动核销）"
            } else {
                autoClass.suggestedNote.orEmpty()
            },
            linkedTransactionId = linkedExpenseId,
            needsReview = isZeroAmountRefundDraft || hasMultipleRefundMatches || (parsed.txType == TransactionType.REFUND && linkedExpenseId == null),
            primarySourceChannel = event.sourceChannel,
            fieldProvenance = FieldProvenance(
                merchantSource = event.sourceChannel.takeIf { effectiveMerchant.isNotBlank() },
                accountSource = event.sourceChannel.takeIf { !effectiveAccount.isNullOrBlank() },
                originalAmountSource = event.sourceChannel,
                billingAmountSource = event.sourceChannel.takeIf { effectiveBilling != null },
                exchangeRateSource = event.sourceChannel.takeIf { effectiveRate != null },
                statusSource = event.sourceChannel,
            ),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        store.saveNewTransaction(
            transaction = newTx,
            sourceEvent = SourceEventRecord(
                transactionId = newId,
                sourceChannel = event.sourceChannel,
                sourceHash = event.sourceHash,
                sourceOrigin = event.sourceOrigin,
                capturedAtEpochMs = event.capturedAtEpochMs,
                desensitizedSnippet = matched.desensitizedSnippet,
                matchedRuleId = parsed.ruleId,
            ),
        )
        if (autoMarkExpense != null) {
            store.markExpenseNoteRefunded(autoMarkExpense.id, now)
        }
        return FusionOutcome.Created(newTx)
    }

    private suspend fun findBestPendingAuthMatch(incoming: ParsedTransaction): Transaction? {
        val windowStart = incoming.occurredAtEpochMs - policy.preAuthSettlementWindowMs
        val candidates = store.findPendingAuthCandidates(
            accountIdentifier = incoming.accountIdentifier,
            windowStartEpochMs = windowStart,
            windowEndEpochMs = incoming.occurredAtEpochMs,
        )
        return selectBestAuthMatch(candidates, incoming)
    }

    private suspend fun findBestSettledAuthMatch(
        incoming: ParsedTransaction,
        windowStart: Long,
        windowEnd: Long,
    ): Transaction? {
        val candidates = store.findSettledAuthCandidates(
            accountIdentifier = incoming.accountIdentifier,
            windowStartEpochMs = windowStart,
            windowEndEpochMs = windowEnd,
        )
        return selectBestAuthMatch(candidates, incoming)
    }

    private fun selectBestAuthMatch(
        candidates: List<Transaction>,
        incoming: ParsedTransaction,
    ): Transaction? {
        if (candidates.isEmpty()) return null

        return candidates
            .mapNotNull { candidate ->
                val merchantSim = MerchantFuzzyMatcher.similarity(candidate.merchantName, incoming.merchantName)
                val sameOriginal = candidate.originalAmount == incoming.originalAmount
                val sameBilling = candidate.billingAmount != null &&
                    incoming.billingAmount != null &&
                    candidate.billingAmount == incoming.billingAmount
                val crossOriginalToBilling = candidate.billingAmount != null &&
                    candidate.billingAmount == incoming.originalAmount
                val crossBillingToOriginal = incoming.billingAmount != null &&
                    incoming.billingAmount == candidate.originalAmount
                // 允许境外汇率小幅波动（例如 5% 内）时的本币结算匹配
                val closeBilling = candidate.billingAmount != null &&
                    incoming.billingAmount != null &&
                    candidate.billingAmount!!.currencyCode == incoming.billingAmount.currencyCode &&
                    isWithinPercent(candidate.billingAmount!!.minorUnits, incoming.billingAmount.minorUnits, 5)

                val amountMatched = sameOriginal || sameBilling || crossOriginalToBilling || crossBillingToOriginal || closeBilling
                val merchantMatched = merchantSim >= policy.preAuthMerchantMinSimilarity ||
                    (incoming.isSettlementConfirmation && incoming.preAuthTimeHint != null && (sameBilling || crossOriginalToBilling))

                if (amountMatched && merchantMatched) {
                    val score = merchantSim + (if (sameBilling || sameOriginal || crossOriginalToBilling) 1.0 else 0.5)
                    candidate to score
                } else {
                    null
                }
            }
            .maxByOrNull { it.second }
            ?.first
    }

    /**
     * 将 PENDING_AUTH 核销更新为 SETTLED：
     * - 保留预授权阶段记录的原币金额（例如 SGD 28.99），即使银行结算短信只给了本币（人民币 149.59）。
     * - 更新最终入账本币金额（isBillingAmountEstimated = false）并重新精确计算 BigDecimal 汇率。
     */
    private fun settlePreAuthTransaction(
        existing: Transaction,
        incoming: ParsedTransaction,
        incomingChannel: CaptureChannel,
        nowEpochMs: Long,
    ): Transaction {
        val finalBilling = incoming.billingAmount ?: incoming.originalAmount
        val preservedOriginal = if (
            existing.originalAmount.currencyCode != finalBilling.currencyCode &&
            incoming.originalAmount.currencyCode == finalBilling.currencyCode
        ) {
            existing.originalAmount
        } else {
            incoming.originalAmount
        }

        val finalRate = if (preservedOriginal.currencyCode != finalBilling.currencyCode && preservedOriginal.minorUnits > 0L) {
            val origMajor = CurrencyMinorUnit.toBigDecimal(preservedOriginal.minorUnits, preservedOriginal.currencyCode)
            val billMajor = CurrencyMinorUnit.toBigDecimal(finalBilling.minorUnits, finalBilling.currencyCode)
            billMajor.divide(origMajor, 6, RoundingMode.HALF_UP)
        } else {
            incoming.exchangeRate ?: existing.exchangeRate ?: BigDecimal.ONE
        }

        return existing.copy(
            status = TransactionStatus.SETTLED,
            originalAmount = preservedOriginal,
            billingAmount = finalBilling,
            isBillingAmountEstimated = false,
            exchangeRate = finalRate,
            foreignFeeMinor = if (incoming.foreignFeeMinor > 0L) incoming.foreignFeeMinor else existing.foreignFeeMinor,
            accountIdentifier = incoming.accountIdentifier ?: existing.accountIdentifier,
            fieldProvenance = existing.fieldProvenance.copy(
                billingAmountSource = incomingChannel,
                exchangeRateSource = incomingChannel,
                statusSource = incomingChannel,
            ),
            updatedAtEpochMs = nowEpochMs,
        )
    }

    private fun selectDedupCandidate(
        candidates: List<Transaction>,
        incoming: ParsedTransaction,
    ): Transaction? {
        if (candidates.isEmpty()) return null
        if (incoming.txType != TransactionType.REFUND) {
            return candidates.first()
        }
        // 退款跨天合并：优先同卡尾号/同账户，否则回退最近一条并交由 mergeTransactions 标记 needsReview
        return candidates.firstOrNull { candidate ->
            !incoming.accountIdentifier.isNullOrBlank() &&
                candidate.accountIdentifier == incoming.accountIdentifier
        } ?: candidates.first()
    }

    private fun mergeTransactions(
        existing: Transaction,
        incoming: ParsedTransaction,
        incomingChannel: CaptureChannel,
        nowEpochMs: Long,
    ): Transaction {
        val prevProv = existing.fieldProvenance

        val upgradingZeroRefundDraft = existing.txType == TransactionType.REFUND &&
            existing.originalAmount.minorUnits == 0L &&
            incoming.originalAmount.minorUnits > 0L

        val existingGenericRefundMerchant = existing.merchantName.contains("待补金额") ||
            existing.merchantName == "微信退款" || existing.merchantName == "支付宝退款"
        val incomingSpecificRefundMerchant = incoming.merchantName.isNotBlank() &&
            !incoming.merchantName.contains("待补金额") &&
            incoming.merchantName != "微信退款" && incoming.merchantName != "支付宝退款"

        val takeIncomingMerchant = incoming.merchantName.isNotBlank() && (
            existing.merchantName.isBlank() ||
                (existingGenericRefundMerchant && incomingSpecificRefundMerchant) ||
                merchantPriority(incomingChannel, incoming.isBankSideSource) >
                merchantPriority(prevProv.merchantSource, isBankFallback = false)
            )

        val takeIncomingAccount = !incoming.accountIdentifier.isNullOrBlank() && (
            existing.accountIdentifier.isNullOrBlank() ||
                financialPriority(incomingChannel, incoming.isBankSideSource) >
                financialPriority(prevProv.accountSource, isBankFallback = false)
            )

        val takeIncomingBilling = incoming.billingAmount != null && (
            upgradingZeroRefundDraft ||
                existing.billingAmount == null ||
                (existing.isBillingAmountEstimated && !incoming.isBillingAmountEstimated) ||
                financialPriority(incomingChannel, incoming.isBankSideSource) >
                financialPriority(prevProv.billingAmountSource, isBankFallback = false)
            )

        val mergedOriginal = if (upgradingZeroRefundDraft) incoming.originalAmount else existing.originalAmount
        val mergedBilling = if (takeIncomingBilling) incoming.billingAmount else existing.billingAmount
        val mergedEstimated = if (takeIncomingBilling) incoming.isBillingAmountEstimated else existing.isBillingAmountEstimated
        val mergedRate = if (takeIncomingBilling && incoming.exchangeRate != null) {
            incoming.exchangeRate
        } else {
            existing.exchangeRate ?: incoming.exchangeRate
        }

        // 状态只能正向跃迁：永不把已 SETTLED 的记录降级回 PENDING_AUTH
        val mergedStatus = when {
            existing.status == TransactionStatus.SETTLED || incoming.status == TransactionStatus.SETTLED -> TransactionStatus.SETTLED
            existing.status == TransactionStatus.VOIDED || incoming.status == TransactionStatus.VOIDED -> TransactionStatus.VOIDED
            else -> TransactionStatus.PENDING_AUTH
        }

        // 退款跨天合并且双方账户未完全确认一致时，标记 needsReview 提示用户复核
        val refundNeedsReview = incoming.txType == TransactionType.REFUND &&
            existing.accountIdentifier != null &&
            incoming.accountIdentifier != null &&
            existing.accountIdentifier != incoming.accountIdentifier

        val mergedMerchant = if (takeIncomingMerchant) incoming.merchantName else existing.merchantName
        val mergedItem = if (incoming.itemDescription.isNotBlank() && existing.itemDescription.isBlank()) {
            incoming.itemDescription
        } else {
            existing.itemDescription
        }
        val mergedAutoClass = if (existing.categoryId == null) {
            MerchantCategoryClassifier.classify(
                txType = existing.txType,
                merchantName = mergedMerchant,
                itemDescription = mergedItem,
                note = existing.note,
            )
        } else {
            null
        }

        val mergedNote = when {
            upgradingZeroRefundDraft && existing.note.contains("通知未含金额") -> ""
            existing.note.isBlank() && !mergedAutoClass?.suggestedNote.isNullOrBlank() -> mergedAutoClass!!.suggestedNote!!
            else -> existing.note
        }

        return existing.copy(
            status = mergedStatus,
            originalAmount = mergedOriginal,
            merchantName = mergedMerchant,
            itemDescription = mergedItem,
            categoryId = existing.categoryId ?: mergedAutoClass?.categoryId,
            note = mergedNote,
            accountIdentifier = if (takeIncomingAccount) incoming.accountIdentifier else existing.accountIdentifier,
            billingAmount = mergedBilling,
            isBillingAmountEstimated = mergedEstimated,
            exchangeRate = mergedRate,
            foreignFeeMinor = if (incoming.foreignFeeMinor > 0L) incoming.foreignFeeMinor else existing.foreignFeeMinor,
            needsReview = if (upgradingZeroRefundDraft) false else (existing.needsReview || refundNeedsReview),
            fieldProvenance = prevProv.copy(
                merchantSource = if (takeIncomingMerchant) incomingChannel else prevProv.merchantSource,
                accountSource = if (takeIncomingAccount) incomingChannel else prevProv.accountSource,
                billingAmountSource = if (takeIncomingBilling) incomingChannel else prevProv.billingAmountSource,
                exchangeRateSource = if (takeIncomingBilling && incoming.exchangeRate != null) incomingChannel else prevProv.exchangeRateSource,
                statusSource = if (mergedStatus != existing.status) incomingChannel else prevProv.statusSource,
            ),
            updatedAtEpochMs = nowEpochMs,
        )
    }

    /**
     * 跨账户内部转账自动识别：
     * 1. 新事件为 TRANSFER（如微信「零钱充值」/「零钱提现」/「信用卡还款」）：匹配 10 分钟内同金额同币种的 EXPENSE/INCOME（如银行扣款短信），自动合并并升级为 TRANSFER。
     * 2. 新事件为 EXPENSE/INCOME（如银行扣款/入账短信）：
     *    - 若 10 分钟内已有同金额 TRANSFER，直接归并进该 TRANSFER；
     *    - 若 10 分钟内存在相反方向（EXPENSE ↔ INCOME）且账户标识明确不同的记录（如 CARD_1234 支出 ¥500 + CARD_5678 入账 ¥500），
     *      自动识别为「银行账户间互转」并合并升级为单一 TRANSFER，不计入消费支出。
     */
    private suspend fun findCrossAccountTransferCandidate(incoming: ParsedTransaction): Transaction? {
        if (incoming.txType == TransactionType.REFUND) return null
        val windowStart = incoming.occurredAtEpochMs - policy.transferPairWindowMs
        val windowEnd = incoming.occurredAtEpochMs + policy.transferPairWindowMs

        suspend fun query(type: TransactionType): List<Transaction> = store.findDedupCandidates(
            txType = type,
            originalCurrency = incoming.originalAmount.currencyCode,
            originalAmountMinor = incoming.originalAmount.minorUnits,
            windowStartEpochMs = windowStart,
            windowEndEpochMs = windowEnd,
            targetEpochMs = incoming.occurredAtEpochMs,
        )

        return when (incoming.txType) {
            TransactionType.TRANSFER -> {
                query(TransactionType.EXPENSE).firstOrNull()
                    ?: query(TransactionType.INCOME).firstOrNull()
            }
            TransactionType.EXPENSE -> {
                query(TransactionType.TRANSFER).firstOrNull()
                    ?: query(TransactionType.INCOME).firstOrNull { candidate ->
                        isDistinctKnownAccount(candidate.accountIdentifier, incoming.accountIdentifier)
                    }
            }
            TransactionType.INCOME -> {
                query(TransactionType.TRANSFER).firstOrNull()
                    ?: query(TransactionType.EXPENSE).firstOrNull { candidate ->
                        isDistinctKnownAccount(candidate.accountIdentifier, incoming.accountIdentifier)
                    }
            }
            TransactionType.REFUND -> null
        }
    }

    private fun isDistinctKnownAccount(a: String?, b: String?): Boolean {
        val normA = a?.trim()?.uppercase().orEmpty()
        val normB = b?.trim()?.uppercase().orEmpty()
        return normA.isNotEmpty() && normB.isNotEmpty() && normA != normB
    }

    private fun mergeAsInternalTransfer(
        existing: Transaction,
        incoming: ParsedTransaction,
        incomingChannel: CaptureChannel,
        nowEpochMs: Long,
    ): Transaction {
        val merged = mergeTransactions(existing, incoming, incomingChannel, nowEpochMs)
        val fromAcc = when {
            existing.txType == TransactionType.EXPENSE -> existing.accountIdentifier
            incoming.txType == TransactionType.EXPENSE -> incoming.accountIdentifier
            else -> existing.accountIdentifier ?: incoming.accountIdentifier
        }
        val toAcc = when {
            existing.txType == TransactionType.INCOME -> existing.accountIdentifier
            incoming.txType == TransactionType.INCOME -> incoming.accountIdentifier
            else -> incoming.accountIdentifier ?: existing.accountIdentifier
        }
        val combinedAccount = if (isDistinctKnownAccount(fromAcc, toAcc)) {
            "$fromAcc → $toAcc"
        } else {
            merged.accountIdentifier
        }
        val transferMerchant = when {
            incoming.txType == TransactionType.TRANSFER && incoming.merchantName.isNotBlank() -> incoming.merchantName
            existing.txType == TransactionType.TRANSFER && existing.merchantName.isNotBlank() -> existing.merchantName
            combinedAccount != null && combinedAccount.contains("→") -> "账户互转 ($combinedAccount)"
            else -> merged.merchantName.ifBlank { "账户内部互转" }
        }
        return merged.copy(
            txType = TransactionType.TRANSFER,
            status = TransactionStatus.SETTLED,
            merchantName = transferMerchant,
            accountIdentifier = combinedAccount,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    /**
     * 商户名与商品明细优先级：无障碍 / 支付 App 通知 > 截图 OCR > 邮件/账单导入 > 银行短信/银行通知
     */
    private fun merchantPriority(channel: CaptureChannel?, isBankFallback: Boolean): Int = when (channel) {
        CaptureChannel.ACCESSIBILITY -> 100
        CaptureChannel.NOTIFICATION -> if (isBankFallback) 45 else 90
        CaptureChannel.OCR_SCREENSHOT -> 70
        CaptureChannel.IMAP_EMAIL, CaptureChannel.CSV_IMPORT, CaptureChannel.PDF_IMPORT -> 60
        CaptureChannel.SMS -> 40
        CaptureChannel.MANUAL -> 110
        null -> 0
    }

    /**
     * 卡尾号、本币折算额、清算汇率与境外手续费优先级：邮件/对账单 > 银行短信 > 银行通知 > 无障碍 > OCR
     */
    private fun financialPriority(channel: CaptureChannel?, isBankFallback: Boolean): Int = when (channel) {
        CaptureChannel.IMAP_EMAIL, CaptureChannel.CSV_IMPORT, CaptureChannel.PDF_IMPORT -> 100
        CaptureChannel.SMS -> 90
        CaptureChannel.NOTIFICATION -> if (isBankFallback) 85 else 50
        CaptureChannel.ACCESSIBILITY -> 60
        CaptureChannel.OCR_SCREENSHOT -> 40
        CaptureChannel.MANUAL -> 110
        null -> 0
    }

    private fun isWithinPercent(a: Long, b: Long, percent: Int): Boolean {
        if (a == 0L || b == 0L) return a == b
        val diff = kotlin.math.abs(a - b)
        val base = maxOf(kotlin.math.abs(a), kotlin.math.abs(b))
        return diff * 100L <= base * percent
    }

    companion object {
        fun appendRefundedNote(existingNote: String): String {
            val trimmed = existingNote.trim()
            return when {
                trimmed.isEmpty() -> "已退款"
                trimmed.contains("已退款") -> trimmed
                else -> "$trimmed · 已退款"
            }
        }
    }
}
