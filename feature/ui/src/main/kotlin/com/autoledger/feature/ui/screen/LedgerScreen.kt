package com.autoledger.feature.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.database.mapper.toDomain
import com.autoledger.core.database.mapper.toEntity
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.FieldProvenance
import com.autoledger.core.model.Money
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.parser.AmountCurrencyParser
import com.autoledger.feature.capture.sms.HistoricalSmsBackfillScanner
import com.autoledger.feature.reconcile.csv.CsvStatementImporter
import com.autoledger.feature.reconcile.imap.ImapEmailSyncClient
import com.autoledger.feature.ui.components.CategoryBadgeIcon
import com.autoledger.feature.ui.components.CategoryCatalog
import com.autoledger.feature.ui.components.CategoryDonutChart
import com.autoledger.feature.ui.components.CategorySlice
import com.autoledger.feature.ui.components.DailySpendBarChart
import com.autoledger.feature.ui.components.DailySpendPoint
import com.autoledger.feature.ui.components.DisplayLabels
import com.autoledger.feature.ui.components.HyperGlassSurface
import com.autoledger.feature.ui.components.SegmentedListDefaults
import com.autoledger.feature.ui.components.capsuleCardEnterMotion
import com.autoledger.feature.ui.components.scrollScaleCapsule
import com.autoledger.feature.ui.components.TranStarHeroCard
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.TranStarSectionHeader
import com.autoledger.feature.ui.components.TranStarTag
import com.autoledger.feature.ui.components.TransactionDetailSheetContent
import com.autoledger.feature.ui.components.hyperGlassContainerColor
import com.autoledger.feature.ui.components.rememberAnimatedSegmentedShape
import com.autoledger.feature.ui.theme.ExpenseRed
import com.autoledger.feature.ui.theme.IncomeGreen
import com.autoledger.feature.ui.theme.PreAuthAmber
import com.autoledger.feature.ui.theme.RefundTeal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class PendingRefundMatch(
    val refund: Transaction,
    val candidates: List<Transaction>,
)

