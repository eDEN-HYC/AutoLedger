package com.autoledger.core.rules

import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.SkippedEventLog
import com.autoledger.core.model.Transaction
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import com.autoledger.core.rules.engine.RuleEngine
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.core.rules.fusion.FusionTransactionStore
import com.autoledger.core.rules.fusion.SourceEventRecord
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import com.autoledger.core.rules.model.ParseResult
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class RuleEngineAndFusionTest {

    private lateinit var store: InMemoryFusionStore
    private lateinit var ruleEngine: RuleEngine
    private lateinit var fusionEngine: TransactionFusionEngine

    @Before
    fun setUp() {
        store = InMemoryFusionStore()
        ruleEngine = RuleEngine()
        fusionEngine = TransactionFusionEngine(
            ruleEngine = ruleEngine,
            store = store,
        )
    }

    @Test
    fun `CMB Mastercard real SMS pre-auth freeze then next-day settlement reconciles into single SETTLED tx`() = runTest {
        val day1Time = 1_764_584_100_000L // 12月01日 18:15
        val day2Time = 1_764_669_300_000L // 12月02日 17:55

        // 真实样本 1：招行万事达借记卡境外预授权冻结
        val preAuthEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.SMS,
            sourceHash = "sms_cmb_preauth_1",
            sourceOrigin = "95555",
            capturedAtEpochMs = day1Time,
            rawBody = "【招商银行】您账户4681于12月01日18:15在GOOGLE*GOOGLE*ONE 01M  SINGAPORE     SGP预授权冻结SGD28.99（人民币149.59），请留意后续扣款通知。",
        )

        val preAuthOutcome = fusionEngine.ingest(preAuthEvent)
        assertThat(preAuthOutcome).isInstanceOf(FusionOutcome.Created::class.java)
        val pendingTx = (preAuthOutcome as FusionOutcome.Created).transaction
        assertThat(pendingTx.status).isEqualTo(TransactionStatus.PENDING_AUTH)
        assertThat(pendingTx.txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(pendingTx.accountIdentifier).isEqualTo("CARD_4681")
        assertThat(pendingTx.originalAmount.currencyCode).isEqualTo("SGD")
        assertThat(pendingTx.originalAmount.minorUnits).isEqualTo(2899L)
        assertThat(pendingTx.billingAmount?.currencyCode).isEqualTo("CNY")
        assertThat(pendingTx.billingAmount?.minorUnits).isEqualTo(14959L)
        assertThat(pendingTx.isBillingAmountEstimated).isTrue()

        // 真实样本 2：次日正式完成扣款（商户后缀变化 + 仅报人民币金额 + 附带交易预授权时间）
        val settleEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.SMS,
            sourceHash = "sms_cmb_settle_2",
            sourceOrigin = "95555",
            capturedAtEpochMs = day2Time,
            rawBody = "【招商银行】您账户4681于12月02日17:55在GOOGLE*GOOGLE*ONE 01M\\8 MARINA BOULEVARD完成扣款人民币149.59（交易预授权时间12月01日18:15）",
        )

        val settleOutcome = fusionEngine.ingest(settleEvent)
        assertThat(settleOutcome).isInstanceOf(FusionOutcome.SettledPreAuth::class.java)
        val settledTx = (settleOutcome as FusionOutcome.SettledPreAuth).transaction

        assertThat(settledTx.id).isEqualTo(pendingTx.id)
        assertThat(settledTx.status).isEqualTo(TransactionStatus.SETTLED)
        // 原币 SGD 28.99 完整保留，本币 149.59 CNY 标记为最终确认入账
        assertThat(settledTx.originalAmount.currencyCode).isEqualTo("SGD")
        assertThat(settledTx.originalAmount.minorUnits).isEqualTo(2899L)
        assertThat(settledTx.billingAmount?.currencyCode).isEqualTo("CNY")
        assertThat(settledTx.billingAmount?.minorUnits).isEqualTo(14959L)
        assertThat(settledTx.isBillingAmountEstimated).isFalse()
        assertThat(settledTx.exchangeRate).isEqualTo(BigDecimal("5.160055"))
        assertThat(store.transactions).hasSize(1)
        assertThat(store.sourceEvents).hasSize(2)
    }

    @Test
    fun `merges WeChat accessibility and bank SMS within 5-minute window using field priority`() = runTest {
        val t0 = 1_764_700_000_000L

        val wechatA11y = RawTransactionEvent(
            sourceChannel = CaptureChannel.ACCESSIBILITY,
            sourceHash = "a11y_wechat_starbucks_1",
            sourceOrigin = "com.tencent.mm",
            capturedAtEpochMs = t0,
            rawBody = "支付成功\n商户：星巴克咖啡(国贸店)\n实付：¥38.00\n付款方式：招商银行借记卡(4681)",
        )
        val first = fusionEngine.ingest(wechatA11y)
        assertThat(first).isInstanceOf(FusionOutcome.Created::class.java)

        // 45 秒后银行短信到达（商户名较泛化，但卡尾号与入账渠道权威）
        val bankSms = RawTransactionEvent(
            sourceChannel = CaptureChannel.SMS,
            sourceHash = "sms_cmb_38_1",
            sourceOrigin = "95555",
            capturedAtEpochMs = t0 + 45_000L,
            rawBody = "【招商银行】您账户4681于12月03日09:10快捷支付38.00元，余额1020.50元。",
        )
        val second = fusionEngine.ingest(bankSms)
        assertThat(second).isInstanceOf(FusionOutcome.Merged::class.java)
        val merged = (second as FusionOutcome.Merged).transaction

        assertThat(merged.merchantName).isEqualTo("星巴克咖啡(国贸店)")
        assertThat(merged.accountIdentifier).isEqualTo("CARD_4681")
        assertThat(merged.fieldProvenance.merchantSource).isEqualTo(CaptureChannel.ACCESSIBILITY)
        assertThat(merged.fieldProvenance.accountSource).isEqualTo(CaptureChannel.SMS)
        assertThat(store.transactions).hasSize(1)

        // 无障碍页面重绘导致同一 sourceHash 再次上报 -> 直接幂等丢弃
        val duplicate = fusionEngine.ingest(wechatA11y)
        assertThat(duplicate).isInstanceOf(FusionOutcome.DuplicateIgnored::class.java)
    }

    @Test
    fun `skips WeChat folded notification summary and strips Alipay marketing tail`() = runTest {
        val foldedWechat = RawTransactionEvent(
            sourceChannel = CaptureChannel.NOTIFICATION,
            sourceOrigin = "com.tencent.mm",
            sourceHash = "notif_wechat_folded",
            capturedAtEpochMs = 1_764_710_000_000L,
            rawTitle = "微信支付",
            rawBody = "微信支付凭证",
        )
        val skipped = fusionEngine.ingest(foldedWechat)
        assertThat(skipped).isInstanceOf(FusionOutcome.Skipped::class.java)
        assertThat(store.skippedLogs).hasSize(1)

        val alipayNotif = RawTransactionEvent(
            sourceChannel = CaptureChannel.NOTIFICATION,
            sourceOrigin = "com.eg.android.AlipayGphone",
            sourceHash = "notif_alipay_marketing",
            capturedAtEpochMs = 1_764_710_060_000L,
            rawTitle = "支付宝",
            rawBody = "你已成功向瑞幸咖啡付款19.90元，领取红包立享优惠，点击查看详情",
        )
        val alipayOutcome = fusionEngine.ingest(alipayNotif)
        assertThat(alipayOutcome).isInstanceOf(FusionOutcome.Created::class.java)
        val tx = (alipayOutcome as FusionOutcome.Created).transaction
        assertThat(tx.merchantName).isEqualTo("瑞幸咖啡")
        assertThat(tx.originalAmount.minorUnits).isEqualTo(1990L)
        assertThat(tx.originalAmount.currencyCode).isEqualTo("CNY")
    }

    @Test
    fun `deduplicates cross-day refund between payment app and bank SMS and links original expense`() = runTest {
        val day0 = 1_764_720_000_000L
        val day2 = day0 + 2L * 24L * 60L * 60L * 1000L

        // 原消费
        val expense = (fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.ACCESSIBILITY,
                sourceHash = "exp_199",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = day0 - 3600_000L,
                rawBody = "支付成功\n收款方：淘宝官方旗舰店\n实付：¥199.00\n付款方式：招商银行借记卡(4681)",
            )
        ) as FusionOutcome.Created).transaction

        // 当日支付宝退款通知
        val appRefund = (fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "refund_app_199",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = day0,
                rawBody = "退款成功，199.00元已退回原付款方式",
            )
        ) as FusionOutcome.Created).transaction
        assertThat(appRefund.txType).isEqualTo(TransactionType.REFUND)
        assertThat(appRefund.linkedTransactionId).isEqualTo(expense.id)

        // 两天后银行短信退款到账 -> 命中 1–5 天退款时间窗并合并，不重复新建
        val bankRefundOutcome = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "refund_sms_199",
                sourceOrigin = "95555",
                capturedAtEpochMs = day2,
                rawBody = "【招商银行】您账户4681于12月05日收到退款入账人民币199.00元。",
            )
        )
        assertThat(bankRefundOutcome).isInstanceOf(FusionOutcome.Merged::class.java)
        val mergedRefund = (bankRefundOutcome as FusionOutcome.Merged).transaction
        assertThat(mergedRefund.id).isEqualTo(appRefund.id)
        assertThat(mergedRefund.accountIdentifier).isEqualTo("CARD_4681")
        assertThat(store.transactions.values.count { it.txType == TransactionType.REFUND }).isEqualTo(1)
    }

    @Test
    fun `marks 1 USD foreign card verification as PENDING_AUTH and supports JSON rule hot-reload`() = runTest {
        val cardCheck = RawTransactionEvent(
            sourceChannel = CaptureChannel.NOTIFICATION,
            sourceHash = "wallet_openai_1usd",
            sourceOrigin = "com.google.android.apps.walletnfcrel",
            capturedAtEpochMs = 1_764_730_000_000L,
            rawBody = "$1.00 at OPENAI ending in 4681",
        )
        val outcome = fusionEngine.ingest(cardCheck)
        assertThat(outcome).isInstanceOf(FusionOutcome.Created::class.java)
        val tx = (outcome as FusionOutcome.Created).transaction
        assertThat(tx.status).isEqualTo(TransactionStatus.PENDING_AUTH)
        assertThat(tx.originalAmount.currencyCode).isEqualTo("USD")
        assertThat(tx.originalAmount.minorUnits).isEqualTo(100L)

        // JSON 导出与热重载校验
        val exported = ruleEngine.exportJson()
        val reloadResult = ruleEngine.reloadFromJson(exported)
        assertThat(reloadResult.isSuccess).isTrue()
        assertThat(ruleEngine.currentConfig().rules).isNotEmpty()
    }

    @Test
    fun `parses WeChat accessibility canonical refund and income payloads cleanly`() = runTest {
        val refundEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.ACCESSIBILITY,
            sourceHash = "a11y_wechat_refund_1",
            sourceOrigin = "com.tencent.mm",
            capturedAtEpochMs = 1_764_740_000_000L,
            rawBody = "退款成功\n商户：星巴克咖啡\n实付：¥38.00\n付款方式：退回零钱\n商品：拿铁咖啡",
        )
        val refundOutcome = fusionEngine.ingest(refundEvent)
        assertThat(refundOutcome).isInstanceOf(FusionOutcome.Created::class.java)
        val refundTx = (refundOutcome as FusionOutcome.Created).transaction
        assertThat(refundTx.txType).isEqualTo(TransactionType.REFUND)
        assertThat(refundTx.merchantName).isEqualTo("星巴克咖啡")
        assertThat(refundTx.originalAmount.minorUnits).isEqualTo(3800L)
        assertThat(refundTx.accountIdentifier).isEqualTo("WECHAT_BALANCE")
        assertThat(refundTx.itemDescription).isEqualTo("拿铁咖啡")

        val incomeEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.ACCESSIBILITY,
            sourceHash = "a11y_wechat_income_1",
            sourceOrigin = "com.tencent.mm",
            capturedAtEpochMs = 1_764_741_000_000L,
            rawBody = "收款成功\n商户：转账-来自张三\n实付：¥88.00\n付款方式：零钱",
        )
        val incomeOutcome = fusionEngine.ingest(incomeEvent)
        assertThat(incomeOutcome).isInstanceOf(FusionOutcome.Created::class.java)
        val incomeTx = (incomeOutcome as FusionOutcome.Created).transaction
        assertThat(incomeTx.txType).isEqualTo(TransactionType.INCOME)
        assertThat(incomeTx.merchantName).isEqualTo("转账-来自张三")
        assertThat(incomeTx.originalAmount.minorUnits).isEqualTo(8800L)
        assertThat(incomeTx.accountIdentifier).isEqualTo("WECHAT_BALANCE")
    }

    @Test
    fun `recognizes bank-to-bank SMS transfers and auto-pairs cross-account expense+income as TRANSFER`() = runTest {
        val t0 = 1_765_254_000_000L

        // 1. 招行跨行转账短信直接识别为 TRANSFER（不记为支出）
        val cmbTransfer = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_cmb_transfer_1",
                sourceOrigin = "95555",
                capturedAtEpochMs = t0,
                rawBody = "【招商银行】您账户4681于12月09日12:20跨行转账转出人民币500.00元，余额2000.00元。",
            )
        )
        assertThat(cmbTransfer).isInstanceOf(FusionOutcome.Created::class.java)
        assertThat((cmbTransfer as FusionOutcome.Created).transaction.txType).isEqualTo(TransactionType.TRANSFER)

        // 2. 银行 A 扣款短信（仅写支出，不含「转账」二字）+ 微信「零钱充值」（TRANSFER）在 5 分钟内到达 -> 合并并升级为单一 TRANSFER
        val bankDebit = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_cmb_debit_500",
                sourceOrigin = "95555",
                capturedAtEpochMs = t0 + 3_600_000L,
                rawBody = "【招商银行】您账户4681于12月09日13:20快捷支付人民币500.00元。",
            )
        )
        assertThat(bankDebit).isInstanceOf(FusionOutcome.Created::class.java)
        val debitId = (bankDebit as FusionOutcome.Created).transaction.id

        val wechatRecharge = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.ACCESSIBILITY,
                sourceHash = "a11y_wechat_recharge_500",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0 + 3_605_000L,
                rawBody = "内部转账\n商户：零钱充值\n实付：¥500.00\n付款方式：招商银行储蓄卡(4681)",
            )
        )
        assertThat(wechatRecharge).isInstanceOf(FusionOutcome.Merged::class.java)
        val mergedRecharge = (wechatRecharge as FusionOutcome.Merged).transaction
        assertThat(mergedRecharge.id).isEqualTo(debitId)
        assertThat(mergedRecharge.txType).isEqualTo(TransactionType.TRANSFER)

        // 3. A 卡支出 ¥800 + B 卡同额入账 ¥800（10 分钟内、不同卡尾号）-> 自动配对合并为银行账户间互转 TRANSFER
        val cardADebit = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_card_a_800",
                sourceOrigin = "95555",
                capturedAtEpochMs = t0 + 7_200_000L,
                rawBody = "【招商银行】您账户4681于12月09日14:20支出人民币800.00元。",
            )
        )
        assertThat(cardADebit).isInstanceOf(FusionOutcome.Created::class.java)

        val cardBCredit = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_card_b_800",
                sourceOrigin = "95588",
                capturedAtEpochMs = t0 + 7_230_000L,
                rawBody = "【工商银行】您尾号0134卡12月09日14:20收入人民币800.00元。",
            )
        )
        assertThat(cardBCredit).isInstanceOf(FusionOutcome.Merged::class.java)
        val pairedTransfer = (cardBCredit as FusionOutcome.Merged).transaction
        assertThat(pairedTransfer.txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(pairedTransfer.accountIdentifier).isEqualTo("CARD_4681 → CARD_0134")

        // 4. 银行非柜面日限额设置短信（5000 元限额）绝不可误记为支出或转账
        val limitSms = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_cmb_limit_5000",
                sourceOrigin = "95555",
                capturedAtEpochMs = t0 + 9_000_000L,
                rawBody = "【招商银行】尊敬的客户，已将您开立的尾号4681账户的非柜面渠道支出限额设置为日限额5000.00元，年限额200000.00元（折合人民币金额），该限额是指在非柜台渠道发起各类出金交易（包括但不限于转账汇款、境外汇款、快捷支付、POS消费、ATM取款等）的统一限额。",
            )
        )
        assertThat(limitSms).isInstanceOf(FusionOutcome.Skipped::class.java)
    }

    @Test
    fun `accurately classifies WeChat and Alipay notification templates for expense, income, refund, transfer and rejects noise`() = runTest {
        val baseTime = 1_765_300_000_000L

        // 1. 微信支付：无货币符号的「元」格式支出通知
        val wxExpense = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_notif_exp_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = baseTime,
                rawTitle = "微信支付",
                rawBody = "你已向湖南工商大学北校区一食堂010付款23.70元",
            )
        ) as FusionOutcome.Created
        assertThat(wxExpense.transaction.txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(wxExpense.transaction.merchantName).isEqualTo("湖南工商大学北校区一食堂010")
        assertThat(wxExpense.transaction.originalAmount.minorUnits).isEqualTo(2370L)

        // 2. 微信支付：收款通知
        val wxIncome = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_notif_inc_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = baseTime + 60_000L,
                rawTitle = "微信支付",
                rawBody = "微信支付收款4.70元",
            )
        ) as FusionOutcome.Created
        assertThat(wxIncome.transaction.txType).isEqualTo(TransactionType.INCOME)
        assertThat(wxIncome.transaction.originalAmount.minorUnits).isEqualTo(470L)

        // 3. 微信支付：零钱提现/充值通知 -> TRANSFER
        val wxTransfer = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_notif_tr_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = baseTime + 120_000L,
                rawTitle = "微信支付",
                rawBody = "零钱提现800.00元已到账",
            )
        ) as FusionOutcome.Created
        assertThat(wxTransfer.transaction.txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(wxTransfer.transaction.originalAmount.minorUnits).isEqualTo(80000L)

        // 4. 微信普通好友聊天含金额 -> 绝不误记
        val wxChat = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_notif_chat_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = baseTime + 180_000L,
                rawTitle = "张三",
                rawBody = "今天午饭花了25.00元",
            )
        )
        assertThat(wxChat).isInstanceOf(FusionOutcome.Skipped::class.java)

        // 5. 支付宝：「你有一笔xx元的支出」经典通知
        val aliExpense = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ali_notif_exp_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = baseTime + 240_000L,
                rawTitle = "支付宝",
                rawBody = "你有一笔32.50元的支出，点击查看详情",
            )
        ) as FusionOutcome.Created
        assertThat(aliExpense.transaction.txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(aliExpense.transaction.originalAmount.minorUnits).isEqualTo(3250L)
        assertThat(aliExpense.transaction.accountIdentifier).isEqualTo("ALIPAY")

        // 6. 支付宝：收款到账通知
        val aliIncome = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ali_notif_inc_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = baseTime + 300_000L,
                rawTitle = "支付宝",
                rawBody = "支付宝到账100.00元",
            )
        ) as FusionOutcome.Created
        assertThat(aliIncome.transaction.txType).isEqualTo(TransactionType.INCOME)
        assertThat(aliIncome.transaction.originalAmount.minorUnits).isEqualTo(10000L)

        // 7. 支付宝：花呗还款 / 余额宝转入 -> TRANSFER
        val aliTransfer = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ali_notif_tr_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = baseTime + 360_000L,
                rawTitle = "支付宝",
                rawBody = "花呗还款300.00元成功",
            )
        ) as FusionOutcome.Created
        assertThat(aliTransfer.transaction.txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(aliTransfer.transaction.originalAmount.minorUnits).isEqualTo(30000L)

        // 8. 支付宝：退款通知（「有一笔xx元的退款」）
        val aliRefund = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ali_notif_ref_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = baseTime + 420_000L,
                rawTitle = "支付宝",
                rawBody = "你有一笔19.90元的退款已到账",
            )
        ) as FusionOutcome.Created
        assertThat(aliRefund.transaction.txType).isEqualTo(TransactionType.REFUND)
        assertThat(aliRefund.transaction.originalAmount.minorUnits).isEqualTo(1990L)

        // 9. 支付宝：营销/账单提醒通知 -> 必须跳过
        val aliNoise = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ali_notif_noise_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = baseTime + 480_000L,
                rawTitle = "支付宝",
                rawBody = "本月花呗账单已出1200.00元，还款提醒：距离还款日还有3天",
            )
        )
        assertThat(aliNoise).isInstanceOf(FusionOutcome.Skipped::class.java)

        // 10. 招行收款/消费通知不应把「人民币」贪婪捕获为商户名
        val cmbIncome = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "cmb_notif_inc_1",
                sourceOrigin = "cmb.pb",
                capturedAtEpochMs = baseTime + 540_000L,
                rawTitle = "招商银行",
                rawBody = "您账户4681于12月09日20:56收款人民币1.00",
            )
        ) as FusionOutcome.Created
        assertThat(cmbIncome.transaction.merchantName).isEqualTo("招商银行入账")
        assertThat(cmbIncome.transaction.originalAmount.minorUnits).isEqualTo(100L)

        val cmbExpense = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "cmb_sms_exp_1",
                sourceOrigin = "95555",
                capturedAtEpochMs = baseTime + 600_000L,
                rawBody = "【招商银行】您账户4681于12月09日20:58消费星巴克人民币38.00元",
            )
        ) as FusionOutcome.Created
        assertThat(cmbExpense.transaction.merchantName).isEqualTo("星巴克")
        assertThat(cmbExpense.transaction.originalAmount.minorUnits).isEqualTo(3800L)

        // 11. 微信提现到账绝不可落入 INCOME，且与 2 分钟前同额招行收款自动融合并升级为 TRANSFER
        val wxWithdrawNotif = fusionEngine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_notif_withdraw_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = baseTime + 660_000L,
                rawTitle = "微信支付",
                rawBody = "提现已到账1.00元",
            )
        ) as FusionOutcome.Merged
        assertThat(wxWithdrawNotif.transaction.id).isEqualTo(cmbIncome.transaction.id)
        assertThat(wxWithdrawNotif.transaction.txType).isEqualTo(TransactionType.TRANSFER)
    }

    @Test
    fun settlementSmsMergesIntoAlreadySettledPreAuthWithoutDuplicate() = runTest {
        val store = InMemoryFusionStore()
        val engine = TransactionFusionEngine(RuleEngine(), store)

        val preAuthTime = 1_764_584_100_000L
        val settleTime = preAuthTime + 24L * 3600L * 1000L

        // 1. 首次预授权冻结 + 完成扣款核销为 SETTLED
        val freeze1 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "freeze_v1",
                sourceOrigin = "95555",
                capturedAtEpochMs = preAuthTime,
                rawBody = "您账户4681于12月01日18:15在GOOGLE*GOOGLE*ONE 01M SINGAPORE SGP预授权冻结SGD28.99（人民币149.59）。",
            )
        )
        assertThat(freeze1).isInstanceOf(FusionOutcome.Created::class.java)
        val settle1 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "settle_v1",
                sourceOrigin = "95555",
                capturedAtEpochMs = settleTime,
                rawBody = "您账户4681于12月02日18:15在GOOGLE*GOOGLE*ONE 01M\\8 MARINA BOULEVARD完成扣款人民币149.59（交易预授权时间12月01日18:15）。",
            )
        )
        assertThat(settle1).isInstanceOf(FusionOutcome.SettledPreAuth::class.java)
        assertThat(store.transactions).hasSize(1)

        // 2. 即使后续以不同 sourceHash 二次扫描同一笔「完成扣款」短信，也不得重复新建交易
        val settle2 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "settle_v2_rescan",
                sourceOrigin = "95555",
                capturedAtEpochMs = settleTime,
                rawBody = "您账户4681于12月02日18:15在GOOGLE*GOOGLE*ONE 01M\\8 MARINA BOULEVARD完成扣款人民币149.59（交易预授权时间12月01日18:15）。",
            )
        )
        assertThat(settle2).isInstanceOf(FusionOutcome.Merged::class.java)
        assertThat(store.transactions).hasSize(1)
    }

    @Test
    fun parsesPreFreezeVariantAsPendingAuth() = runTest {
        val engine = RuleEngine()
        val res = engine.evaluate(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "pre_freeze_variant",
                sourceOrigin = "95555",
                capturedAtEpochMs = 1_764_584_100_000L,
                rawBody = "您账户4681于12月01日18:15在OPENAI CHATGPT预冻结USD20.00（人民币145.00）。",
            )
        )
        assertThat(res).isInstanceOf(ParseResult.Matched::class.java)
        val parsed = (res as ParseResult.Matched).parsed
        assertThat(parsed.status).isEqualTo(TransactionStatus.PENDING_AUTH)
        assertThat(parsed.originalAmount.currencyCode).isEqualTo("USD")
    }

    @Test
    fun capturesPddAndWeChatAmountlessRefundDraftAndUpgradesWhenRealRefundArrives() = runTest {
        val store = InMemoryFusionStore()
        val engine = TransactionFusionEngine(RuleEngine(), store)
        val t0 = 1_765_361_800_000L

        // 1. 拼多多无金额退款通知
        val pdd = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "pdd_refund_1",
                sourceOrigin = "com.xunmeng.pinduoduo",
                capturedAtEpochMs = t0,
                rawTitle = "退款申请审核结果",
                rawBody = "商家已同意您的退款申请，系统会在1-2天内提交至此订单您的支付渠道处理。",
            )
        ) as FusionOutcome.Created
        assertThat(pdd.transaction.txType).isEqualTo(TransactionType.REFUND)
        assertThat(pdd.transaction.originalAmount.minorUnits).isEqualTo(0L)
        assertThat(pdd.transaction.needsReview).isTrue()
        assertThat(pdd.transaction.merchantName).isEqualTo("拼多多退款")

        // 2. 1 分钟后微信推送无金额「退款到账通知」：自动归并到同一笔草稿并保留「拼多多退款」
        val wx = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_refund_no_amt_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0 + 60_000L,
                rawTitle = "微信支付",
                rawBody = "退款到账通知",
            )
        ) as FusionOutcome.Merged
        assertThat(store.transactions).hasSize(1)
        assertThat(wx.transaction.merchantName).isEqualTo("拼多多退款")

        // 3. 随后带金额的真实退款到达（如短信/账单 29.90 元）：自动补全金额并清除待复核标记
        val realRefund = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "bank_refund_2990",
                sourceOrigin = "95555",
                capturedAtEpochMs = t0 + 300_000L,
                rawBody = "您账户4681于12月10日退款入账人民币29.90元。",
            )
        ) as FusionOutcome.Merged
        assertThat(store.transactions).hasSize(1)
        assertThat(realRefund.transaction.originalAmount.minorUnits).isEqualTo(2990L)
        assertThat(realRefund.transaction.needsReview).isFalse()
    }

    @Test
    fun crossVerifiesPddRealRefundWithSubsequentWeChatNoAmountNotice() = runTest {
        val store = InMemoryFusionStore()
        val engine = TransactionFusionEngine(RuleEngine(), store)
        val t0 = 1_765_362_000_000L

        // 1. 拼多多带金额真实退款通知先到（真实截图原文）
        val pdd = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "pdd_397_real",
                sourceOrigin = "com.xunmeng.pinduoduo",
                capturedAtEpochMs = t0,
                rawTitle = "退款成功通知",
                rawBody = "因您是优质用户，本次售后拼多多已为您处理退款成功397.00元。钱款已退回至您的微信账户中。",
            )
        ) as FusionOutcome.Created
        assertThat(pdd.transaction.txType).isEqualTo(TransactionType.REFUND)
        assertThat(pdd.transaction.originalAmount.minorUnits).isEqualTo(39700L)
        assertThat(pdd.transaction.merchantName).isEqualTo("拼多多退款")

        // 2. 紧接着微信推送无金额「退款到账通知」：反向交叉核实归并到同一笔 397.00 元，并补全微信零钱账户
        val wx = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "wx_397_notice",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0 + 15_000L,
                rawTitle = "微信支付",
                rawBody = "退款到账通知",
            )
        ) as FusionOutcome.Merged
        assertThat(store.transactions).hasSize(1)
        assertThat(wx.transaction.originalAmount.minorUnits).isEqualTo(39700L)
        assertThat(wx.transaction.merchantName).isEqualTo("拼多多退款")
        assertThat(wx.transaction.accountIdentifier).isEqualTo("WECHAT_BALANCE")
        assertThat(store.sourceEvents).hasSize(2)
    }

    @Test
    fun refundAutoMarksSingleMatchingExpenseNoteWithoutVoidingAndPromptsOnMultipleMatches() = runTest {
        val store = InMemoryFusionStore()
        val engine = TransactionFusionEngine(RuleEngine(), store)
        val t0 = 1_765_300_000_000L

        // 1. 唯一匹配场景：先有一笔 397.00 元支出
        val exp1 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "exp_397_1",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0,
                rawTitle = "微信支付",
                rawBody = "向拼多多商户付款¥397.00",
            )
        ) as FusionOutcome.Created

        // 收到 397.00 元退款：自动给原支出追加备注「已退款」，且不撤销原支出（保持 SETTLED）
        val ref1 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ref_397_1",
                sourceOrigin = "com.xunmeng.pinduoduo",
                capturedAtEpochMs = t0 + 3600_000L,
                rawTitle = "退款成功通知",
                rawBody = "本次售后拼多多已为您处理退款成功397.00元。",
            )
        ) as FusionOutcome.Created

        val updatedExp1 = store.transactions[exp1.transaction.id]!!
        assertThat(updatedExp1.note).contains("已退款")
        assertThat(updatedExp1.status).isEqualTo(TransactionStatus.SETTLED)
        assertThat(ref1.transaction.linkedTransactionId).isEqualTo(exp1.transaction.id)
        assertThat(ref1.transaction.needsReview).isFalse()

        // 2. 多笔匹配场景：有两笔 50.00 元未标记支出
        val expA = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "exp_50_a",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0 + 7200_000L,
                rawTitle = "微信支付",
                rawBody = "向淘宝商户A付款¥50.00",
            )
        ) as FusionOutcome.Created
        val expB = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "exp_50_b",
                sourceOrigin = "com.tencent.mm",
                capturedAtEpochMs = t0 + 10_800_000L,
                rawTitle = "微信支付",
                rawBody = "向淘宝商户B付款¥50.00",
            )
        ) as FusionOutcome.Created

        val ref50 = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "ref_50_1",
                sourceOrigin = "com.taobao.taobao",
                capturedAtEpochMs = t0 + 14_400_000L,
                rawTitle = "淘宝退款通知",
                rawBody = "您购买的商品退款成功，退款金额 ¥50.00 已退回。",
            )
        ) as FusionOutcome.Created

        // 两笔原支出均不得被自动修改，退款保持 needsReview=true 且 linkedTransactionId=null 以便前端弹窗选择
        assertThat(store.transactions[expA.transaction.id]!!.note).doesNotContain("已退款")
        assertThat(store.transactions[expB.transaction.id]!!.note).doesNotContain("已退款")
        assertThat(ref50.transaction.linkedTransactionId).isNull()
        assertThat(ref50.transaction.needsReview).isTrue()
    }
}

