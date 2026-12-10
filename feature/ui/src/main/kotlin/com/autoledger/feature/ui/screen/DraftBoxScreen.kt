package com.autoledger.feature.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.database.mapper.toDomain
import com.autoledger.core.database.mapper.toEntity
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.feature.ui.components.CategoryBadgeIcon
import com.autoledger.feature.ui.components.CategoryCatalog
import com.autoledger.feature.ui.components.DisplayLabels
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.TranStarSectionHeader
import com.autoledger.feature.ui.components.TranStarTag
import com.autoledger.feature.ui.components.TransactionDetailSheetContent
import com.autoledger.feature.ui.components.hyperGlassContainerColor
import com.autoledger.feature.ui.theme.ExpenseRed
import com.autoledger.feature.ui.theme.PreAuthAmber
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class DraftBoxUiState(
    val pendingAuthList: List<Transaction> = emptyList(),
    val needsReviewList: List<Transaction> = emptyList(),
    val selectedSourceEvents: List<TransactionSourceEventEntity> = emptyList(),
)

@HiltViewModel
class DraftBoxViewModel @Inject constructor(
    private val transactionDao: TransactionDao,
    private val sourceEventDao: TransactionSourceEventDao,
) : ViewModel() {

    private val selectedSourceEvents = MutableStateFlow<List<TransactionSourceEventEntity>>(emptyList())

    val uiState: StateFlow<DraftBoxUiState> = combine(
        transactionDao.observeInRange(0L, Long.MAX_VALUE)
            .map { list -> list.filter { it.status == TransactionStatus.PENDING_AUTH }.map { it.toDomain() } },
        transactionDao.observeNeedsReview().map { list -> list.map { it.toDomain() } },
        selectedSourceEvents,
    ) { pendingAuth, needsReview, sourceEvents ->
        DraftBoxUiState(
            pendingAuthList = pendingAuth,
            needsReviewList = needsReview,
            selectedSourceEvents = sourceEvents,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DraftBoxUiState())

    fun loadSourceEvents(txId: String) {
        selectedSourceEvents.value = emptyList()
        viewModelScope.launch {
            selectedSourceEvents.value = sourceEventDao.getForTransaction(txId)
        }
    }

    fun updateTransaction(updated: Transaction) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            var finalTx = updated.copy(
                needsReview = false,
                updatedAtEpochMs = now,
            )
            if (finalTx.txType == com.autoledger.core.model.TransactionType.REFUND &&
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
                    }
                    unmarked.size > 1 -> {
                        finalTx = finalTx.copy(needsReview = true)
                    }
                }
            }
            transactionDao.upsert(finalTx.toEntity())
        }
    }

    fun markSettled(tx: Transaction) {
        viewModelScope.launch {
            transactionDao.upsert(
                tx.copy(
                    status = TransactionStatus.SETTLED,
                    isBillingAmountEstimated = false,
                    needsReview = false,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ).toEntity()
            )
        }
    }

    fun markVoided(tx: Transaction) {
        viewModelScope.launch {
            transactionDao.upsert(
                tx.copy(
                    status = TransactionStatus.VOIDED,
                    needsReview = false,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ).toEntity()
            )
        }
    }

    fun approveReview(tx: Transaction) {
        viewModelScope.launch {
            transactionDao.upsert(
                tx.copy(
                    needsReview = false,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ).toEntity()
            )
        }
    }

    fun deleteTransaction(id: String) {
        viewModelScope.launch {
            transactionDao.deleteById(id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftBoxScreen(
    viewModel: DraftBoxViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val colors = MaterialTheme.colorScheme
    var inspectingTx by remember { mutableStateOf<Transaction?>(null) }
    val dateFmt = remember {
        DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
    }

    val openDetail: (Transaction) -> Unit = { tx ->
        inspectingTx = tx
        viewModel.loadSourceEvents(tx.id)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            TranStarSectionHeader(
                title = "预授权挂起",
                trailing = "${state.pendingAuthList.size} 笔",
            )
        }
        if (state.pendingAuthList.isEmpty()) {
            item {
                TranStarPanelCard {
                    Text("暂无挂起的预授权记录。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        } else {
            items(state.pendingAuthList, key = { "pa_${it.id}" }) { tx ->
                val category = CategoryCatalog.resolveFor(tx)
                TranStarPanelCard(
                    modifier = Modifier.animateItem(),
                    onClick = { openDetail(tx) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadgeIcon(preset = category)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tx.merchantName.ifBlank { "未知商户" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                TranStarTag(text = "预授权", color = PreAuthAmber)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${dateFmt.format(Instant.ofEpochMilli(tx.occurredAtEpochMs))} · ${DisplayLabels.account(tx.accountIdentifier)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "查看详情",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "原币 ${tx.originalAmount.toPlainString()} · 本币 ${tx.billingAmount?.toPlainString() ?: "待结算"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(onClick = { viewModel.markSettled(tx) }) { Text("核销入账") }
                        OutlinedButton(onClick = { viewModel.markVoided(tx) }) { Text("已撤销") }
                        TextButton(onClick = { openDetail(tx) }) { Text("查看详情") }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            TranStarSectionHeader(
                title = "待复核草稿箱",
                trailing = "${state.needsReviewList.size} 笔 · 点击卡片查看详情",
            )
        }
        if (state.needsReviewList.isEmpty()) {
            item {
                TranStarPanelCard {
                    Text("草稿箱已清空。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        } else {
            items(state.needsReviewList, key = { "rev_${it.id}" }) { tx ->
                val category = CategoryCatalog.resolveFor(tx)
                TranStarPanelCard(
                    modifier = Modifier.animateItem(),
                    onClick = { openDetail(tx) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadgeIcon(preset = category)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${DisplayLabels.txType(tx.txType)} · ${tx.merchantName.ifBlank { "未命名" }}",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${dateFmt.format(Instant.ofEpochMilli(tx.occurredAtEpochMs))} · ${tx.originalAmount.toPlainString()} · ${DisplayLabels.account(tx.accountIdentifier)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tx.note.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "备注：${tx.note}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "查看详情",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(onClick = { viewModel.approveReview(tx) }) { Text("确认无误") }
                        OutlinedButton(onClick = { openDetail(tx) }) { Text("查看详情") }
                        TextButton(onClick = { viewModel.deleteTransaction(tx.id) }) {
                            Text("删除", color = ExpenseRed)
                        }
                    }
                }
            }
        }
    }

    // 预授权 / 草稿箱详情与编辑 BottomSheet（默认 100% 不透明，清晰查看原始多源证据链）
    inspectingTx?.let { tx ->
        ModalBottomSheet(
            onDismissRequest = { inspectingTx = null },
            containerColor = colors.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            TransactionDetailSheetContent(
                tx = tx,
                sourceEvents = state.selectedSourceEvents,
                title = if (tx.status == TransactionStatus.PENDING_AUTH) "预授权详情" else "草稿详情",
                saveButtonLabel = if (tx.needsReview) "保存并确认无误" else "保存修改",
                onSave = { updated ->
                    viewModel.updateTransaction(updated)
                    inspectingTx = null
                },
                onDelete = {
                    viewModel.deleteTransaction(tx.id)
                    inspectingTx = null
                },
            )
        }
    }
}
