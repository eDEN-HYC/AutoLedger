package com.autoledger.feature.reconcile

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
import com.autoledger.feature.reconcile.csv.StatementCsvParser
import com.autoledger.feature.reconcile.csv.StatementDialect
import com.autoledger.feature.reconcile.imap.EmailContentExtractor
import com.autoledger.feature.reconcile.ocr.OcrPositionedLine
import com.autoledger.feature.reconcile.ocr.OcrTextNormalizer
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.nio.charset.Charset
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReconcileModuleTest {

    @Test
    fun `parses WeChat official CSV with UTF-8 BOM and preamble metadata`() {
        val csv = """
            微信支付账单明细
            昵称：[测试用户]
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026-12-01 12:30:00,商户消费,瑞幸咖啡,拿铁咖啡,支出,¥19.90,招商银行(1234),支付成功,4200001001,M001,/
            2026-12-01 15:00:00,转入零钱通,零钱通,/,/,¥500.00,零钱,支付成功,4200001002,M002,/
            2026-12-02 10:00:00,商户消费,瑞幸咖啡,拿铁咖啡,收入,¥19.90,招商银行(1234),已全额退款,4200001003,M003,/
        """.trimIndent()
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + csv.toByteArray(Charsets.UTF_8)

        val output = StatementCsvParser.parse(utf8BomBytes, ZoneId.of("Asia/Shanghai")).getOrThrow()
        assertThat(output.dialect).isEqualTo(StatementDialect.WECHAT_CSV)
        assertThat(output.rows).hasSize(3)
        assertThat(output.rows[0].txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(output.rows[0].originalAmountRaw).isEqualTo("19.90")
        assertThat(output.rows[1].txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(output.rows[2].txType).isEqualTo(TransactionType.REFUND)
    }

    @Test
    fun `parses Alipay GB18030 CSV cleanly without garbled Chinese`() {
        val csv = """
            支付宝交易记录明细查询
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号
            2026-12-03 08:45:12,餐饮美食,盒马鲜生,早餐牛奶,支出,32.50,花呗,交易成功,202612030001
        """.trimIndent()
        val gbkBytes = csv.toByteArray(Charset.forName("GB18030"))

        val output = StatementCsvParser.parse(gbkBytes, ZoneId.of("Asia/Shanghai")).getOrThrow()
        assertThat(output.dialect).isEqualTo(StatementDialect.ALIPAY_CSV)
        assertThat(output.rows).hasSize(1)
        assertThat(output.rows[0].merchant).isEqualTo("盒马鲜生")
        assertThat(output.rows[0].accountRaw).isEqualTo("花呗")
    }

    @Test
    fun `Mastercard dual-currency CSV reconciles existing CMB pre-auth and updates final FX rate and fee`() = runTest {
        val store = FakeReconcileStore()
        val engine = TransactionFusionEngine(RuleEngine(), store)

        // 先收到 12月01日 招行预授权冻结短信
        val preAuthTime = 1_796_120_100_000L // 2026-12-01 18:15 UTC+8
        val preAuth = engine.ingest(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.SMS,
                sourceHash = "sms_cmb_preauth",
                sourceOrigin = "95555",
                capturedAtEpochMs = preAuthTime,
                rawBody = "【招商银行】您账户1234于12月01日18:15在GOOGLE*GOOGLE*ONE 01M  SINGAPORE     SGP预授权冻结SGD28.99（人民币149.59），请留意后续扣款通知。",
            )
        ) as FusionOutcome.Created
        assertThat(preAuth.transaction.status).isEqualTo(TransactionStatus.PENDING_AUTH)

        // 随后导入银行/万事达双币对账单 CSV（含最终清算本币金额与境外手续费）
        val mcCsv = """
            交易日期,商户名称,原币种,原币金额,入账币种,入账金额,境外手续费,卡尾号,参考号
            2026-12-02 17:55:00,GOOGLE*GOOGLE*ONE 01M,SGD,28.99,CNY,150.10,1.50,1234,REF99881
        """.trimIndent()
        val parsed = StatementCsvParser.parse(mcCsv.toByteArray(Charsets.UTF_8), ZoneId.of("Asia/Shanghai")).getOrThrow()
        val csvOutcome = engine.ingest(parsed.rows.first().toRawTransactionEvent())

        assertThat(csvOutcome).isInstanceOf(FusionOutcome.SettledPreAuth::class.java)
        val settled = (csvOutcome as FusionOutcome.SettledPreAuth).transaction
        assertThat(settled.id).isEqualTo(preAuth.transaction.id)
        assertThat(settled.status).isEqualTo(TransactionStatus.SETTLED)
        assertThat(settled.originalAmount.currencyCode).isEqualTo("SGD")
        assertThat(settled.originalAmount.minorUnits).isEqualTo(2899L)
        assertThat(settled.billingAmount?.minorUnits).isEqualTo(15010L)
        assertThat(settled.isBillingAmountEstimated).isFalse()
        assertThat(settled.foreignFeeMinor).isEqualTo(150L)
        assertThat(settled.exchangeRate).isEqualTo(BigDecimal("5.177647"))
    }

    @Test
    fun `extracts dual-currency row from HTML e-statement and reconstructs two-column OCR lines`() {
        val html = """
            <html><style>td{color:#333}</style><body>
            <table>
              <tr><td>12/01</td><td>GOOGLE*GOOGLE*ONE 01M</td><td>1234</td><td>SGD 28.99</td><td>CNY 149.59</td></tr>
            </table>
            </body></html>
        """.trimIndent()
        val clean = EmailContentExtractor.htmlToCleanText(html)
        val events = EmailContentExtractor.toRawEvents(
            messageId = "msg-1",
            sender = "ccsvc@cmbchina.com",
            subject = "招商银行信用卡电子账单",
            sentAtEpochMs = 1_796_200_000_000L,
            cleanedBody = clean,
        )
        assertThat(events).hasSize(1)
        assertThat(events.first().rawBody).contains("[STMT:EXPENSE]")
        assertThat(events.first().rawBody).contains("ORIG=SGD 28.99|BILL=CNY 149.59|ACC=CARD_1234")

        val ocr = OcrTextNormalizer.reconstructLines(
            listOf(
                OcrPositionedLine("付款方式", left = 40, top = 500, bottom = 540),
                OcrPositionedLine("招商银行借记卡(1234)", left = 420, top = 505, bottom = 542),
                OcrPositionedLine("支付成功", left = 200, top = 100, bottom = 150),
            )
        )
        assertThat(ocr).isEqualTo("支付成功\n付款方式 招商银行借记卡(1234)")
    }

    @Test
    fun `parses WeChat official XLSX directly and keeps refunded expense separate from refund income`() {
        val sharedStrings = """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>交易时间</t></si>
              <si><t>交易类型</t></si>
              <si><t>交易对方</t></si>
              <si><t>商品</t></si>
              <si><t>收/支</t></si>
              <si><t>金额(元)</t></si>
              <si><t>支付方式</t></si>
              <si><t>当前状态</t></si>
              <si><t>交易单号</t></si>
              <si><t>2026-12-09 12:20:00</t></si>
              <si><t>零钱充值</t></si>
              <si><t>招商银行(1234)</t></si>
              <si><t>/</t></si>
              <si><t>招商银行储蓄卡(1234)</t></si>
              <si><t>充值完成</t></si>
              <si><t>110261209100028311776087313522</t></si>
              <si><t>2026-10-19 11:05:14</t></si>
              <si><t>商户消费</t></si>
              <si><t>拼多多</t></si>
              <si><t>支出</t></si>
              <si><t>零钱</t></si>
              <si><t>已全额退款</t></si>
              <si><t>4500000535202610197591012295</t></si>
              <si><t>2026-10-19 11:11:54</t></si>
              <si><t>拼多多平台商户-退款</t></si>
              <si><t>拼多多平台商户</t></si>
              <si><t>收入</t></si>
              <si><t>50301508772026101945528452391</t></si>
            </sst>
        """.trimIndent()
        val sheet1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c>
                  <c r="D1" t="s"><v>3</v></c><c r="E1" t="s"><v>4</v></c><c r="F1" t="s"><v>5</v></c>
                  <c r="G1" t="s"><v>6</v></c><c r="H1" t="s"><v>7</v></c><c r="I1" t="s"><v>8</v></c>
                </row>
                <row r="2">
                  <c r="A2" s="1"><v>46365.51388888889</v></c><c r="B2" t="s"><v>10</v></c><c r="C2" t="s"><v>11</v></c>
                  <c r="D2" t="s"><v>12</v></c><c r="E2" t="s"><v>12</v></c><c r="F2"><v>500</v></c>
                  <c r="G2" t="s"><v>13</v></c><c r="H2" t="s"><v>14</v></c><c r="I2" t="s"><v>15</v></c>
                </row>
                <row r="3">
                  <c r="A3" t="s"><v>16</v></c><c r="B3" t="s"><v>17</v></c><c r="C3" t="s"><v>18</v></c>
                  <c r="D3" t="s"><v>12</v></c><c r="E3" t="s"><v>19</v></c><c r="F3"><v>209.53</v></c>
                  <c r="G3" t="s"><v>20</v></c><c r="H3" t="s"><v>21</v></c><c r="I3" t="s"><v>22</v></c>
                </row>
                <row r="4">
                  <c r="A4" t="s"><v>23</v></c><c r="B4" t="s"><v>24</v></c><c r="C4" t="s"><v>25</v></c>
                  <c r="D4" t="s"><v>25</v></c><c r="E4" t="s"><v>26</v></c><c r="F4"><v>209.53</v></c>
                  <c r="G4" t="s"><v>20</v></c><c r="H4" t="s"><v>21</v></c><c r="I4" t="s"><v>27</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zos.write(sharedStrings.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(sheet1.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val output = StatementCsvParser.parse(baos.toByteArray(), ZoneId.of("Asia/Shanghai")).getOrThrow()
        assertThat(output.dialect).isEqualTo(StatementDialect.WECHAT_CSV)
        assertThat(output.rows).hasSize(3)
        // 按时间正序：10-19 原支出(EXPENSE) -> 10-19 退款(REFUND) -> 12-09 零钱充值(TRANSFER)
        assertThat(output.rows[0].txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(output.rows[0].originalAmountRaw).isEqualTo("209.53")
        assertThat(output.rows[1].txType).isEqualTo(TransactionType.REFUND)
        assertThat(output.rows[1].originalAmountRaw).isEqualTo("209.53")
        assertThat(output.rows[2].txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(output.rows[2].merchant).isEqualTo("零钱充值-招商银行(1234)")
        assertThat(output.rows[2].originalAmountRaw).isEqualTo("500")
    }

    @Test
    fun `Alipay CSV treats third-party merchant recharge like Campus Service as EXPENSE while keeping own wallet recharge as TRANSFER`() {
        val csv = """
            支付宝交易记录明细查询
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号
            2026-12-09 20:15:00,生活服务,校园生活服务,账户余额充值,支出,50.00,余额宝,交易成功,202612090001
            2026-12-09 20:20:00,生活服务,中国移动,话费充值50元,支出,50.00,花呗,交易成功,202612090002
            2026-12-09 20:25:00,转账,支付宝,充值-普通充值,不计收支,200.00,招商银行(1234),交易成功,202612090003
            2026-12-09 20:30:00,理财,余额宝,余额宝-自动转入,不计收支,100.00,余额,交易成功,202612090004
        """.trimIndent()

        val output = StatementCsvParser.parse(csv.toByteArray(Charsets.UTF_8), ZoneId.of("Asia/Shanghai")).getOrThrow()
        assertThat(output.dialect).isEqualTo(StatementDialect.ALIPAY_CSV)
        assertThat(output.rows).hasSize(4)
        assertThat(output.rows[0].merchant).isEqualTo("校园生活服务")
        assertThat(output.rows[0].txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(output.rows[1].merchant).isEqualTo("中国移动")
        assertThat(output.rows[1].txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(output.rows[2].txType).isEqualTo(TransactionType.TRANSFER)
        assertThat(output.rows[3].txType).isEqualTo(TransactionType.TRANSFER)
    }

    @Test
    fun `Alipay notification for merchant recharge is parsed as EXPENSE and Campus Service classifies to life`() = runTest {
        val engine = RuleEngine()
        val res = engine.evaluate(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "alipay_merchant_recharge_notif_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = 1_796_200_000_000L,
                rawTitle = "支付宝交易提醒",
                rawBody = "你已成功向校园生活服务付款30.00元（校园水费充值）",
            )
        )
        assertThat(res).isInstanceOf(com.autoledger.core.rules.model.ParseResult.Matched::class.java)
        val parsed = (res as com.autoledger.core.rules.model.ParseResult.Matched).parsed
        assertThat(parsed.txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(parsed.merchantName).isEqualTo("校园生活服务")
        assertThat(parsed.originalAmount.minorUnits).isEqualTo(3000L)

        val classified = com.autoledger.core.rules.engine.MerchantCategoryClassifier.classify(
            txType = parsed.txType,
            merchantName = parsed.merchantName,
            itemDescription = "账户余额充值",
        )
        assertThat(classified.categoryId).isEqualTo("life")
    }

    @Test
    fun `Alipay auto-deduct notification with points marketing tail parses merchant and amount accurately`() = runTest {
        val engine = RuleEngine()
        val res = engine.evaluate(
            RawTransactionEvent(
                sourceChannel = CaptureChannel.NOTIFICATION,
                sourceHash = "alipay_auto_deduct_food_1",
                sourceOrigin = "com.eg.android.AlipayGphone",
                capturedAtEpochMs = 1_796_200_500_000L,
                rawTitle = "交易提醒",
                rawBody = "你在示例食品有限责任公司有一笔1.98元的免密/自动扣款支付，点击领取4个支付宝积分。",
            )
        )
        assertThat(res).isInstanceOf(com.autoledger.core.rules.model.ParseResult.Matched::class.java)
        val parsed = (res as com.autoledger.core.rules.model.ParseResult.Matched).parsed
        assertThat(parsed.ruleId).isEqualTo("alipay_notif_auto_deduct_expense")
        assertThat(parsed.txType).isEqualTo(TransactionType.EXPENSE)
        assertThat(parsed.merchantName).isEqualTo("示例食品有限责任公司")
        assertThat(parsed.originalAmount.minorUnits).isEqualTo(198L)
        assertThat(parsed.accountIdentifier).isEqualTo("ALIPAY")

        val classified = com.autoledger.core.rules.engine.MerchantCategoryClassifier.classify(
            txType = parsed.txType,
            merchantName = parsed.merchantName,
        )
        assertThat(classified.categoryId).isEqualTo("food")
    }
}

private class FakeReconcileStore : FusionTransactionStore {
    val txs = mutableMapOf<String, Transaction>()
    val hashes = mutableSetOf<String>()

    override suspend fun existsBySourceHash(sourceHash: String): Boolean = sourceHash in hashes

    override suspend fun findDedupCandidates(
        txType: TransactionType,
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        targetEpochMs: Long,
    ): List<Transaction> = txs.values.filter {
        it.txType == txType &&
            it.originalAmount.currencyCode == originalCurrency &&
            it.originalAmount.minorUnits == originalAmountMinor &&
            it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
    }

    override suspend fun findPendingAuthCandidates(
        accountIdentifier: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = txs.values.filter {
        it.status == TransactionStatus.PENDING_AUTH &&
            (accountIdentifier == null || it.accountIdentifier == accountIdentifier) &&
            it.occurredAtEpochMs in windowStartEpochMs..windowEndEpochMs
    }

    override suspend fun findRecentExpensesForRefundLink(
        originalCurrency: String,
        originalAmountMinor: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<Transaction> = emptyList()

    override suspend fun saveNewTransaction(transaction: Transaction, sourceEvent: SourceEventRecord) {
        txs[transaction.id] = transaction
        hashes += sourceEvent.sourceHash
    }

    override suspend fun updateMergedTransaction(transaction: Transaction, sourceEvent: SourceEventRecord) {
        txs[transaction.id] = transaction
        hashes += sourceEvent.sourceHash
    }

    override suspend fun recordSkippedEvent(log: SkippedEventLog) = Unit
}
