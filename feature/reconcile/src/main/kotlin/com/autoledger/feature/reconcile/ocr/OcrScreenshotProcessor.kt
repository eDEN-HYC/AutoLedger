package com.autoledger.feature.reconcile.ocr

import android.content.Context
import android.net.Uri
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrImportResult(
    val reconstructedText: String,
    val inferredOrigin: String,
    val outcome: FusionOutcome,
)

/**
 * 离线截图分享 OCR 处理器（基于 Google ML Kit 中文/英文端侧模型，100% 离线，不上传任何图片）：
 * 接收系统「分享 -> AutoLedger」传入的支付/账单截图 Uri，重建双栏排版文本后复用统一融合去重引擎。
 */
@Singleton
class OcrScreenshotProcessor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fusionEngine: TransactionFusionEngine,
) {

    suspend fun processSharedImage(imageUri: Uri): Result<OcrImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val image = InputImage.fromFilePath(context, imageUri)
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val visionText: Text = try {
                suspendCancellableCoroutine { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { result -> cont.resume(result) }
                        .addOnFailureListener { err -> cont.resumeWithException(err) }
                }
            } finally {
                recognizer.close()
            }

            val positionedLines = visionText.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    OcrPositionedLine(
                        text = line.text,
                        left = box.left,
                        top = box.top,
                        bottom = box.bottom,
                    )
                }
            }

            val reconstructed = OcrTextNormalizer.reconstructLines(positionedLines)
                .ifBlank { visionText.text }
            val origin = OcrTextNormalizer.inferSourceOrigin(reconstructed)
            val now = System.currentTimeMillis()
            val normalizedKey = reconstructed.trim().replace(Regex("\\s+"), " ").lowercase()
            val sourceHash = sha256("OCR|$origin|$normalizedKey")

            val event = RawTransactionEvent(
                sourceChannel = CaptureChannel.OCR_SCREENSHOT,
                sourceHash = sourceHash,
                sourceOrigin = origin,
                capturedAtEpochMs = now,
                rawTitle = "离线截图识别",
                rawBody = reconstructed,
            )

            val outcome = fusionEngine.ingest(event)
            OcrImportResult(
                reconstructedText = reconstructed,
                inferredOrigin = origin,
                outcome = outcome,
            )
        }
    }

    private fun sha256(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
