package com.autoledger.feature.capture.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.autoledger.core.database.dao.SkippedEventDao
import com.autoledger.core.database.entity.SkippedEventEntity
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.CaptureSourceStatus
import com.autoledger.core.model.RawTransactionEvent
import com.autoledger.core.model.TransactionCaptureSource
import com.autoledger.core.rules.parser.TextDesensitizer
import com.autoledger.feature.capture.pipeline.CaptureEventBus
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import com.autoledger.feature.capture.pipeline.SourceHashGenerator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 无障碍读屏采集源控制器（可插拔 TransactionCaptureSource 实现）。
 */
@Singleton
class AccessibilityCaptureSource @Inject constructor(
    private val eventBus: CaptureEventBus,
) : TransactionCaptureSource {

    override val sourceId: String = "accessibility_wechat_alipay"
    override val channel: CaptureChannel = CaptureChannel.ACCESSIBILITY

    private val _status = MutableStateFlow(CaptureSourceStatus(isEnabledByUser = true))
    override val status: StateFlow<CaptureSourceStatus> = _status.asStateFlow()

    override val events: Flow<RawTransactionEvent> =
        eventBus.rawEvents.filter { it.sourceChannel == CaptureChannel.ACCESSIBILITY }

    override suspend fun start() {
        _status.update { it.copy(isEnabledByUser = true) }
    }

    override suspend fun stop() {
        _status.update { it.copy(isEnabledByUser = false) }
    }

    internal fun onServiceConnectedChanged(connected: Boolean) {
        _status.update {
            it.copy(
                isPermissionGranted = connected,
                isRunning = connected && it.isEnabledByUser,
                diagnosticMessage = if (connected) "微信/支付宝只读无障碍 + 端侧 OCR 兜底运行中" else "无障碍服务未开启",
            )
        }
    }

    internal fun onEventDispatched(epochMs: Long) {
        _status.update { it.copy(lastEventEpochMs = epochMs) }
    }
}

/**
 * 通道 2：微信/支付宝支付成功页、支付弹窗与账单详情页只读无障碍服务。
 *
 * 稳定性与捕获率增强：
 * 1. 优先通过无障碍节点树零开销提取（同时扫描 rootInActiveWindow 与去重后的交互浮层窗口）。
 * 2. 针对微信 8.0.52+ MMWebViewUI / 支付页屏蔽无障碍节点树（rootChildren=0）的场景，
 *    在 Android 11+ (API 30+) 自动启用受严格隐私白名单保护的端侧内存截屏 OCR 兜底
 *    （仅限账单/支付 Activity，绝不截屏聊天与朋友圈，Bitmap 识别后立即回收不落盘不联网）。
 * 3. 严格只读（绝不执行 performAction / dispatchGesture），全链路异常隔离防止系统熔断。
 * 4. 提取账单详情真实「支付时间」与「交易单号」生成确定性指纹，防止重复查看历史账单产生重复记录。
 */
@AndroidEntryPoint
class PaymentScreenAccessibilityService : AccessibilityService() {

    @Inject lateinit var eventBus: CaptureEventBus
    @Inject lateinit var coordinator: CapturePipelineCoordinator
    @Inject lateinit var captureSource: AccessibilityCaptureSource
    @Inject lateinit var skippedEventDao: SkippedEventDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var debounceJob: Job? = null
    private var ocrRetryJob: Job? = null

    private val recentHashes = LinkedHashMap<String, Long>(64, 0.75f, true)
    private val lastActivityClassByPkg = ConcurrentHashMap<String, String>()
    private val isOcrInFlight = AtomicBoolean(false)

