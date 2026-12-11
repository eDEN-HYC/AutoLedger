package com.autoledger.feature.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.model.CurrencyMinorUnit
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.MerchantCategoryClassifier
import com.autoledger.core.rules.parser.AmountCurrencyParser
import com.autoledger.feature.ui.theme.ExpenseRed
import com.autoledger.feature.ui.theme.PreAuthAmber
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 账单详情、草稿复核与预授权核销共享 BottomSheet 内容。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionDetailSheetContent(
    tx: Transaction,
    sourceEvents: List<TransactionSourceEventEntity>,
    onSave: (Transaction) -> Unit,
    onDelete: () -> Unit,
    title: String = "交易详情",
    saveButtonLabel: String = "保存修改",
) {
    val initialMoney = tx.billingAmount ?: tx.originalAmount
    var amountText by remember(tx.id) {
        mutableStateOf(
            if (initialMoney.minorUnits == 0L) {
                ""
            } else {
                CurrencyMinorUnit.toBigDecimal(initialMoney.minorUnits, initialMoney.currencyCode).toPlainString()
            }
        )
    }
    var merchant by remember(tx.id) { mutableStateOf(tx.merchantName) }
    var account by remember(tx.id) { mutableStateOf(tx.accountIdentifier.orEmpty()) }
    var note by remember(tx.id) { mutableStateOf(tx.note) }
    var selectedCategoryId by remember(tx.id) { mutableStateOf(CategoryCatalog.resolveFor(tx).id) }
    var userPickedCategory by remember(tx.id) { mutableStateOf(false) }
    var selectedStatus by remember(tx.id) { mutableStateOf(tx.status) }
    var selectedTxType by remember(tx.id) { mutableStateOf(tx.txType) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun maybeAutoCategorize(newMerchant: String, newNote: String, newTxType: TransactionType) {
        if (userPickedCategory) return
        val autoCat = MerchantCategoryClassifier.classify(
            txType = newTxType,
            merchantName = newMerchant,
            itemDescription = tx.itemDescription,
            note = newNote,
        ).categoryId
        if (autoCat != null) {
            selectedCategoryId = autoCat
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认删除交易？") },
            text = { Text("删除后将同时释放去重指纹，允许后续短信/IMAP 重新拉取。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("删除", color = ExpenseRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }

    val colors = MaterialTheme.colorScheme
    val occurredFmt = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tx.needsReview) {
                    TranStarTag(text = "待复核", color = PreAuthAmber)
                }
                TranStarTag(text = DisplayLabels.txType(tx.txType))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = (tx.billingAmount ?: tx.originalAmount).toPlainString(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.primary,
            )
            Text(
                text = "${occurredFmt.format(Instant.ofEpochMilli(tx.occurredAtEpochMs))} · 来源 ${DisplayLabels.channel(tx.primarySourceChannel)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (tx.itemDescription.isNotBlank()) {
                Text(
                    text = "商品明细：${tx.itemDescription}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (tx.billingAmount != null && tx.billingAmount!!.currencyCode != tx.originalAmount.currencyCode) {
                Text(
                    text = "原币 ${tx.originalAmount.toPlainString()} · 汇率 ${tx.exchangeRate?.toPlainString() ?: "-"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("金额（${initialMoney.currencyCode}，如 29.90）") },
            placeholder = { Text("请输入金额") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = merchant,
            onValueChange = {
                merchant = it
                maybeAutoCategorize(it, note, selectedTxType)
            },
            label = { Text("商户名称") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = account,
            onValueChange = { account = it },
            label = { Text("账户标识（如 CARD_1234 / 微信零钱 / 花呗）") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = note,
            onValueChange = {
                note = it
                maybeAutoCategorize(merchant, it, selectedTxType)
            },
            label = { Text("备注") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        Text("交易类型（支出 / 收入 / 退款 / 内部转账）", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                TransactionType.EXPENSE to "支出",
                TransactionType.INCOME to "收入",
                TransactionType.REFUND to "退款",
                TransactionType.TRANSFER to "内部转账",
            ).forEach { (type, label) ->
                FilterChip(
                    selected = selectedTxType == type,
                    onClick = { selectedTxType = type },
                    label = { Text(label) },
                )
            }
        }

        Text("状态（预授权 / 已入账 / 已撤销）", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TransactionStatus.entries.forEach { st ->
                FilterChip(
                    selected = selectedStatus == st,
                    onClick = { selectedStatus = st },
                    label = { Text(DisplayLabels.status(st)) },
                )
            }
        }

        Text("选择分类", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CategoryCatalog.presets.forEach { preset ->
                FilterChip(
                    selected = selectedCategoryId == preset.id,
                    onClick = {
                        userPickedCategory = true
                        selectedCategoryId = preset.id
                    },
                    label = { Text(preset.name, fontSize = 11.sp) },
                )
            }
        }

        TranStarSectionHeader(
            title = "多源融合证据链",
            trailing = "${sourceEvents.size} 条",
        )
        if (sourceEvents.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceContainer,
                contentColor = colors.onSurface,
            ) {
                Text(
                    text = "暂无原始来源快照（可能为手动记账或历史导入记录）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sourceEvents.forEach { ev ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceContainer,
                        contentColor = colors.onSurface,
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "${fmt.format(Instant.ofEpochMilli(ev.capturedAtEpochMs))} · ${DisplayLabels.channel(ev.sourceChannel)} · ${ev.matchedRuleId ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = ev.desensitizedSnippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    val parsedEditedMoney = amountText.trim().takeIf { it.isNotEmpty() }?.let { raw ->
                        AmountCurrencyParser.parseMoney(
                            rawNumber = raw,
                            rawCurrencyToken = initialMoney.currencyCode,
                            defaultCurrency = initialMoney.currencyCode,
                        )
                    }
                    val updatedOriginal = when {
                        parsedEditedMoney == null -> tx.originalAmount
                        tx.originalAmount.currencyCode == parsedEditedMoney.currencyCode -> parsedEditedMoney
                        tx.originalAmount.minorUnits == 0L -> parsedEditedMoney
                        else -> tx.originalAmount
                    }
                    val updatedBilling = when {
                        parsedEditedMoney == null -> tx.billingAmount
                        tx.billingAmount != null && tx.billingAmount!!.currencyCode == parsedEditedMoney.currencyCode -> parsedEditedMoney
                        tx.billingAmount == null && parsedEditedMoney.currencyCode == "CNY" -> parsedEditedMoney
                        else -> tx.billingAmount
                    }
                    onSave(
                        tx.copy(
                            txType = selectedTxType,
                            originalAmount = updatedOriginal,
                            billingAmount = updatedBilling,
                            merchantName = merchant.trim(),
                            accountIdentifier = account.trim().ifBlank { null },
                            note = note.trim(),
                            categoryId = selectedCategoryId,
                            status = selectedStatus,
                            isBillingAmountEstimated = if (selectedStatus == TransactionStatus.SETTLED) false else tx.isBillingAmountEstimated,
                            needsReview = false,
                        )
                    )
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Text(saveButtonLabel, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = { confirmDelete = true },
                shape = RoundedCornerShape(50),
                modifier = Modifier.height(48.dp),
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = ExpenseRed, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("删除", color = ExpenseRed)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