data class LedgerUiState(
    val currentMonth: YearMonth = YearMonth.now(),
    val transactions: List<Transaction> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<Transaction> = emptyList(),
    val netExpenseByCurrency: Map<String, Long> = emptyMap(),
    val grossExpenseCnyMinor: Long = 0L,
    val refundOffsetCnyMinor: Long = 0L,
    val pendingAuthCount: Int = 0,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val selectedSourceEvents: List<TransactionSourceEventEntity> = emptyList(),
    val pendingRefundMatch: PendingRefundMatch? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LedgerViewModel @Inject constructor(
    private val transactionDao: TransactionDao,
    private val sourceEventDao: TransactionSourceEventDao,
    private val csvImporter: CsvStatementImporter,
    private val smsBackfillScanner: HistoricalSmsBackfillScanner,
    private val imapSyncClient: ImapEmailSyncClient,
) : ViewModel() {

    private val selectedMonth = MutableStateFlow(YearMonth.now())
    private val searchQuery = MutableStateFlow("")
    private val statusMessage = MutableStateFlow<String?>(null)
    private val isSyncing = MutableStateFlow(false)
    private val selectedSourceEvents = MutableStateFlow<List<TransactionSourceEventEntity>>(emptyList())

    private val monthRangeFlow = selectedMonth.map { ym ->
        val zone = ZoneId.systemDefault()
        val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        start to end
    }

    private val searchResultsFlow = searchQuery.flatMapLatest { rawQuery ->
        val q = rawQuery.trim()
        if (q.isEmpty()) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            combine(
                transactionDao.observeInRange(0L, Long.MAX_VALUE).map { list -> list.map { it.toDomain() } },
                sourceEventDao.observeTransactionIdsMatchingSnippet(q).map { it.toSet() },
            ) { allTxs, snippetMatchedIds ->
                allTxs.filter { tx -> matchesSearchQuery(tx, q, snippetMatchedIds) }
            }
        }
    }

    private val pendingRefundMatchFlow = transactionDao.observeNeedsReview().map { reviewList ->
        val refunds = reviewList
            .map { it.toDomain() }
            .filter {
                it.txType == TransactionType.REFUND &&
                    it.originalAmount.minorUnits > 0L &&
                    it.linkedTransactionId == null
            }
        var found: PendingRefundMatch? = null
        for (refund in refunds) {
            val candidates = transactionDao.findRecentExpensesForRefundLink(
                originalCurrency = refund.originalAmount.currencyCode,
                originalAmountMinor = refund.originalAmount.minorUnits,
                windowStartEpochMs = refund.occurredAtEpochMs - 30L * 24L * 3600_000L,
                windowEndEpochMs = refund.occurredAtEpochMs,
            ).map { it.toDomain() }.filter { !it.note.contains("已退款") }
            if (candidates.size > 1) {
                found = PendingRefundMatch(refund = refund, candidates = candidates)
                break
            }
        }
        found
    }

    val uiState: StateFlow<LedgerUiState> = combine(
        selectedMonth,
        monthRangeFlow.flatMapLatest { (start, end) ->
            transactionDao.observeInRange(start, end).map { list -> list.map { it.toDomain() } }
        },
        monthRangeFlow.flatMapLatest { (start, end) ->
            transactionDao.observeNetExpenseByCategory(start, end)
        },
        combine(searchQuery, searchResultsFlow) { q, res -> q to res },
        combine(isSyncing, statusMessage, selectedSourceEvents, pendingRefundMatchFlow) { s, m, e, pm ->
            arrayOf<Any?>(s, m, e, pm)
        },
    ) { ym, txs, categoryRows, searchPair, extras ->
        val netByCurrency = categoryRows
            .groupBy { it.billingCurrency }
            .mapValues { (_, rows) -> rows.sumOf { it.netExpenseMinor } }

        val settledTxs = txs.filter { it.status == TransactionStatus.SETTLED }
        val grossExpense = settledTxs
            .filter { it.txType == TransactionType.EXPENSE && (it.billingAmount?.currencyCode ?: it.originalAmount.currencyCode) == "CNY" }
            .sumOf { (it.billingAmount?.minorUnits ?: it.originalAmount.minorUnits) + it.foreignFeeMinor }
        val refundOffset = settledTxs
            .filter { it.txType == TransactionType.REFUND && (it.billingAmount?.currencyCode ?: it.originalAmount.currencyCode) == "CNY" }
            .sumOf { it.billingAmount?.minorUnits ?: it.originalAmount.minorUnits }

        @Suppress("UNCHECKED_CAST")
        LedgerUiState(
            currentMonth = ym,
            transactions = txs,
            searchQuery = searchPair.first,
            searchResults = searchPair.second,
            netExpenseByCurrency = netByCurrency,
            grossExpenseCnyMinor = grossExpense,
            refundOffsetCnyMinor = refundOffset,
            pendingAuthCount = txs.count { it.status == TransactionStatus.PENDING_AUTH },
            isSyncing = extras[0] as Boolean,
            statusMessage = extras[1] as String?,
            selectedSourceEvents = extras[2] as List<TransactionSourceEventEntity>,
            pendingRefundMatch = extras[3] as PendingRefundMatch?,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerUiState())

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    private fun matchesSearchQuery(
        tx: Transaction,
        rawQuery: String,
        snippetMatchedIds: Set<String>,
    ): Boolean {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return true
        if (tx.id in snippetMatchedIds) return true
        if (tx.merchantName.lowercase().contains(q)) return true
        if (tx.itemDescription.lowercase().contains(q)) return true
        if (tx.note.lowercase().contains(q)) return true
        if ((tx.accountIdentifier ?: "").lowercase().contains(q)) return true
        if (DisplayLabels.account(tx.accountIdentifier).lowercase().contains(q)) return true
        if (CategoryCatalog.resolveFor(tx).name.lowercase().contains(q)) return true

        // 金额匹配（支持输入 20 / 20.00 / ¥20 / 149.59）
        val cleanedNum = q.removePrefix("¥").removePrefix("￥").trim()
        val origNum = CurrencyMinorUnit.toBigDecimal(tx.originalAmount.minorUnits, tx.originalAmount.currencyCode).toPlainString()
        val origStripped = origNum.removeSuffix(".00")
        if (origNum.contains(cleanedNum) || origStripped.contains(cleanedNum) || tx.originalAmount.toPlainString().lowercase().contains(q)) {
            return true
        }
        tx.billingAmount?.let { bill ->
            val billNum = CurrencyMinorUnit.toBigDecimal(bill.minorUnits, bill.currencyCode).toPlainString()
            val billStripped = billNum.removeSuffix(".00")
            if (billNum.contains(cleanedNum) || billStripped.contains(cleanedNum) || bill.toPlainString().lowercase().contains(q)) {
                return true
            }
        }
        return false
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
    }

    fun loadSourceEvents(txId: String) {
        viewModelScope.launch {
            selectedSourceEvents.value = sourceEventDao.getForTransaction(txId)
        }
    }

    suspend fun findTransactionById(txId: String): Transaction? =
        transactionDao.getById(txId)?.toDomain()

    fun updateTransaction(updated: Transaction) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            var finalTx = updated.copy(updatedAtEpochMs = now)
            if (finalTx.txType == TransactionType.REFUND &&
                finalTx.originalAmount.minorUnits > 0L &&
                finalTx.linkedTransactionId == null
            ) {
                val unmarked = transactionDao.findRecentExpensesForRefundLink(
                    originalCurrency = finalTx.originalAmount.currencyCode,
                    originalAmountMinor = finalTx.originalAmount.minorUnits,
                    windowStartEpochMs = finalTx.occurredAtEpochMs - 30L * 24L * 3600_000L,
                    windowEndEpochMs = finalTx.occurredAtEpochMs,
                ).map { it.toDomain() }.filter { !it.note.contains("已退款") }
                when {
                    unmarked.size == 1 -> {
                        val target = unmarked.single()
                        val newNote = com.autoledger.core.rules.fusion.TransactionFusionEngine.appendRefundedNote(target.note)
                        transactionDao.upsert(target.copy(note = newNote, updatedAtEpochMs = now).toEntity())
                        finalTx = finalTx.copy(linkedTransactionId = target.id, needsReview = false)
                        transactionDao.upsert(finalTx.toEntity())
                        statusMessage.value = "交易已更新，并已为「${target.merchantName}」备注「已退款」"
                        return@launch
                    }
                    unmarked.size > 1 -> {
                        finalTx = finalTx.copy(needsReview = true)
                    }
                }
            }
            transactionDao.upsert(finalTx.toEntity())
            statusMessage.value = "交易已更新"
        }
    }

    fun confirmRefundExpenseMatch(refund: Transaction, chosenExpense: Transaction) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newNote = com.autoledger.core.rules.fusion.TransactionFusionEngine.appendRefundedNote(chosenExpense.note)
            transactionDao.upsert(
                chosenExpense.copy(
                    note = newNote,
                    updatedAtEpochMs = now,
                ).toEntity()
            )
            transactionDao.upsert(
                refund.copy(
                    linkedTransactionId = chosenExpense.id,
                    needsReview = false,
                    updatedAtEpochMs = now,
                ).toEntity()
            )
            statusMessage.value = "已为「${chosenExpense.merchantName}」备注「已退款」"
        }
    }

    fun dismissRefundExpenseMatch(refund: Transaction) {
        viewModelScope.launch {
            transactionDao.upsert(
                refund.copy(
                    needsReview = false,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ).toEntity()
            )
        }
    }

    fun quickSetCategory(tx: Transaction, categoryId: String) {
        val catName = CategoryCatalog.byId(categoryId).name
        viewModelScope.launch {
            transactionDao.upsert(
                tx.copy(
                    categoryId = categoryId,
                    needsReview = false,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ).toEntity()
            )
            statusMessage.value = "已归类为「$catName」"
        }
    }

    fun addManualTransaction(
        txType: TransactionType,
        rawAmount: String,
        currencyCode: String,
        merchant: String,
        accountIdentifier: String,
        categoryId: String,
        note: String,
    ) {
        val money = AmountCurrencyParser.parseMoney(
            rawNumber = rawAmount,
            rawCurrencyToken = currencyCode,
            defaultCurrency = currencyCode,
        )
        if (money == null || money.minorUnits <= 0L) {
            statusMessage.value = "金额格式无效，请输入正确数字"
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val resolvedCategory = if (categoryId == "other" || categoryId.isBlank()) {
                com.autoledger.core.rules.engine.MerchantCategoryClassifier.classify(
                    txType = txType,
                    merchantName = merchant,
                    note = note,
                ).categoryId ?: categoryId
            } else {
                CategoryCatalog.normalizeId(categoryId) ?: categoryId
            }
            val tx = Transaction(
                id = UUID.randomUUID().toString(),
                txType = txType,
                status = TransactionStatus.SETTLED,
                occurredAtEpochMs = now,
                originalAmount = money,
                billingAmount = if (money.currencyCode == "CNY") money else null,
                isBillingAmountEstimated = false,
                accountIdentifier = accountIdentifier.ifBlank { "MANUAL" },
                merchantName = merchant.ifBlank { "手动记账" },
                categoryId = resolvedCategory,
                note = note.trim(),
                primarySourceChannel = CaptureChannel.MANUAL,
                fieldProvenance = FieldProvenance(
                    merchantSource = CaptureChannel.MANUAL,
                    accountSource = CaptureChannel.MANUAL,
                    originalAmountSource = CaptureChannel.MANUAL,
                    statusSource = CaptureChannel.MANUAL,
                ),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            transactionDao.upsert(tx.toEntity())
            statusMessage.value = "已手动记录：${tx.merchantName} ${money.toPlainString()}"
        }
    }

    fun deleteTransaction(id: String) {
        viewModelScope.launch {
            transactionDao.deleteById(id)
            statusMessage.value = "已删除该条交易（已释放去重指纹）"
        }
    }

    fun importCsvUri(uri: Uri) {
        viewModelScope.launch {
            isSyncing.value = true
            statusMessage.value = "正在解析并核销账单文件（支持 CSV / 微信 XLSX）…"
            val result = csvImporter.importFromUri(uri)
            isSyncing.value = false
            statusMessage.value = result.fold(
                onSuccess = { r ->
                    "账单导入(${r.dialect.name})：解析 ${r.totalParsedRows} 条 · 新建 ${r.createdCount} · 合并 ${r.mergedCount} · 重复跳过 ${r.duplicateIgnoredCount}" +
                        if (r.skippedCount > 0) " · 跳过 ${r.skippedCount}" else ""
                },
                onFailure = { "账单导入失败：${it.message}" },
            )
        }
    }

    fun backfillSms30Days() {
        viewModelScope.launch {
            isSyncing.value = true
            statusMessage.value = "正在回扫近 30 天银行短信…"
            val now = System.currentTimeMillis()
            val start = now - 30L * 24L * 3600_000L
            runCatching { smsBackfillScanner.backfillRange(start, now) }
                .onSuccess { s ->
                    statusMessage.value = "短信补录：扫描 ${s.totalScanned} 条 · 新建 ${s.createdCount} · 合并 ${s.mergedCount} · 核销 ${s.settledPreAuthCount} · 重复跳过 ${s.duplicateIgnoredCount}"
                }
                .onFailure { statusMessage.value = "短信补录失败：${it.message}" }
            isSyncing.value = false
        }
    }

    fun syncImapNow() {
        viewModelScope.launch {
            isSyncing.value = true
            statusMessage.value = "正在通过本地 IMAP 极速检索近 30 天对账邮件…"
            val result = imapSyncClient.syncNow(forceFullLookback = true)
            isSyncing.value = false
            statusMessage.value = result.fold(
                onSuccess = { s ->
                    if (s.messagesFetched == 0) {
                        "IMAP 已连接，近 30 天未命中白名单邮件"
                    } else {
                        "IMAP 同步完成：命中 ${s.messagesFetched} 封 · 新建 ${s.createdCount} · 合并 ${s.mergedCount} · 核销 ${s.settledPreAuthCount}"
                    }
                },
                onFailure = { "IMAP 拉取失败：${it.message}" },
            )
        }
    }
}