    @Volatile private var lastDiagLogEpochMs: Long = 0L
    @Volatile private var lastOcrEpochMs: Long = 0L
    @Volatile private var lastOcrWasLoading: Boolean = false
    @Volatile private var ocrRecognizer: TextRecognizer? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        coordinator.startIfNeeded()
        captureSource.onServiceConnectedChanged(true)
        Log.i(TAG, "onServiceConnected: PaymentScreenAccessibilityService bound (sdk=${Build.VERSION.SDK_INT})")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!captureSource.status.value.isEnabledByUser) return

        val pkg = event.packageName?.toString() ?: return
        if (pkg != PaymentNodeExtractor.PKG_WECHAT && pkg != PaymentNodeExtractor.PKG_ALIPAY) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        val eventClass = event.className?.toString().orEmpty()
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isLikelyActivityOrDialogClass(eventClass)) {
            lastActivityClassByPkg[pkg] = eventClass
            // 进入新页面（如从账单列表点进新账单详情）立即清零冷却并取消旧重试，防止错过新页
            lastOcrEpochMs = 0L
            lastOcrWasLoading = false
            ocrRetryJob?.cancel()
        }

        val effectiveClass = resolveEffectiveClass(pkg, eventClass)
        val isWindowChange = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val delayMs = if (isWindowChange) 120L else DEBOUNCE_MS
        debounceJob?.cancel()
        debounceJob = serviceScope.launch {
            delay(delayMs)
            runCatching { inspectTargetWindows(pkg, effectiveClass, isWindowChange) }
                .onFailure { err -> Log.w(TAG, "inspectTargetWindows failed: ${err.message}") }
        }
    }

    private fun inspectTargetWindows(
        expectedPackage: String,
        effectiveClass: String,
        isWindowChange: Boolean,
    ) {
        val candidateRoots = mutableListOf<Pair<String, AccessibilityNodeInfo>>()
        val seenWindowIds = HashSet<Int>()

        // 1. 优先加入 rootInActiveWindow（当前焦点主窗口）
        val active = rootInActiveWindow
        if (active != null) {
            val aPkg = active.packageName?.toString() ?: expectedPackage
            if (aPkg == PaymentNodeExtractor.PKG_WECHAT || aPkg == PaymentNodeExtractor.PKG_ALIPAY) {
                candidateRoots += (aPkg to active)
                seenWindowIds += active.windowId
            } else {
                recycleSafely(active)
            }
        }

        // 2. 同步从交互窗口列表补充浮层/弹窗窗口（按 windowId 去重，避免重复扫描同一窗口）
        runCatching {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (win in allWindows) {
                    if (win.id in seenWindowIds) continue
                    val root = win.root ?: continue
                    val wPkg = root.packageName?.toString()
                    if (wPkg == PaymentNodeExtractor.PKG_WECHAT || wPkg == PaymentNodeExtractor.PKG_ALIPAY) {
                        seenWindowIds += win.id
                        candidateRoots += (wPkg to root)
                    } else {
                        recycleSafely(root)
                    }
                }
            }
        }

        if (candidateRoots.isEmpty()) return

        var totalNodes = 0
        var maxRootChildren = 0
        val previewTexts = mutableListOf<String>()
        var extractedHit = false

        try {
            for ((pkg, root) in candidateRoots) {
                maxRootChildren = maxOf(maxRootChildren, root.childCount)
                val snapshots = ArrayList<ScreenNodeSnapshot>(80)
                collectNodeSnapshots(root, depth = 0, out = snapshots)
                totalNodes += snapshots.size
                if (previewTexts.size < 12) {
                    previewTexts += snapshots.map { it.displayText }.filter { it.isNotBlank() }.take(12 - previewTexts.size)
                }
                if (snapshots.isEmpty()) continue

                val extracted = PaymentNodeExtractor.extract(pkg, snapshots)
                if (extracted != null) {
                    Log.i(
                        TAG,
                        "EXTRACTED pkg=$pkg cls=$effectiveClass merchant=${extracted.merchant} amt=${extracted.amountWithCurrency} method=${extracted.paymentMethod} time=${extracted.occurredAtEpochMs} order=${extracted.orderId}"
                    )
                    emitExtracted(pkg, extracted, viaOcrFallback = false)
                    extractedHit = true
                    return
                } else if (PaymentNodeExtractor.looksPaymentRelated(snapshots)) {
                    Log.i(TAG, "UNEXTRACTED_PAYMENT pkg=$pkg cls=$effectiveClass nodes=${snapshots.size} sample=${previewTexts.joinToString(" | ")}")
                    logUnmatchedPaymentScreen(pkg, snapshots, reason = "A11Y_PAYMENT_SCREEN_UNEXTRACTED")
                }
            }
            Log.i(TAG, "SCAN pkg=$expectedPackage cls=$effectiveClass roots=${candidateRoots.size} rootChildren=$maxRootChildren nodes=$totalNodes preview=${previewTexts.joinToString(" | ")}")
        } finally {
            candidateRoots.forEach { (_, root) -> recycleSafely(root) }
        }

        // 3. 节点树被目标 App / 系统清空或仅有空壳（如微信 8.0.74 MMWebViewUI 返回 rootChildren=0）时，
        //    在隐私白名单页面上启用 Android 11+ 端侧内存截屏 OCR 兜底
        if (!extractedHit &&
            totalNodes <= OCR_FALLBACK_MAX_NODES &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            PaymentNodeExtractor.isOcrFallbackAllowed(expectedPackage, effectiveClass)
        ) {
            val bypass = isWindowChange || lastOcrWasLoading
            val initialDelay = when {
                isWindowChange -> 420L
                lastOcrWasLoading -> 260L
                else -> 0L
            }
            triggerOcrFallback(
                pkg = expectedPackage,
                effectiveClass = effectiveClass,
                initialDelayMs = initialDelay,
                remainingRetries = OCR_MAX_LOADING_RETRIES,
                bypassCooldown = bypass,
            )
        }
    }

    private fun triggerOcrFallback(
        pkg: String,
        effectiveClass: String,
        initialDelayMs: Long,
        remainingRetries: Int,
        bypassCooldown: Boolean,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = System.currentTimeMillis()
        if (!bypassCooldown && now - lastOcrEpochMs < OCR_COOLDOWN_MS) return
        if (!isOcrInFlight.compareAndSet(false, true)) return

        serviceScope.launch {
            var nextRetryDelayMs: Long? = null
            try {
                if (initialDelayMs > 0L) {
                    delay(initialDelayMs)
                }
                // 二次校验当前焦点窗口仍属于目标包名，避免用户切走后误截其他应用
                val activePkg = rootInActiveWindow?.let { root ->
                    val p = root.packageName?.toString()
                    recycleSafely(root)
                    p
                }
                if (activePkg != null && activePkg != pkg) {
                    Log.i(TAG, "OCR_ABORTED focus changed activePkg=$activePkg expected=$pkg")
                    return@launch
                }

                Log.i(TAG, "OCR_START pkg=$pkg cls=$effectiveClass retriesLeft=$remainingRetries")

                val bitmap = captureCroppedScreenBitmap()
                if (bitmap == null) {
                    Log.w(TAG, "OCR_CAPTURE_NULL pkg=$pkg cls=$effectiveClass")
                    return@launch
                }

                val boxLines = try {
                    recognizeBitmapLines(bitmap)
                } finally {
                    bitmap.recycle()
                }

                val snapshots = PaymentNodeExtractor.buildSnapshotsFromOcr(boxLines)
                val preview = snapshots.map { it.displayText }.filter { it.isNotBlank() }.take(15).joinToString(" | ")
                Log.i(TAG, "OCR_RESULT pkg=$pkg cls=$effectiveClass rows=${snapshots.size} preview=$preview")

                if (PaymentNodeExtractor.isLoadingPlaceholder(snapshots)) {
                    // 加载中过渡页不消耗正常冷却时间，并自动重试直到账单详情渲染完成
                    lastOcrWasLoading = true
                    lastOcrEpochMs = 0L
                    if (remainingRetries > 0) {
                        val attemptIndex = OCR_MAX_LOADING_RETRIES - remainingRetries
                        nextRetryDelayMs = OCR_RETRY_DELAYS_MS.getOrElse(attemptIndex) { 1_100L }
                        Log.i(TAG, "OCR_LOADING_RETRY pkg=$pkg delayMs=$nextRetryDelayMs retriesLeft=${remainingRetries - 1}")
                    }
                    return@launch
                }

                lastOcrWasLoading = false
                lastOcrEpochMs = System.currentTimeMillis()

                if (PaymentNodeExtractor.isBillListScreen(snapshots)) {
                    Log.i(TAG, "OCR_BILL_LIST_IGNORED pkg=$pkg rows=${snapshots.size}")
                    return@launch
                }

                val extracted = PaymentNodeExtractor.extract(pkg, snapshots)
                if (extracted != null) {
                    ocrRetryJob?.cancel()
                    Log.i(
                        TAG,
                        "OCR_EXTRACTED pkg=$pkg cls=$effectiveClass merchant=${extracted.merchant} amt=${extracted.amountWithCurrency} method=${extracted.paymentMethod} transfer=${extracted.isTransfer} refund=${extracted.isRefund} income=${extracted.isIncome} time=${extracted.occurredAtEpochMs} order=${extracted.orderId}"
                    )
                    emitExtracted(pkg, extracted, viaOcrFallback = true)
                } else if (PaymentNodeExtractor.looksPaymentRelated(snapshots)) {
                    Log.i(TAG, "OCR_UNEXTRACTED_PAYMENT pkg=$pkg cls=$effectiveClass preview=$preview")
                    logUnmatchedPaymentScreen(pkg, snapshots, reason = "A11Y_OCR_PAYMENT_UNEXTRACTED")
                } else if (remainingRetries > 0) {
                    val attemptIndex = OCR_MAX_LOADING_RETRIES - remainingRetries
                    nextRetryDelayMs = OCR_RETRY_DELAYS_MS.getOrElse(attemptIndex) { 1_100L }
                }
            } catch (err: Throwable) {
                Log.w(TAG, "OCR_FAILED pkg=$pkg cls=$effectiveClass err=${err.message}")
            } finally {
                isOcrInFlight.set(false)
            }

            if (nextRetryDelayMs != null && remainingRetries > 0) {
                scheduleOcrRetry(pkg, effectiveClass, nextRetryDelayMs, remainingRetries - 1)
            }
        }
    }

    private fun scheduleOcrRetry(
        pkg: String,
        effectiveClass: String,
        delayMs: Long,
        remainingRetries: Int,
    ) {
        ocrRetryJob?.cancel()
        ocrRetryJob = serviceScope.launch {
            delay(delayMs)
            val currentClass = lastActivityClassByPkg[pkg].orEmpty()
            if (currentClass == effectiveClass && PaymentNodeExtractor.isOcrFallbackAllowed(pkg, currentClass)) {
                triggerOcrFallback(
                    pkg = pkg,
                    effectiveClass = effectiveClass,
                    initialDelayMs = 0L,
                    remainingRetries = remainingRetries,
                    bypassCooldown = true,
                )
            }
        }
    }

    private suspend fun captureCroppedScreenBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val resultBitmap = runCatching {
                            val hwBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val hwBitmap = try {
                                Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            } finally {
                                hwBuffer.close()
                            } ?: return@runCatching null

                            val softBitmap = try {
                                hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hwBitmap.recycle()
                            } ?: return@runCatching null

                            // 裁切顶部 6% 状态栏（时钟/电量/网速）与底部 4% 手势导航条，消除干扰并加速 OCR
                            val cropTop = (softBitmap.height * 0.06f).toInt().coerceAtLeast(0)
                            val cropBottom = (softBitmap.height * 0.96f).toInt().coerceAtMost(softBitmap.height)
                            val cropHeight = (cropBottom - cropTop).coerceAtLeast(1)
                            if (cropTop > 0 && cropHeight < softBitmap.height) {
                                try {
                                    Bitmap.createBitmap(softBitmap, 0, cropTop, softBitmap.width, cropHeight)
                                } finally {
                                    softBitmap.recycle()
                                }
                            } else {
                                softBitmap
                            }
                        }.onFailure { err ->
                            Log.w(TAG, "captureCroppedScreenBitmap decode error: ${err.message}")
                        }.getOrNull()

                        if (cont.isActive) cont.resume(resultBitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "takeScreenshot failed with errorCode=$errorCode")
                        if (cont.isActive) cont.resume(null)
                    }
                },
            )
        }
    }

    private suspend fun recognizeBitmapLines(bitmap: Bitmap): List<OcrBoxLine> = withContext(Dispatchers.Default) {
        val recognizer = getOrCreateRecognizer()
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText: Text = suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }

        visionText.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrBoxLine(
                    text = line.text,
                    left = box.left,
                    top = box.top,
                    bottom = box.bottom,
                )
            }
        }
    }

    private fun getOrCreateRecognizer(): TextRecognizer {
        return ocrRecognizer ?: synchronized(this) {
            ocrRecognizer ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                .also { ocrRecognizer = it }
        }
    }

    private fun emitExtracted(
        pkg: String,
        extracted: ExtractedPaymentScreen,
        viaOcrFallback: Boolean,
    ) {
        val canonicalText = extracted.toCanonicalRuleText()
        val now = System.currentTimeMillis()
        val effectiveEventTime = extracted.occurredAtEpochMs ?: now

        val stableKey = extracted.orderId
            ?: extracted.occurredAtEpochMs?.let { "TS_$it" }

        val sourceHash = if (stableKey != null) {
            SourceHashGenerator.forAccessibilityStable(
                packageName = pkg,
                stableKey = stableKey,
                normalizedPayload = canonicalText,
            )
        } else {
            SourceHashGenerator.forAccessibility(
                packageName = pkg,
                normalizedPayload = canonicalText,
                capturedAtEpochMs = now,
            )
        }

        synchronized(recentHashes) {
            pruneExpiredHashes(now)
            if (recentHashes.containsKey(sourceHash)) {
                Log.i(TAG, "EMIT_DEDUP_MEMORY hash=${sourceHash.take(12)} merchant=${extracted.merchant}")
                return
            }
            recentHashes[sourceHash] = now
        }

        val rawEvent = RawTransactionEvent(
            sourceChannel = CaptureChannel.ACCESSIBILITY,
            sourceHash = sourceHash,
            sourceOrigin = pkg,
            capturedAtEpochMs = effectiveEventTime,
            rawTitle = when {
                pkg == PaymentNodeExtractor.PKG_WECHAT && viaOcrFallback -> "微信账单页(端侧OCR)"
                pkg == PaymentNodeExtractor.PKG_WECHAT -> "微信支付页"
                viaOcrFallback -> "支付宝账单页(端侧OCR)"
                else -> "支付宝支付页"
            },
            rawBody = canonicalText,
            extras = buildMap {
                put("merchant", extracted.merchant)
                put("amount", extracted.amountWithCurrency)
                put("captureMode", if (viaOcrFallback) "a11y_ocr_fallback" else "a11y_node_tree")
                extracted.paymentMethod?.let { put("paymentMethod", it) }
                extracted.orderId?.let { put("orderId", it) }
                extracted.itemDescription?.let { put("itemDescription", it) }
            },
        )

        coordinator.startIfNeeded()
        if (eventBus.emitRaw(rawEvent)) {
            captureSource.onEventDispatched(now)
        }
    }

    private fun logUnmatchedPaymentScreen(
        pkg: String,
        snapshots: List<ScreenNodeSnapshot>,
        reason: String,
    ) {
        val now = System.currentTimeMillis()
        if (now - lastDiagLogEpochMs < 10_000L) return
        lastDiagLogEpochMs = now
        val joined = snapshots.map { it.displayText }.filter { it.isNotBlank() }.take(25).joinToString(" | ")
        val snippet = TextDesensitizer.desensitize(joined, maxLength = 260)
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                skippedEventDao.insert(
                    SkippedEventEntity(
                        sourceChannel = CaptureChannel.ACCESSIBILITY,
                        sourceOrigin = pkg,
                        skipReason = reason,
                        desensitizedSnippet = snippet,
                        occurredAtEpochMs = now,
                    )
                )
            }
        }
    }

    private fun resolveEffectiveClass(pkg: String, eventClass: String): String {
        return if (isLikelyActivityOrDialogClass(eventClass)) {
            eventClass
        } else {
            lastActivityClassByPkg[pkg].orEmpty().ifBlank { eventClass }
        }
    }

    private fun isLikelyActivityOrDialogClass(className: String): Boolean {
        if (className.isBlank()) return false
        if (className.startsWith("android.widget.") ||
            className.startsWith("android.view.") ||
            className.startsWith("androidx.")
        ) {
            return false
        }
        return className.contains('.')
    }

    private fun collectNodeSnapshots(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<ScreenNodeSnapshot>,
    ) {
        if (depth > MAX_TREE_DEPTH || out.size >= MAX_NODE_COUNT) return

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val paneTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            node.paneTitle?.toString()?.trim().orEmpty()
        } else {
            ""
        }
        val effectiveText = text.ifBlank { paneTitle }
        if (effectiveText.isNotEmpty() || desc.isNotEmpty()) {
            out += ScreenNodeSnapshot(
                text = effectiveText,
                contentDescription = desc,
                viewId = node.viewIdResourceName.orEmpty(),
                depth = depth,
            )
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (out.size >= MAX_NODE_COUNT) break
            val child = node.getChild(i) ?: continue
            try {
                collectNodeSnapshots(child, depth + 1, out)
            } finally {
                recycleSafely(child)
            }
        }
    }

    private fun pruneExpiredHashes(nowEpochMs: Long) {
        val iterator = recentHashes.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowEpochMs - entry.value > MEMORY_DEDUP_TTL_MS) {
                iterator.remove()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleSafely(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    override fun onInterrupt() {
        debounceJob?.cancel()
        ocrRetryJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        debounceJob?.cancel()
        ocrRetryJob?.cancel()
        runCatching { ocrRecognizer?.close() }
        ocrRecognizer = null
        captureSource.onServiceConnectedChanged(false)
        serviceScope.cancel()
    }

    private companion object {
        const val TAG = "AutoLedgerA11y"
        const val DEBOUNCE_MS = 180L
        const val OCR_FALLBACK_MAX_NODES = 6
        const val OCR_COOLDOWN_MS = 900L
        const val OCR_MAX_LOADING_RETRIES = 4
        val OCR_RETRY_DELAYS_MS = longArrayOf(500L, 750L, 1_000L, 1_300L)
        const val MAX_TREE_DEPTH = 64
        const val MAX_NODE_COUNT = 500
        const val MEMORY_DEDUP_TTL_MS = 30_000L
    }
}
