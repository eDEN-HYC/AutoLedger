package com.autoledger.feature.ui.overlay

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class IslandActionItem(
    val key: String,
    val title: String,
    val pendingIntent: PendingIntent,
    val isPrimary: Boolean = false,
)

data class HyperIslandStatus(
    val isXiaomiDevice: Boolean,
    val hasMiuiFocusPermission: Boolean,
    val hasPromotedNotificationPermission: Boolean,
    val focusProtocolVersion: Int,
) {
    val summaryText: String
        get() = when {
            hasMiuiFocusPermission && hasPromotedNotificationPermission ->
                "小米超级岛（V$focusProtocolVersion）与 Android 实时更新均已就绪"
            hasMiuiFocusPermission ->
                "小米焦点/超级岛权限已就绪（协议 V$focusProtocolVersion）"
            hasPromotedNotificationPermission ->
                "Android 16+ 实时更新胶囊已就绪（系统未授予小米焦点白名单时自动使用实时胶囊）"
            isXiaomiDevice ->
                "已适配小米超级岛（miui.focus.param）与 Android 实时更新；如系统未对侧载应用放行焦点白名单，可在通知设置中开启「实时更新/焦点通知」"
            else ->
                "非小米设备，已启用 Android 实时更新胶囊降级适配"
        }
}

/**
 * 小米澎湃 OS 超级岛（灵动岛 / 焦点通知）与 Android 16+ Live Updates 双引擎适配器：
 * 1. 构造 `miui.focus.param`（兼容 HyperOS 2 焦点通知与 HyperOS 3/4 小米超级岛大岛/小岛展开态）与 `miui.focus.pics`。
 * 2. 同步附加 Android 16/17 原生 Live Updates 参数（`android.requestPromotedOngoing` + `android.shortCriticalText`），
 *    在无小米企业白名单的侧载设备上自动无缝衔接系统级状态栏实时胶囊。
 */
object XiaomiHyperIslandHelper {

    private const val PIC_KEY_LOGO = "miui.focus.pic_autoledger_logo"

    fun inspect(context: Context): HyperIslandStatus {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        val isXiaomi = brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")

        val hasFocus = runCatching {
            val uri = Uri.parse("content://miui.statusbar.notification.public")
            val args = Bundle().apply { putString("package", context.packageName) }
            val result = context.contentResolver.call(uri, "canShowFocus", null, args)
            result?.getBoolean("canShowFocus", false) ?: false
        }.getOrDefault(false)

        val protocolVersion = runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)