private enum class LedgerTxFilter(val label: String) {
    EXPENSE_ONLY("支出"),
    ALL("全部"),
    TRANSFER_INCOME("转账/收入"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    onOpenDraftBox: () -> Unit = {},
    focusTransactionId: String? = null,
    onConsumedFocusTransaction: () -> Unit = {},
    onToolbarButtonBoundsChanged: (Int, Rect) -> Unit = { _, _ -> },
    triggerCsvImportToken: Int = 0,
    viewModel: LedgerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var showAnalytics by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var txFilter by remember { mutableStateOf(LedgerTxFilter.EXPENSE_ONLY) }
    var editingTx by remember { mutableStateOf<Transaction?>(null) }
    var showManualDialog by remember { mutableStateOf(false) }

    LaunchedEffect(focusTransactionId) {
        val targetId = focusTransactionId ?: return@LaunchedEffect
        showAnalytics = false
        val target = viewModel.findTransactionById(targetId)
            ?: state.transactions.firstOrNull { it.txType == TransactionType.EXPENSE }
            ?: state.transactions.firstOrNull()
        if (target != null) {
            if (target.txType == TransactionType.TRANSFER || target.txType == TransactionType.INCOME) {
                txFilter = LedgerTxFilter.ALL
            }
            viewModel.loadSourceEvents(target.id)
            editingTx = target
        }
        onConsumedFocusTransaction()
    }

    val isSearching = state.searchQuery.isNotBlank()
    val sourceTransactions = if (isSearching) state.searchResults else state.transactions

    val filteredTransactions = remember(sourceTransactions, txFilter, isSearching) {
        if (isSearching) {
            sourceTransactions
        } else {
            when (txFilter) {
                LedgerTxFilter.EXPENSE_ONLY -> sourceTransactions.filter {
                    it.txType == TransactionType.EXPENSE || it.txType == TransactionType.REFUND
                }
                LedgerTxFilter.ALL -> sourceTransactions
                LedgerTxFilter.TRANSFER_INCOME -> sourceTransactions.filter {
                    it.txType == TransactionType.TRANSFER || it.txType == TransactionType.INCOME
                }
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCsvUri(uri)
    }

    LaunchedEffect(triggerCsvImportToken) {
        if (triggerCsvImportToken > 0) {
            csvLauncher.launch(arrayOf("*/*"))
        }
    }

    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 2 ||
                (listState.firstVisibleItemIndex >= 1 && listState.firstVisibleItemScrollOffset > 300)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Material 3 Expressive 清爽顶部栏（参考 TelemetryCleaner 主页顶栏）
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "自动记账",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    if (showSearchBar && state.searchQuery.isNotBlank()) {
                                        viewModel.updateSearchQuery("")
                                    }
                                    showSearchBar = !showSearchBar
                                },
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    onToolbarButtonBoundsChanged(0, coords.boundsInRoot())
                                },
                            ) {
                                Icon(
                                    if (showSearchBar) Icons.Default.Close else Icons.Default.Search,
                                    contentDescription = "搜索账单",
                                    tint = if (showSearchBar || isSearching) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { csvLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    onToolbarButtonBoundsChanged(1, coords.boundsInRoot())
                                },
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = "导入微信/支付宝账单", tint = colors.onSurfaceVariant)
                            }
                            IconButton(
                                onClick = viewModel::backfillSms30Days,
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    onToolbarButtonBoundsChanged(2, coords.boundsInRoot())
                                },
                            ) {
                                Icon(Icons.Default.Sms, contentDescription = "回扫短信", tint = colors.onSurfaceVariant)
                            }
                            IconButton(
                                onClick = viewModel::syncImapNow,
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    onToolbarButtonBoundsChanged(3, coords.boundsInRoot())
                                },
                            ) {
                                Icon(Icons.Default.Email, contentDescription = "邮箱对账", tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                    AnimatedVisibility(visible = showSearchBar || isSearching) {
                        Column {
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = viewModel::updateSearchQuery,
                                placeholder = { Text("搜索金额、商户名或原交易关键词（跨月检索）", style = MaterialTheme.typography.bodySmall) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (isSearching) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "全账本搜索「${state.searchQuery.trim()}」命中 ${filteredTransactions.size} 笔",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                )
                            }
                        }
                    }
                    if (state.isSyncing) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)),
                        )
                    }
                    state.statusMessage?.let { msg ->
                        Spacer(Modifier.height(4.dp))
                        Text(msg, style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                }
            }

            // 2. TelemetryCleaner 风格 28dp primaryContainer 大圆角状态总览卡
            if (!isSearching) {
                item {
                    TranStarHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "本月净支出",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = colors.surface.copy(alpha = 0.55f),
                            contentColor = colors.onSurface,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                IconButton(onClick = viewModel::previousMonth, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上月", modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "${state.currentMonth.year}年${state.currentMonth.monthValue.toString().padStart(2, '0')}月",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                IconButton(onClick = viewModel::nextMonth, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下月", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (state.netExpenseByCurrency.isEmpty()) {
                        Text(
                            text = "¥0.00",
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.onPrimaryContainer,
                        )
                    } else {
                        state.netExpenseByCurrency.forEach { (cur, minor) ->
                            val prefix = if (cur == "CNY") "¥" else "$cur "
                            Text(
                                text = "$prefix${CurrencyMinorUnit.toBigDecimal(minor, cur).toPlainString()}",
                                style = MaterialTheme.typography.headlineLarge,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        HeroStatInline(
                            label = "总支出",
                            value = "¥${CurrencyMinorUnit.toBigDecimal(state.grossExpenseCnyMinor, "CNY").toPlainString()}",
                        )
                        HeroStatInline(
                            label = "退款",
                            value = "¥${CurrencyMinorUnit.toBigDecimal(state.refundOffsetCnyMinor, "CNY").toPlainString()}",
                        )
                        HeroStatInline(
                            label = "预授权",
                            value = "${state.pendingAuthCount} 笔",
                            modifier = Modifier.clickable(onClick = onOpenDraftBox),
                        )
                    }
                }
            }
            }

            // 3. M3 Expressive 胶囊分段控制器（流水 / 统计）
            if (!isSearching) {
                item {
                    SegmentedTrackToggle(
                        leftLabel = "流水明细",
                        rightLabel = "统计分析",
                        selectedRight = showAnalytics,
                        onSelectRight = { showAnalytics = it },
                    )
                }
            }

            // 4. 轻量色调胶囊筛选条（支出 / 全部 / 转账/收入）
            if (!showAnalytics && !isSearching) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LedgerTxFilter.entries.forEach { option ->
                                val selected = txFilter == option
                                HyperGlassSurface(
                                    onClick = { txFilter = option },
                                    shape = RoundedCornerShape(50),
                                    solidFallbackColor = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                                    contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                    tintWithPrimary = selected,
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = "${filteredTransactions.size} 笔",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            if (showAnalytics && !isSearching) {
                item {
                    AnalyticsSection(
                        month = state.currentMonth,
                        transactions = state.transactions,
                        onTransactionClick = { tx ->
                            editingTx = tx
                            viewModel.loadSourceEvents(tx.id)
                        },
                    )
                }
            } else if (filteredTransactions.isEmpty()) {
                item {
                    TranStarPanelCard {
                        Text(if (isSearching) "未找到匹配账单" else "暂无记录", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                isSearching -> "未找到包含「${state.searchQuery.trim()}」的金额、商户或原始交易记录，请尝试其他关键词。"
                                state.transactions.isEmpty() -> "本月暂无交易记录。点击右上角图标可导入微信/支付宝账单，或点击右下角「+」手动记账。"
                                else -> "当前筛选「${txFilter.label}」下暂无记录，可切换上方筛选查看其他类型。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            } else {
                // Android 16 / Material 3 Expressive 分段列表（2dp 间隙 + 首尾 20dp / 中间 4dp / 按压 14dp 弹性圆角）
                val zone = ZoneId.systemDefault()
                val grouped = filteredTransactions.groupBy { tx ->
                    Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zone).toLocalDate()
                }
                val today = LocalDate.now(zone)

                grouped.forEach { (date, dayTxs) ->
                    // 当日净收支（支出为负、退款/收入为正）：负收益标 -¥xxx，正收益直标 ¥xxx
                    val dayCashflowCny = dayTxs
                        .filter { it.status == TransactionStatus.SETTLED && (it.billingAmount?.currencyCode ?: it.originalAmount.currencyCode) == "CNY" }
                        .sumOf { tx ->
                            val amt = tx.billingAmount?.minorUnits ?: tx.originalAmount.minorUnits
                            when (tx.txType) {
                                TransactionType.EXPENSE -> -(amt + tx.foreignFeeMinor)
                                TransactionType.REFUND, TransactionType.INCOME -> amt
                                TransactionType.TRANSFER -> 0L
                            }
                        }
                    val dayTrailing = if (dayCashflowCny < 0L) {
                        "-¥${CurrencyMinorUnit.toBigDecimal(-dayCashflowCny, "CNY").toPlainString()}"
                    } else {
                        "¥${CurrencyMinorUnit.toBigDecimal(dayCashflowCny, "CNY").toPlainString()}"
                    }
                    val dateLabel = when (date) {
                        today -> "今天 · ${date.monthValue}月${date.dayOfMonth}日"
                        today.minusDays(1) -> "昨天 · ${date.monthValue}月${date.dayOfMonth}日"
                        else -> "${date.monthValue}月${date.dayOfMonth}日 ${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)}"
                    }

                    item(key = "day_group_$date") {
                        Column(
                            modifier = Modifier
                                .animateItem()
                                .capsuleCardEnterMotion(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TranStarSectionHeader(
                                title = dateLabel,
                                trailing = dayTrailing,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(SegmentedListDefaults.Gap)) {
                                dayTxs.forEachIndexed { index, tx ->
                                    val interactionSource = remember(tx.id) { MutableInteractionSource() }
                                    val shape = rememberAnimatedSegmentedShape(
                                        index = index,
                                        count = dayTxs.size,
                                        interactionSource = interactionSource,
                                    )
                                    HyperGlassSurface(
                                        onClick = {
                                            editingTx = tx
                                            viewModel.loadSourceEvents(tx.id)
                                        },
                                        interactionSource = interactionSource,
                                        shape = shape,
                                        solidFallbackColor = colors.surfaceContainerLow,
                                        contentColor = colors.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .scrollScaleCapsule(),
                                    ) {
                                        TransactionRowContent(
                                            tx = tx,
                                            onQuickCategorize = { catId ->
                                                viewModel.quickSetCategory(tx, catId)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 右下角悬浮操作区：上方「一键回顶部」毛玻璃按钮 + 下方 M3 Expressive 手动记账 FAB
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedVisibility(
                visible = showScrollToTop,
                enter = fadeIn() + scaleIn(initialScale = 0.8f),
                exit = fadeOut() + scaleOut(targetScale = 0.8f),
            ) {
                HyperGlassSurface(
                    onClick = {
                        coroutineScope.launch {
                            listState.animateScrollToItem(0)
                        }
                    },
                    shape = CircleShape,
                    solidFallbackColor = colors.surfaceContainerHigh,
                    contentColor = colors.primary,
                    elevated = true,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "回到顶部",
                            tint = colors.primary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            FloatingActionButton(
                onClick = { showManualDialog = true },
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                shape = RoundedCornerShape(18.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "手动记一笔")
            }
        }
    }

    // 交易详情与编辑 BottomSheet（默认 100% 不透明，清晰阅读与编辑）
    editingTx?.let { tx ->
        ModalBottomSheet(
            onDismissRequest = { editingTx = null },
            containerColor = colors.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            TransactionDetailSheetContent(
                tx = tx,
                sourceEvents = state.selectedSourceEvents,
                onSave = { updated ->
                    viewModel.updateTransaction(updated)
                    editingTx = null
                },
                onDelete = {
                    viewModel.deleteTransaction(tx.id)
                    editingTx = null
                },
            )
        }
    }

    // 手动记账弹窗
    if (showManualDialog) {
        ManualTransactionDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { type, amt, cur, merchant, acc, catId, note ->
                viewModel.addManualTransaction(type, amt, cur, merchant, acc, catId, note)
                showManualDialog = false
            },
        )
    }

    // 多笔同金额支出退款归属选择弹窗（仅修改选中支出的备注为「已退款」，不撤销原扣款）
    state.pendingRefundMatch?.let { prompt ->
        val dateFmt = remember {
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissRefundExpenseMatch(prompt.refund) },
            title = { Text("选择已退款的原支出账单") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "收到退款「${prompt.refund.merchantName}」${prompt.refund.originalAmount.toPlainString()}，近 30 天有 ${prompt.candidates.size} 笔同金额支出，请选择需要备注「已退款」的账单（不会撤销原扣款）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    prompt.candidates.forEach { expense ->
                        Surface(
                            onClick = { viewModel.confirmRefundExpenseMatch(prompt.refund, expense) },
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = expense.merchantName.ifBlank { "未命名商户" },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = expense.originalAmount.toPlainString(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = "${dateFmt.format(Instant.ofEpochMilli(expense.occurredAtEpochMs))} · ${DisplayLabels.account(expense.accountIdentifier)}" +
                                        if (expense.note.isNotBlank()) " · ${expense.note}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissRefundExpenseMatch(prompt.refund) }) {
                    Text("暂不标记")
                }
            },
        )
    }
}

@Composable
private fun HeroStatInline(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = onContainer.copy(alpha = 0.72f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = onContainer,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun SegmentedTrackToggle(
    leftLabel: String,
    rightLabel: String,
    selectedRight: Boolean,
    onSelectRight: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    HyperGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(50),
        solidFallbackColor = colors.surfaceContainer,
        elevated = false,
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
            Surface(
                onClick = { onSelectRight(false) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                color = if (!selectedRight) colors.primaryContainer else Color.Transparent,
                contentColor = if (!selectedRight) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = leftLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (!selectedRight) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
            Surface(
                onClick = { onSelectRight(true) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                color = if (selectedRight) colors.primaryContainer else Color.Transparent,
                contentColor = if (selectedRight) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = rightLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selectedRight) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

private val QUICK_CATEGORY_OPTIONS = listOf(
    "food" to "餐饮",
    "ai" to "AI",
    "shopping" to "购物",
    "life" to "生活",
    "transport" to "交通",
    "digital" to "数码",
    "entertainment" to "娱乐",
    "housing" to "水电",
    "health" to "医疗",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransactionRowContent(
    tx: Transaction,
    onQuickCategorize: (String) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val timeText = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(tx.occurredAtEpochMs))

    val category = CategoryCatalog.resolveFor(tx)
    val needsQuickCategory = tx.categoryId == null &&
        tx.txType == TransactionType.EXPENSE &&
        category.id == "other"
    val amountColor = when {
        tx.status == TransactionStatus.PENDING_AUTH -> PreAuthAmber
        tx.txType == TransactionType.EXPENSE -> colors.onSurface
        tx.txType == TransactionType.INCOME -> IncomeGreen
        tx.txType == TransactionType.REFUND -> RefundTeal
        else -> colors.onSurfaceVariant
    }
    val sign = when (tx.txType) {
        TransactionType.EXPENSE -> "-"
        TransactionType.INCOME, TransactionType.REFUND -> "+"
        TransactionType.TRANSFER -> ""
    }
    val primaryMoney = tx.billingAmount ?: tx.originalAmount
    val formattedPrimary = if (primaryMoney.currencyCode == "CNY") {
        "$sign¥${CurrencyMinorUnit.toBigDecimal(primaryMoney.minorUnits, "CNY").toPlainString()}"
    } else {
        "$sign${primaryMoney.toPlainString()}"
    }
    val showDualCurrency = tx.billingAmount != null &&
        tx.billingAmount!!.currencyCode != tx.originalAmount.currencyCode

    val subtitleParts = buildList {
        add(timeText)
        tx.accountIdentifier?.let { add(DisplayLabels.account(it)) }
        if (tx.txType == TransactionType.EXPENSE && category.id != "other") {
            add(category.name)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryBadgeIcon(preset = category)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tx.merchantName.ifBlank { "未命名商户" },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    when {
                        tx.status == TransactionStatus.PENDING_AUTH -> TranStarTag(text = "预授权", color = PreAuthAmber)
                        tx.status == TransactionStatus.VOIDED -> TranStarTag(text = "已撤销", color = colors.onSurfaceVariant)
                        tx.txType == TransactionType.TRANSFER -> TranStarTag(text = "转账", color = colors.primary)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formattedPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = amountColor,
                    fontFamily = FontFamily.Monospace,
                )
                if (showDualCurrency) {
                    val fxStr = tx.exchangeRate?.stripTrailingZeros()?.toPlainString()?.let { " @$it" }.orEmpty()
                    Text(
                        text = "${tx.originalAmount.toPlainString()}$fxStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        if (needsQuickCategory) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.padding(start = 54.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QUICK_CATEGORY_OPTIONS.forEach { (catId, shortName) ->
                    val preset = CategoryCatalog.byId(catId)
                    Surface(
                        onClick = { onQuickCategorize(catId) },
                        shape = RoundedCornerShape(50),
                        color = colors.surfaceContainerHigh,
                        contentColor = preset.color,
                    ) {
                        Text(
                            text = shortName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private enum class AnalyticsSortField(val label: String) {
    TIME("按时间"),
    AMOUNT("按金额"),
}

@Composable
private fun AnalyticsSection(
    month: YearMonth,
    transactions: List<Transaction>,
    onTransactionClick: (Transaction) -> Unit,
) {
    var selectedCategoryId by remember(month) { mutableStateOf<String?>(null) }
    var sortField by remember { mutableStateOf(AnalyticsSortField.TIME) }
    var sortDescending by remember { mutableStateOf(true) }

    val settled = transactions.filter {
        it.status == TransactionStatus.SETTLED &&
            it.txType in setOf(TransactionType.EXPENSE, TransactionType.REFUND) &&
            (it.billingAmount?.currencyCode ?: it.originalAmount.currencyCode) == "CNY"
    }

    val slices = settled
        .groupBy { CategoryCatalog.resolveFor(it).id }
        .map { (catId, list) ->
            val net = list.sumOf { tx ->
                val amt = tx.billingAmount?.minorUnits ?: tx.originalAmount.minorUnits
                if (tx.txType == TransactionType.EXPENSE) amt + tx.foreignFeeMinor else -amt
            }
            CategorySlice(
                preset = CategoryCatalog.byId(catId),
                amountMinor = net,
                currencyCode = "CNY",
            )
        }
    val totalNet = slices.sumOf { it.amountMinor }.coerceAtLeast(0L)

    val selectedCategoryTxs = remember(settled, selectedCategoryId, sortField, sortDescending) {
        if (selectedCategoryId == null) {
            emptyList()
        } else {
            val filtered = settled.filter { CategoryCatalog.resolveFor(it).id == selectedCategoryId }
            when (sortField) {
                AnalyticsSortField.TIME -> if (sortDescending) {
                    filtered.sortedByDescending { it.occurredAtEpochMs }
                } else {
                    filtered.sortedBy { it.occurredAtEpochMs }
                }
                AnalyticsSortField.AMOUNT -> if (sortDescending) {
                    filtered.sortedByDescending { (it.billingAmount?.minorUnits ?: it.originalAmount.minorUnits) + it.foreignFeeMinor }
                } else {
                    filtered.sortedBy { (it.billingAmount?.minorUnits ?: it.originalAmount.minorUnits) + it.foreignFeeMinor }
                }
            }
        }
    }

    val zone = ZoneId.systemDefault()
    val dailyTotals = settled.groupBy { tx ->
        Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zone).dayOfMonth
    }.mapValues { (_, list) ->
        list.sumOf { tx ->
            val amt = tx.billingAmount?.minorUnits ?: tx.originalAmount.minorUnits
            if (tx.txType == TransactionType.EXPENSE) amt + tx.foreignFeeMinor else -amt
        }.coerceAtLeast(0L)
    }
    val dailyPoints = (1..month.lengthOfMonth()).map { day ->
        DailySpendPoint(dayOfMonth = day, amountMinor = dailyTotals[day] ?: 0L)
    }

    val byAccount = settled
        .groupBy { DisplayLabels.account(it.accountIdentifier) }
        .mapValues { (_, list) ->
            list.sumOf { tx ->
                val amt = tx.billingAmount?.minorUnits ?: tx.originalAmount.minorUnits
                if (tx.txType == TransactionType.EXPENSE) amt + tx.foreignFeeMinor else -amt
            }
        }
        .entries
        .filter { it.value > 0L }
        .sortedByDescending { it.value }

    val colors = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TranStarPanelCard {
            TranStarSectionHeader(
                title = "分类净支出占比",
                trailing = if (selectedCategoryId != null) "已选中 · 再次点击收起" else "点击扇区查看明细",
            )
            Spacer(Modifier.height(10.dp))
            CategoryDonutChart(
                slices = slices,
                totalMinor = totalNet,
                currencyCode = "CNY",
                selectedCategoryId = selectedCategoryId,
                onSelectCategory = { selectedCategoryId = it },
            )
        }

        AnimatedVisibility(
            visible = selectedCategoryId != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val preset = CategoryCatalog.byId(selectedCategoryId)
            val dateFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(zone)
            TranStarPanelCard(highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CategoryBadgeIcon(preset = preset)
                        Column {
                            Text(
                                text = "${preset.name}明细",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "共 ${selectedCategoryTxs.size} 笔 · 点击单笔可编辑",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(onClick = { selectedCategoryId = null }) {
                        Text("收起")
                    }
                }
                Spacer(Modifier.height(8.dp))
                // 排序控制栏：按时间 / 按金额 + 正序 / 倒序
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnalyticsSortField.entries.forEach { field ->
                            val active = sortField == field
                            Surface(
                                onClick = { sortField = field },
                                shape = RoundedCornerShape(50),
                                color = if (active) colors.primaryContainer else colors.surfaceContainerHigh.copy(alpha = 0.6f),
                                contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            ) {
                                Text(
                                    text = field.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = { sortDescending = !sortDescending },
                        shape = RoundedCornerShape(50),
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.SwapVert, contentDescription = "切换正倒序", modifier = Modifier.size(14.dp))
                            Text(
                                text = if (sortDescending) "倒序" else "正序",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f), thickness = 0.6.dp)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    selectedCategoryTxs.forEach { tx ->
                        val money = tx.billingAmount ?: tx.originalAmount
                        val sign = if (tx.txType == TransactionType.REFUND) "+" else "-"
                        val color = if (tx.txType == TransactionType.REFUND) RefundTeal else colors.onSurface
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onTransactionClick(tx) }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tx.merchantName.ifBlank { "未命名商户" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${dateFmt.format(Instant.ofEpochMilli(tx.occurredAtEpochMs))} · ${DisplayLabels.account(tx.accountIdentifier)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$sign${money.toPlainString()}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = color,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }

        TranStarPanelCard {
            TranStarSectionHeader(title = "每日消费趋势")
            Spacer(Modifier.height(8.dp))
            DailySpendBarChart(points = dailyPoints, currencyCode = "CNY")
        }

        TranStarPanelCard {
            TranStarSectionHeader(title = "账户渠道分布")
            Spacer(Modifier.height(10.dp))
            if (byAccount.isEmpty()) {
                Text("暂无账户分布数据。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                val maxAcc = byAccount.first().value.coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    byAccount.forEach { (acc, minor) ->
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(acc, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                                Text(
                                    "¥${CurrencyMinorUnit.toBigDecimal(minor, "CNY").toPlainString()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            LinearProgressIndicator(
                                progress = { (minor.toFloat() / maxAcc.toFloat()).coerceIn(0.05f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                                color = colors.primary,
                                trackColor = colors.surfaceContainerHighest,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualTransactionDialog(
    onDismiss: () -> Unit,
    onConfirm: (TransactionType, String, String, String, String, String, String) -> Unit,
) {
    var txType by remember { mutableStateOf(TransactionType.EXPENSE) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("CNY") }
    var merchant by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("WECHAT_BALANCE") }
    var categoryId by remember { mutableStateOf("food") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动记一笔", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransactionType.entries.forEach { t ->
                        FilterChip(
                            selected = txType == t,
                            onClick = { txType = t },
                            label = { Text(DisplayLabels.txType(t), fontSize = 11.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("金额（如 38.50）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CNY", "SGD", "USD", "JPY", "EUR", "HKD").forEach { cur ->
                        FilterChip(
                            selected = currency == cur,
                            onClick = { currency = cur },
                            label = { Text(cur, fontSize = 11.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("商户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = { Text("账户（如 CARD_1234 / 微信零钱）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(txType, amount, currency, merchant, account, categoryId, note) },
            ) { Text("入账") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
