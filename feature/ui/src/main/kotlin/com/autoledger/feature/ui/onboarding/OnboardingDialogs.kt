package com.autoledger.feature.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.autoledger.feature.ui.components.hyperGlassRimBorder
import com.autoledger.feature.ui.theme.PreAuthAmber

private data class WelcomePage(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val subtitle: String,
    val bullets: List<String>,
)

private val welcomePages = listOf(
    WelcomePage(
        icon = Icons.Rounded.Shield,
        badge = "隐私优先",
        title = "纯本地自动记账",
        subtitle = "无云端服务器，不申请无障碍权限，规避支付软件风控。",
        bullets = listOf(
            "所有账单使用 SQLCipher 加密保存在本机，永不上传。",
            "仅通过系统「通知使用权」识别微信、支付宝支付提醒。",
            "同时支持一键导入微信（.xlsx / .csv）与支付宝（.csv）官方账单，自动去重补录历史流水。",
        ),
    ),
    WelcomePage(
        icon = Icons.Rounded.Tune,
        badge = "极简配置",
        title = "只需 2 项权限即可开用",
        subtitle = "其余高级功能全部按需选配，不折腾也能稳定自动记账。",
        bullets = listOf(
            "必选：开启「通知使用权」与「忽略电池优化」。",
            "可选：银行短信补录、状态栏实时提醒、悬浮窗按需开启。",
            "进阶：IMAP 邮箱对账与 WebDAV 备份均非必须，可随时跳过。",
        ),
    ),
    WelcomePage(
        icon = Icons.Rounded.NotificationsActive,
        badge = "顺手体验",
        title = "通知栏一键选分类",
        subtitle = "每次自动记账后，无需打开 App 就能快速修正分类。",
        bullets = listOf(
            "下拉记账提醒卡片，直接一键切换常见分类。",
            "点「选分类」弹出毛玻璃快捷面板，覆盖全部消费类别。",
            "点击通知卡片本身，直达首页并打开该笔账单的用途详情。",
        ),
    ),
)