        val hasPromoted = runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            val method = NotificationManager::class.java.getMethod("canPostPromotedNotifications")
            (method.invoke(nm) as? Boolean) ?: false
        }.getOrDefault(false)

        return HyperIslandStatus(
            isXiaomiDevice = isXiaomi,
            hasMiuiFocusPermission = hasFocus,
            hasPromotedNotificationPermission = hasPromoted,
            focusProtocolVersion = protocolVersion.coerceAtLeast(if (isXiaomi) 3 else 0),
        )
    }

    /**
     * 构造同时包含小米超级岛（miui.focus.param + miui.focus.actions）与 Android 16+ 实时更新胶囊的 Notification extras。
     */
    fun buildIslandExtras(
        context: Context,
        badgeText: String,
        merchantTitle: String,
        amountText: String,
        detailContent: String,
        shortChipText: String,
        accentColorHex: String = "#0A84FF",
        actions: List<IslandActionItem> = emptyList(),
        islandTimeoutSec: Int = 30,
    ): Bundle {
        val focusJson = buildFocusParamJson(
            badgeText = badgeText,
            merchantTitle = merchantTitle,
            amountText = amountText,
            detailContent = detailContent,
            shortChipText = shortChipText,
            accentColorHex = accentColorHex,
            actionSpecs = actions.map { Triple(it.key, it.title, it.isPrimary) },
            islandTimeoutSec = islandTimeoutSec,
        )

        val extras = Bundle().apply {
            // 1. Android 16/17 原生 Live Updates（状态栏实时胶囊）
            putBoolean("android.requestPromotedOngoing", true)
            putCharSequence("android.shortCriticalText", shortChipText.take(12))

            // 2. 小米 HyperOS 2/3/4 焦点通知 & 超级岛参数
            putString("miui.focus.param", focusJson)
            putBoolean("miui.focus.enableFloat", true)
        }

        // 3. 绑定小米超级岛下拉展开态交互按钮（miui.focus.actions）
        if (actions.isNotEmpty()) {
            val actionsBundle = Bundle()
            actions.forEach { item ->
                val nativeAction = Notification.Action.Builder(
                    null as Icon?,
                    item.title,
                    item.pendingIntent,
                ).build()
                actionsBundle.putParcelable(item.key, nativeAction)
            }
            extras.putBundle("miui.focus.actions", actionsBundle)
        }

        // 附加本地应用图标给超级岛小岛/大岛左侧展示
        runCatching {
            val appIconRes = context.applicationInfo.icon
            if (appIconRes != 0) {
                val picBundle = Bundle().apply {
                    putParcelable(PIC_KEY_LOGO, Icon.createWithResource(context, appIconRes))
                }
                extras.putBundle("miui.focus.pics", picBundle)
            }
        }

        return extras
    }

    internal fun buildFocusParamJson(
        badgeText: String,
        merchantTitle: String,
        amountText: String,
        detailContent: String,
        shortChipText: String,
        accentColorHex: String,
        actionSpecs: List<Triple<String, String, Boolean>> = emptyList(),
        islandTimeoutSec: Int = 30,
    ): String {
        val safeMerchant = merchantTitle.ifBlank { "自动记账" }.take(24)
        val safeChip = shortChipText.take(12)
        val softBgHex = "#1A${accentColorHex.removePrefix("#")}"

        return buildJsonObject {
            put(
                "param_v2",
                buildJsonObject {
                    put("protocol", 1)
                    put("enableFloat", true)
                    put("islandFirstFloat", true)
                    put("updatable", true)
                    put("ticker", "$badgeText · $safeMerchant $safeChip")
                    put("tickerPic", PIC_KEY_LOGO)
                    put("aodTitle", "$safeMerchant $safeChip")
                    put(
                        "baseInfo",
                        buildJsonObject {
                            put("type", 1)
                            put("title", "$safeMerchant $amountText".trim())
                            put("content", detailContent.take(64))
                            put("subTitle", badgeText.take(20))
                            put("colorTitle", accentColorHex)
                        },
                    )
                    put(
                        "island",
                        buildJsonObject {
                            put("islandProperty", 1)
                            put("islandTimeout", islandTimeoutSec.coerceIn(4, 60))
                            put(
                                "bigIslandArea",
                                buildJsonObject {
                                    put(
                                        "imageTextInfoLeft",
                                        buildJsonObject {
                                            put("type", 1)
                                            put(
                                                "picInfo",
                                                buildJsonObject {
                                                    put("type", 1)
                                                    put("pic", PIC_KEY_LOGO)
                                                },
                                            )
                                            put(
                                                "textInfo",
                                                buildJsonObject {
                                                    put("title", safeMerchant.take(12))
                                                    put("content", badgeText.take(12))
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "imageTextInfoRight",
                                        buildJsonObject {
                                            put("type", 2)
                                            put(
                                                "textInfo",
                                                buildJsonObject {
                                                    put("title", safeChip)
                                                    put("content", "AutoLedger")
                                                    put("colorTitle", accentColorHex)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                            put(
                                "smallIslandArea",
                                buildJsonObject {
                                    put(
                                        "combinePicInfo",
                                        buildJsonObject {
                                            put(
                                                "picInfo",
                                                buildJsonObject {
                                                    put("type", 1)
                                                    put("pic", PIC_KEY_LOGO)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                    if (actionSpecs.isNotEmpty()) {
                        put(
                            "actions",
                            buildJsonArray {
                                actionSpecs.forEach { (key, title, isPrimary) ->
                                    add(
                                        buildJsonObject {
                                            put("type", 2)
                                            put("action", key)
                                            put("actionTitle", title)
                                            put("actionBgColor", if (isPrimary) accentColorHex else softBgHex)
                                            put("actionTitleColor", if (isPrimary) "#FFFFFF" else accentColorHex)
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }.toString()
    }
}
