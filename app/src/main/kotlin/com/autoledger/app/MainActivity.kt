package com.autoledger.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.feature.reconcile.ocr.OcrScreenshotProcessor
import com.autoledger.feature.ui.AutoLedgerAppRoot
import com.autoledger.feature.ui.onboarding.OnboardingRepository
import com.autoledger.feature.ui.overlay.QuickConfirmNotifier
import com.autoledger.feature.ui.theme.AppearanceRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var quickConfirmNotifier: QuickConfirmNotifier
    @Inject lateinit var appearanceRepository: AppearanceRepository
    @Inject lateinit var onboardingRepository: OnboardingRepository
    @Inject lateinit var ocrScreenshotProcessor: OcrScreenshotProcessor

    private var ocrFeedbackMessage by mutableStateOf<String?>(null)
    private var pendingOpenTxId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        handleIncomingNavigationIntent(intent)
        handleIncomingShareIntent(intent)

        setContent {
            AutoLedgerAppRoot(
                quickConfirmNotifier = quickConfirmNotifier,
                appearanceRepository = appearanceRepository,
                onboardingRepository = onboardingRepository,
                ocrBannerMessage = ocrFeedbackMessage,
                onDismissOcrBanner = { ocrFeedbackMessage = null },
                pendingOpenTxId = pendingOpenTxId,
                onConsumedOpenTx = { pendingOpenTxId = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingNavigationIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingNavigationIntent(intent: Intent?) {
        val txId = intent?.getStringExtra(QuickConfirmNotifier.EXTRA_OPEN_LEDGER_TX_ID)
        if (!txId.isNullOrBlank()) {
            pendingOpenTxId = txId
            intent.removeExtra(QuickConfirmNotifier.EXTRA_OPEN_LEDGER_TX_ID)
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("image/") != true) return

        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri == null) return

        ocrFeedbackMessage = "正在离线识别分享的支付截图…"
        lifecycleScope.launch {
            val result = ocrScreenshotProcessor.processSharedImage(uri)
            ocrFeedbackMessage = result.fold(
                onSuccess = { r ->
                    when (val o = r.outcome) {
                        is FusionOutcome.Created -> "截图 OCR 记账成功：${o.transaction.merchantName} ${o.transaction.originalAmount.toPlainString()}"
                        is FusionOutcome.Merged -> "截图 OCR 已合并至已有交易：${o.transaction.merchantName}"
                        is FusionOutcome.SettledPreAuth -> "截图 OCR 已核销预授权：${o.transaction.merchantName}"
                        is FusionOutcome.DuplicateIgnored -> "该截图已记账，自动幂等跳过"
                        is FusionOutcome.Skipped -> "截图未命中交易规则（${o.reason}），可在「规则调试」查看脱敏日志"
                    }
                },
                onFailure = { err -> "离线 OCR 失败：${err.message}" },
            )
        }
    }
}
