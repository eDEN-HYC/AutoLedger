package com.autoledger.feature.capture

import com.autoledger.feature.capture.accessibility.OcrBoxLine
import com.autoledger.feature.capture.accessibility.PaymentNodeExtractor
import com.autoledger.feature.capture.accessibility.ScreenNodeSnapshot
import com.autoledger.feature.capture.notification.NotificationCaptureSource
import com.autoledger.feature.capture.notification.NotificationWalletTransferGuard
import com.autoledger.feature.capture.sms.FinancialSmsPreFilter
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CaptureExtractorTest {

    @Test
    fun `extracts WeChat payment success screen with split currency symbol and ignores discount`() {
        val nodes = listOf(
            ScreenNodeSnapshot("支付成功"),
            ScreenNodeSnapshot("麦当劳(中关村店)"),
            ScreenNodeSnapshot("¥"),
            ScreenNodeSnapshot("42.50"),
            ScreenNodeSnapshot("已优惠¥5.00"),
            ScreenNodeSnapshot("支付方式"),
            ScreenNodeSnapshot("招商银行借记卡(4681)"),
            ScreenNodeSnapshot("完成"),
        )

        val extracted = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, nodes)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.merchant).isEqualTo("麦当劳(中关村店)")
        assertThat(extracted.amountWithCurrency).isEqualTo("¥42.50")
        assertThat(extracted.paymentMethod).isEqualTo("招商银行借记卡(4681)")
        assertThat(extracted.toCanonicalRuleText()).contains("实付：¥42.50")
    }

    @Test
    fun `extracts WeChat MMWebViewUI bill detail screen with leading minus amount`() {
        val nodes = listOf(
            ScreenNodeSnapshot("账单详情"),
            ScreenNodeSnapshot("星巴克咖啡"),
            ScreenNodeSnapshot("-38.00"),
            ScreenNodeSnapshot("当前状态"),
            ScreenNodeSnapshot("支付成功"),
            ScreenNodeSnapshot("支付方式"),
            ScreenNodeSnapshot("零钱"),
        )

        val extracted = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, nodes)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.merchant).isEqualTo("星巴克咖啡")
        assertThat(extracted.amountWithCurrency).isEqualTo("¥38.00")
        assertThat(extracted.paymentMethod).isEqualTo("零钱")
    }

    @Test
    fun `extracts Alipay payment success screen with Huabei payment method`() {
        val nodes = listOf(
            ScreenNodeSnapshot("付款成功"),
            ScreenNodeSnapshot("收款方"),
            ScreenNodeSnapshot("盒马鲜生"),
            ScreenNodeSnapshot("¥89.90"),
            ScreenNodeSnapshot("立减¥3.00"),
            ScreenNodeSnapshot("付款方式"),
            ScreenNodeSnapshot("花呗"),
            ScreenNodeSnapshot("完成"),
        )

        val extracted = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_ALIPAY, nodes)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.merchant).isEqualTo("盒马鲜生")
        assertThat(extracted.amountWithCurrency).isEqualTo("¥89.90")
        assertThat(extracted.paymentMethod).isEqualTo("花呗")
    }

    @Test
    fun `SMS pre-filter allows CMB bank SMS and rejects OTP-only SMS`() {
        val cmbSms = "【招商银行】您账户4681于12月01日18:15在GOOGLE*GOOGLE*ONE 01M预授权冻结SGD28.99（人民币149.59）"
        assertThat(FinancialSmsPreFilter.isCandidate("95555", cmbSms)).isTrue()

        val otpSms = "【招商银行】您正在登录手机银行，验证码391042，请勿泄露。"
        assertThat(FinancialSmsPreFilter.isCandidate("95555", otpSms)).isFalse()

        val limitSms = "【招商银行】尊敬的客户，已将您开立的尾号4681账户的非柜面渠道支出限额设置为日限额5000.00元，年限额200000.00元（折合人民币金额），该限额是指在非柜台渠道发起各类出金交易（包括但不限于转账汇款、境外汇款、快捷支付、POS消费、ATM取款等）的统一限额。"
        assertThat(FinancialSmsPreFilter.isCandidate("95555", limitSms)).isFalse()
    }

    @Test
    fun `extracts WeChat MMWebViewUI double-column OCR bill detail with real timestamp and orderId`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val ocrLines = listOf(
            OcrBoxLine("全部账单", left = 900, top = 80, bottom = 130),
            OcrBoxLine("麦当劳中国", left = 420, top = 360, bottom = 420),
            OcrBoxLine("-42.50", left = 400, top = 460, bottom = 540),
            OcrBoxLine("当前状态", left = 80, top = 660, bottom = 710),
            OcrBoxLine("支付成功", left = 360, top = 664, bottom = 712),
            OcrBoxLine("商品", left = 80, top = 740, bottom = 790),
            OcrBoxLine("麦辣鸡腿堡套餐", left = 360, top = 742, bottom = 792),
            OcrBoxLine("商户全称", left = 80, top = 820, bottom = 870),
            OcrBoxLine("金拱门(中国)有限公司", left = 360, top = 822, bottom = 872),
            OcrBoxLine("支付时间", left = 80, top = 900, bottom = 950),
            OcrBoxLine("2026年12月9日 19:20:30", left = 360, top = 902, bottom = 952),
            OcrBoxLine("支付方式", left = 80, top = 980, bottom = 1030),
            OcrBoxLine("招商银行储蓄卡(4681)", left = 360, top = 982, bottom = 1032),
            OcrBoxLine("交易单号", left = 80, top = 1060, bottom = 1110),
            OcrBoxLine("4200002488202612091234567890", left = 360, top = 1062, bottom = 1112),
        )

        val snapshots = PaymentNodeExtractor.buildSnapshotsFromOcr(ocrLines)
        val extracted = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, snapshots, zone)

        assertThat(extracted).isNotNull()
        assertThat(extracted!!.merchant).isEqualTo("麦当劳中国")
        assertThat(extracted.amountWithCurrency).isEqualTo("¥42.50")
        assertThat(extracted.paymentMethod).isEqualTo("招商银行储蓄卡(4681)")
        assertThat(extracted.itemDescription).isEqualTo("麦辣鸡腿堡套餐")
        assertThat(extracted.orderId).isEqualTo("4200002488202612091234567890")
        assertThat(extracted.isRefund).isFalse()
        assertThat(extracted.isIncome).isFalse()
        val expectedEpoch = LocalDateTime.of(2026, 12, 9, 19, 20, 30).atZone(zone).toInstant().toEpochMilli()
        assertThat(extracted.occurredAtEpochMs).isEqualTo(expectedEpoch)
    }

    @Test
    fun `extracts WeChat refund and income bill details and rejects monthly bill list screen`() {
        val refundNodes = listOf(
            ScreenNodeSnapshot("全部账单"),
            ScreenNodeSnapshot("星巴克咖啡"),
            ScreenNodeSnapshot("+38.00"),
            ScreenNodeSnapshot("当前状态 已全额退款"),
            ScreenNodeSnapshot("退款方式 退回零钱"),
        )
        val refund = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, refundNodes)
        assertThat(refund).isNotNull()
        assertThat(refund!!.isRefund).isTrue()
        assertThat(refund.isIncome).isFalse()
        assertThat(refund.amountWithCurrency).isEqualTo("¥38.00")

        val incomeNodes = listOf(
            ScreenNodeSnapshot("全部账单"),
            ScreenNodeSnapshot("转账-来自张三"),
            ScreenNodeSnapshot("+88.00"),
            ScreenNodeSnapshot("当前状态 已存入零钱"),
        )
        val income = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, incomeNodes)
        assertThat(income).isNotNull()
        assertThat(income!!.isIncome).isTrue()
        assertThat(income.isRefund).isFalse()
        assertThat(income.toCanonicalRuleText()).startsWith("收款成功")

        val listNodes = listOf(
            ScreenNodeSnapshot("账单"),
            ScreenNodeSnapshot("全部交易类型"),
            ScreenNodeSnapshot("2026年12月"),
            ScreenNodeSnapshot("支出 ¥1,234.56 收入 ¥500.00"),
            ScreenNodeSnapshot("收支统计"),
            ScreenNodeSnapshot("美团外卖"),
            ScreenNodeSnapshot("-25.00"),
        )
        assertThat(PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, listNodes)).isNull()
    }

    @Test
    fun `OCR fallback whitelist allows WeChat MMWebViewUI and blocks chat screens`() {
        assertThat(
            PaymentNodeExtractor.isOcrFallbackAllowed(
                PaymentNodeExtractor.PKG_WECHAT,
                "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            )
        ).isTrue()
        assertThat(
            PaymentNodeExtractor.isOcrFallbackAllowed(
                PaymentNodeExtractor.PKG_WECHAT,
                "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI",
            )
        ).isTrue()
        assertThat(
            PaymentNodeExtractor.isOcrFallbackAllowed(
                PaymentNodeExtractor.PKG_WECHAT,
                "com.tencent.mm.framework.app.UIPageFragmentActivity",
            )
        ).isTrue()
        assertThat(
            PaymentNodeExtractor.isOcrFallbackAllowed(
                PaymentNodeExtractor.PKG_WECHAT,
                "com.tencent.mm.ui.LauncherUI",
            )
        ).isFalse()
        assertThat(
            PaymentNodeExtractor.isOcrFallbackAllowed(
                PaymentNodeExtractor.PKG_WECHAT,
                "com.tencent.mm.ui.chatting.ChattingUI",
            )
        ).isFalse()
    }

    @Test
    fun `detects WeChat wallet recharge and withdraw as TRANSFER and ignores loading placeholder`() {
        assertThat(
            PaymentNodeExtractor.isLoadingPlaceholder(
                listOf(ScreenNodeSnapshot("X"), ScreenNodeSnapshot("加載中"))
            )
        ).isTrue()
        assertThat(
            PaymentNodeExtractor.isLoadingPlaceholder(
                listOf(ScreenNodeSnapshot("X"), ScreenNodeSnapshot("加截中"))
            )
        ).isTrue()

        val rechargeNodes = listOf(
            ScreenNodeSnapshot("全部账单"),
            ScreenNodeSnapshot("零钱充值"),
            ScreenNodeSnapshot("500.00"),
            ScreenNodeSnapshot("当前状态 充值完成"),
            ScreenNodeSnapshot("支付方式 招商银行储蓄卡(4681)"),
            ScreenNodeSnapshot("交易单号 110261209100028311776087313522"),
        )
        val recharge = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, rechargeNodes)
        assertThat(recharge).isNotNull()
        assertThat(recharge!!.isTransfer).isTrue()
        assertThat(recharge.isIncome).isFalse()
        assertThat(recharge.amountWithCurrency).isEqualTo("¥500.00")
        assertThat(recharge.toCanonicalRuleText()).startsWith("内部转账")

        val withdrawNodes = listOf(
            ScreenNodeSnapshot("全部账单"),
            ScreenNodeSnapshot("零钱提现"),
            ScreenNodeSnapshot("-800.80"),
            ScreenNodeSnapshot("当前状态 提现已到账"),
            ScreenNodeSnapshot("提现银行 招商银行储蓄卡(4681)"),
            ScreenNodeSnapshot("服务费 ¥0.80"),
        )
        val withdraw = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, withdrawNodes)
        assertThat(withdraw).isNotNull()
        assertThat(withdraw!!.isTransfer).isTrue()
        assertThat(withdraw.amountWithCurrency).isEqualTo("¥800.80")
        assertThat(withdraw.paymentMethod).isEqualTo("招商银行储蓄卡(4681)")

        // 原支出订单状态为「已全额退款」但金额带负号 -> 保持为 EXPENSE，不误判为退款入账
        val refundedOriginalExpense = listOf(
            ScreenNodeSnapshot("全部账单"),
            ScreenNodeSnapshot("拼多多"),
            ScreenNodeSnapshot("-19.90"),
            ScreenNodeSnapshot("当前状态 已全额退款"),
            ScreenNodeSnapshot("支付方式 零钱"),
        )
        val orig = PaymentNodeExtractor.extract(PaymentNodeExtractor.PKG_WECHAT, refundedOriginalExpense)
        assertThat(orig).isNotNull()
        assertThat(orig!!.isRefund).isFalse()
        assertThat(orig.isTransfer).isFalse()
        assertThat(orig.isIncome).isFalse()
    }

    @Test
    fun `notification monitor defaults to WeChat and Alipay only and suppresses bank credit after wallet withdraw`() {
        assertThat(NotificationCaptureSource.DEFAULT_MONITORED_PACKAGES).containsExactly(
            "com.tencent.mm",
            "com.eg.android.AlipayGphone",
        )

        NotificationWalletTransferGuard.resetForTest()
        val t0 = 1_765_284_996_199L
        assertThat(
            NotificationWalletTransferGuard.recordIfWalletTransferSignal(
                packageName = "com.tencent.mm",
                title = "微信支付",
                body = "零钱提现发起",
                epochMs = t0,
            )
        ).isTrue()

        // 3ms 后招行 App 推送「收款人民币1.00」-> 必须抑制，防止记为收入
        assertThat(
            NotificationWalletTransferGuard.shouldSuppressBankCreditNotification(
                packageName = "cmb.pb",
                title = "招商银行",
                body = "您账户4681于12月09日20:56收款人民币1.00",
                epochMs = t0 + 3L,
            )
        ).isTrue()

        // 普通消费扣款通知不被误抑制
        assertThat(
            NotificationWalletTransferGuard.shouldSuppressBankCreditNotification(
                packageName = "cmb.pb",
                title = "招商银行",
                body = "您账户4681于12月09日20:56消费人民币18.00",
                epochMs = t0 + 10_000L,
            )
        ).isFalse()

        // 超过 90 秒窗口后不再抑制
        assertThat(
            NotificationWalletTransferGuard.shouldSuppressBankCreditNotification(
                packageName = "cmb.pb",
                title = "招商银行",
                body = "您账户4681于12月09日21:00收款人民币500.00",
                epochMs = t0 + 120_000L,
            )
        ).isFalse()
    }
}