@Composable
fun WelcomeOnboardingDialog(
    onGoToSettings: () -> Unit,
    onStartBrowsing: () -> Unit,
) {
    var step by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onStartBrowsing,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            border = hyperGlassRimBorder(strengthMultiplier = 0.9f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "欢迎使用 AutoLedger",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = onStartBrowsing,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("跳过", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(Modifier.height(6.dp))

                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val forward = targetState > initialState
                        val enter = slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()
                        val exit = slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut()
                        enter togetherWith exit
                    },
                    label = "welcomeStep",
                ) { pageIdx ->
                    val page = welcomePages[pageIdx]
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.primaryContainer.copy(alpha = 0.85f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = "${pageIdx + 1}/${welcomePages.size} · ${page.badge}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = page.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(
                            text = page.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )

                        Spacer(Modifier.height(14.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            page.bullets.forEach { bullet ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 7.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(colors.primary),
                                    )
                                    Text(
                                        text = bullet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // 进度圆点
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    welcomePages.indices.forEach { idx ->
                        val active = idx == step
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                if (step < welcomePages.lastIndex) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (step > 0) {
                            OutlinedButton(
                                onClick = { step -= 1 },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("上一步")
                            }
                        }
                        Button(
                            onClick = { step += 1 },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("下一步")
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onStartBrowsing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text("先逛逛账单", maxLines = 1)
                        }
                        Button(
                            onClick = onGoToSettings,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text("去开启核心权限", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

private data class SectionCoachSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val highlights: List<String>,
)

private fun coachSpecFor(section: AppSection): SectionCoachSpec = when (section) {
    AppSection.LEDGER -> SectionCoachSpec(
        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
        title = "账单总览",
        subtitle = "你的日常收支中心，所有自动与手动记账都会汇总在这里。",
        highlights = listOf(
            "顶部展示当月结余与收支趋势，可按月份与类型筛选。",
            "点击任意一条账单，即可修改分类/备注或查看原始通知溯源。",
            "支持导入支付宝、微信官方 CSV 账单进行历史补录与对账。",
        ),
    )

    AppSection.DRAFT_BOX -> SectionCoachSpec(
        icon = Icons.Rounded.Inbox,
        title = "预授权与待核对",
        subtitle = "帮你把「未最终扣款」和「需要确认」的交易单独收拢。",
        highlights = listOf(
            "酒店押金、租车等预授权交易会暂存在这里，核销后自动转正式账单。",
            "识别置信度偏低或缺少分类的交易也会进入待核对队列，防止脏数据污染统计。",
            "核对无误后一键确认即可归入主账单。",
        ),
    )

    AppSection.PERSONALIZATION -> SectionCoachSpec(
        icon = Icons.Rounded.Palette,
        title = "个性化外观",
        subtitle = "默认已为你配置好薄荷青绿 + 毛玻璃质感，所有细节均可自由调整。",
        highlights = listOf(
            "可自由切换深浅模式、主题配色、自定义色相与图标风格。",
            "支持更换相册壁纸、调节毛玻璃通透度、模糊度与高光描边。",
            "你的外观设置会随加密备份一并导出，换机恢复不丢失。",
        ),
    )

    AppSection.SETTINGS -> SectionCoachSpec(
        icon = Icons.Rounded.Tune,
        title = "权限与备份设置",
        subtitle = "把顶部「2/2 采集权限体检」点亮即可稳定自动记账。",
        highlights = listOf(
            "每项权限与配置旁都配有「？」分步说明，照做即可完成。",
            "短信、悬浮窗、IMAP 邮箱对账等均为可选功能，请按需决定是否开启。",
            "页面底部支持端到端加密本地导出、WebDAV 换机备份与重温引导。",
        ),
    )
}

private data class LedgerGuideStep(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val summary: String,
    val steps: List<String>,
    val spotlightButtonIndex: Int,
    val headerLabel: String = "账单工具栏上手指引",
    val caution: String? = null,
    val isQuickStartFinal: Boolean = false,
)

private val ledgerGuideSteps = listOf(
    LedgerGuideStep(
        icon = Icons.Rounded.Search,
        badge = "顶部按钮 1 · 快捷检索",
        title = "全账本跨月搜索",
        summary = "快速定位任意一笔历史消费、退款或转账记录。",
        spotlightButtonIndex = 0,
        steps = listOf(
            "点击上方高亮的「放大镜」图标展开搜索栏。",
            "输入金额、商户名或原交易关键词，自动跨月检索全账本。",
            "点击任意命中记录即可修改用途/分类或查看原始通知溯源。",
        ),
    ),
    LedgerGuideStep(
        icon = Icons.Rounded.UploadFile,
        badge = "顶部按钮 2 · 历史补录",
        title = "导入微信 / 支付宝账单",
        summary = "适合首次上手时一次性补全历史流水，自动去重不重记。",
        spotlightButtonIndex = 1,
        steps = listOf(
            "在微信或支付宝中导出官方账单文件（支持微信 .xlsx/.csv、支付宝 .csv）。",
            "点击上方高亮的「文件上传」图标，在系统文件选择器中选中该账单。",
            "应用在本地自动解析、区分内部转账并与已有通知账单智能合并。",
        ),
    ),
    LedgerGuideStep(
        icon = Icons.Rounded.Sms,
        badge = "顶部按钮 3 · 可选补录",
        title = "银行短信一键回扫",
        summary = "补录未走微信/支付宝的银行卡直接刷卡或转账动账短信。",
        spotlightButtonIndex = 2,
        steps = listOf(
            "如需使用，请先在「设置」页开启可选的「银行动账短信」权限。",
            "点击上方高亮的「短信」图标，即可本地回扫近 30 天银行动账短信。",
            "日常仅用微信、支付宝付款的用户可忽略此按钮，完全不影响自动记账。",
        ),
    ),
    LedgerGuideStep(
        icon = Icons.Rounded.MarkEmailRead,
        badge = "顶部按钮 4 · 进阶非必须",
        title = "IMAP 邮箱对账同步",
        summary = "定时或手动拉取银行电子账单邮件，辅助核销与补录。",
        spotlightButtonIndex = 3,
        caution = "此功能完全非必须，日常记账无需配置。因涉及邮箱授权码与邮件读取，有一定配置门槛与凭据管理风险，请自行判断是否开启。",
        steps = listOf(
            "如确认需要，请先在「设置 → IMAP 邮箱对账」填写应用专用授权码与发件人白名单。",
            "配置完成后，点击上方高亮的「邮件」图标即可立即拉取近 30 天对账邮件。",
        ),
    ),
    LedgerGuideStep(
        icon = Icons.Rounded.RocketLaunch,
        badge = "快速开始 1/2 · 微信账单流水",
        title = "从微信申请并导出账单",
        summary = "跟着下面 4 步导出微信官方账单，纯本地解析，不上传任何数据。",
        spotlightButtonIndex = 1,
        headerLabel = "快速开始 · 导入历史账单",
        steps = listOf(
            "打开微信，依次点击底部「我」→「服务」→「钱包」。",
            "点击右上角「账单」，再点击右上角「常见问题」→「下载账单」。",
            "选择用途为「用于个人对账」，按需选择时间范围（建议先选近 1–3 个月），填写接收邮箱并验证支付密码提交。",
            "在邮箱下载微信发来的 .zip 压缩包，用微信服务通知中的 6 位解压密码，解压得到 .xlsx 或 .csv 文件保存到手机。",
        ),
    ),
    LedgerGuideStep(
        icon = Icons.Rounded.UploadFile,
        badge = "快速开始 2/2 · 支付宝 & 导入",
        title = "支付宝导出并导入本应用",
        summary = "账单解压完成后，点击上方高亮的「文件上传」按钮即可一键入账。",
        spotlightButtonIndex = 1,
        headerLabel = "快速开始 · 导入历史账单",
        isQuickStartFinal = true,
        steps = listOf(
            "支付宝导出：打开支付宝 →「我的」→「账单」→ 右上角「…」→「开具交易流水证明」→ 选择「用于个人对账」，填写邮箱并解压收到的 .csv 文件。",
            "点击上方高亮的「文件上传」图标（顶部第 2 个按钮），在文件选择器中选中解压后的微信 .xlsx/.csv 或支付宝 .csv。",
            "导入过程纯本地完成，自动识别消费、退款与零钱充提，并与已有通知账单智能去重合并。",
        ),
    ),
)

@Composable
fun SectionCoachDialog(
    section: AppSection,
    onDismiss: () -> Unit,
) {
    val spec = remember(section) { coachSpecFor(section) }
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            border = hyperGlassRimBorder(strengthMultiplier = 0.9f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(colors.primaryContainer.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "板块速览",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = spec.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = spec.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    spec.highlights.forEach { item ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(14.dp),
                            )
                            Text(
                                text = item,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("知道了")
                }
            }
        }
    }
}

/**
 * 账单页聚焦聚光灯引导浮层：
 * - 前 4 步依次挖孔高亮顶部工具栏 4 个真实按钮，并用指示线精确指向当前按钮；
 * - 紧接着 2 步为「快速开始：微信/支付宝账单流水导出与导入教程」，聚焦导入按钮并支持一键直达文件选择器。
 */
@Composable
fun LedgerWalkthroughOverlay(
    toolbarButtonBounds: Map<Int, Rect>,
    onDismiss: () -> Unit,
    onStartBillImport: () -> Unit,
) {
    var step by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val currentStep = ledgerGuideSteps[step]
    val targetRect = toolbarButtonBounds[currentStep.spotlightButtonIndex]

    val animSpec = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val animLeft by animateFloatAsState(targetRect?.left ?: 0f, animationSpec = animSpec, label = "spotLeft")
    val animTop by animateFloatAsState(targetRect?.top ?: 0f, animationSpec = animSpec, label = "spotTop")
    val animRight by animateFloatAsState(targetRect?.right ?: 0f, animationSpec = animSpec, label = "spotRight")
    val animBottom by animateFloatAsState(targetRect?.bottom ?: 0f, animationSpec = animSpec, label = "spotBottom")

    val hasValidTarget = targetRect != null && targetRect.width > 1f && targetRect.height > 1f
    val cardTopDp = remember(targetRect, density) {
        if (targetRect != null && targetRect.bottom > 1f) {
            with(density) { targetRect.bottom.toDp() } + 28.dp
        } else {
            112.dp
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        // 1. 全屏半透明遮罩 + 目标按钮精准挖孔聚光灯 + 指向引导线
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.64f))

            if (hasValidTarget) {
                val padPx = 5.dp.toPx()
                val holeLeft = animLeft - padPx
                val holeTop = animTop - padPx
                val holeWidth = (animRight - animLeft) + padPx * 2f
                val holeHeight = (animBottom - animTop) + padPx * 2f
                val corner = CornerRadius(holeHeight / 2f, holeHeight / 2f)

                // 挖空聚光灯，清晰露出底层真实按钮
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(holeLeft, holeTop),
                    size = Size(holeWidth, holeHeight),
                    cornerRadius = corner,
                    blendMode = BlendMode.Clear,
                )

                // 外圈柔和光晕
                drawRoundRect(
                    color = colors.primary.copy(alpha = 0.34f),
                    topLeft = Offset(holeLeft - 3.dp.toPx(), holeTop - 3.dp.toPx()),
                    size = Size(holeWidth + 6.dp.toPx(), holeHeight + 6.dp.toPx()),
                    cornerRadius = CornerRadius((holeHeight + 6.dp.toPx()) / 2f, (holeHeight + 6.dp.toPx()) / 2f),
                    style = Stroke(width = 5.dp.toPx()),
                )

                // 高亮主描边圈
                drawRoundRect(
                    color = colors.primary,
                    topLeft = Offset(holeLeft, holeTop),
                    size = Size(holeWidth, holeHeight),
                    cornerRadius = corner,
                    style = Stroke(width = 2.2.dp.toPx()),
                )

                // 指示竖线 + 指向按钮的三角箭头
                val centerX = (animLeft + animRight) / 2f
                val lineStartY = animBottom + padPx + 4.dp.toPx()
                val lineEndY = animBottom + 26.dp.toPx()
                if (lineEndY > lineStartY) {
                    val arrowSize = 5.5.dp.toPx()
                    val arrowPath = Path().apply {
                        moveTo(centerX, lineStartY)
                        lineTo(centerX - arrowSize, lineStartY + arrowSize * 1.25f)
                        lineTo(centerX + arrowSize, lineStartY + arrowSize * 1.25f)
                        close()
                    }
                    drawPath(path = arrowPath, color = colors.primary)
                    drawLine(
                        color = colors.primary,
                        start = Offset(centerX, lineStartY + arrowSize),
                        end = Offset(centerX, lineEndY),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
        }

        // 2. 不透明引导说明卡片（位于被聚焦按钮正下方）
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            border = hyperGlassRimBorder(strengthMultiplier = 0.95f),
            tonalElevation = 6.dp,
            shadowElevation = 14.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = cardTopDp, start = 18.dp, end = 18.dp, bottom = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = currentStep.headerLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            if (currentStep.isQuickStartFinal) "稍后再导" else "跳过",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val forward = targetState > initialState
                        val enter = slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()
                        val exit = slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut()
                        enter togetherWith exit
                    },
                    label = "ledgerGuideStep",
                ) { idx ->
                    val item = ledgerGuideSteps[idx]
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.primaryContainer.copy(alpha = 0.9f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}/${ledgerGuideSteps.size} · ${item.badge}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )

                        if (!item.caution.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PreAuthAmber.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = PreAuthAmber,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(16.dp),
                                )
                                Text(
                                    text = item.caution,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item.steps.forEachIndexed { sIdx, stepText ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(colors.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${sIdx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onPrimaryContainer,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = stepText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ledgerGuideSteps.indices.forEach { idx ->
                        val active = idx == step
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step -= 1 },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("上一步")
                        }
                    }
                    if (currentStep.isQuickStartFinal) {
                        Button(
                            onClick = onStartBillImport,
                            modifier = Modifier.weight(1.3f),
                        ) {
                            Text("立即导入账单")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (step < ledgerGuideSteps.lastIndex) {
                                    step += 1
                                } else {
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (step == 3) "查看账单导入教程" else "下一步")
                        }
                    }
                }
            }
        }
    }
}

data class GuideDialogContent(
    val title: String,
    val badge: String,
    val whyNeeded: String,
    val steps: List<String>,
    val caution: String? = null,
)

/**
 * 统一的 HyperOS 毛玻璃分步配置指引弹窗（用于权限说明、灵动岛、IMAP、WebDAV 等）。
 */
@Composable
fun GuideStepDialog(
    content: GuideDialogContent,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            border = hyperGlassRimBorder(strengthMultiplier = 0.9f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Text(
                    text = content.badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = content.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )

                Spacer(Modifier.height(8.dp))
                Text(
                    text = content.whyNeeded,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )

                if (!content.caution.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PreAuthAmber.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = PreAuthAmber,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(16.dp),
                        )
                        Text(
                            text = content.caution,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "配置步骤",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    content.steps.forEachIndexed { idx, stepText ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = stepText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("明白了")
                }
            }
        }
    }
}