private class InMemoryFusionStore : FusionTransactionStore {
    val transactions = mutableMapOf<String, Transaction>()
    val sourceEvents = mutableListOf<SourceEventRecord>()
    val skippedLogs = mutableListOf<SkippedEventLog>()

    override suspend fun existsBySourceHash(sourceHash: String): Boolean =
        sourceEvents.any { it.sourceHash == sourceHash }

    override suspend fun findDedupCandidates(
        txType: TransactionType,
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = transactions.values
        .filter {
            it.txType == txType &&
                it.originalAmount.currencyCode == originalCurrency &&
                it.originalAmount.minorUnits == originalAmountMinor &&
                it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
        }
        .sortedBy { kotlin.math.abs(it.occurredAtEpochMs - targetEpochMs) }

    override suspend fun findPendingAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = transactions.values
        .filter {
            it.status == TransactionStatus.PENDING_AUTH &&
                (accountIdentifier == null || it.accountIdentifier == accountIdentifier) &&
                it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
        }
        .sortedByDescending { it.occurredAtEpochMs }

    override suspend fun findSettledAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = transactions.values
        .filter {
            it.status == TransactionStatus.SETTLED &&
                it.txType == TransactionType.EXPENSE &&
                (accountIdentifier == null || it.accountIdentifier == accountIdentifier) &&
                it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
        }
        .sortedByDescending { it.occurredAtEpochMs }

    override suspend fun findRecentExpensesForRefundLink(
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = transactions.values
        .filter {
            it.txType == TransactionType.EXPENSE &&
                it.originalAmount.currencyCode == originalCurrency &&
                it.originalAmount.minorUnits == originalAmountMinor &&
                it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
        }
        .sortedByDescending { it.occurredAtEpochMs }

    override suspend fun findRecentRefundsInWindow(
        originalCurrency: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = transactions.values
        .filter {
            it.txType == TransactionType.REFUND &&
                it.status != TransactionStatus.VOIDED &&
                it.originalAmount.currencyCode == originalCurrency &&
                it.originalAmount.minorUnits > 0L &&
                it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
        }
        .sortedBy { kotlin.math.abs(it.occurredAtEpochMs - targetEpochMs) }

    override suspend fun saveNewTransaction(transaction: Transaction, sourceEvent: SourceEventRecord) {
        transactions[transaction.id] = transaction
        sourceEvents += sourceEvent
    }

    override suspend fun updateMergedTransaction(transaction: Transaction, sourceEvent: SourceEventRecord) {
        transactions[transaction.id] = transaction
        sourceEvents += sourceEvent
    }

    override suspend fun recordSkippedEvent(log: SkippedEventLog) {
        skippedLogs += log
    }

    override suspend fun markExpenseNoteRefunded(expenseId: String, nowEpochMs: Long) {
        val tx = transactions[expenseId] ?: return
        transactions[expenseId] = tx.copy(
            note = TransactionFusionEngine.appendRefundedNote(tx.note),
            updatedAtEpochMs = nowEpochMs,
        )
    }
}
