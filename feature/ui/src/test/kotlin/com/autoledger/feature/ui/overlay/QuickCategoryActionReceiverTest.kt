package com.autoledger.feature.ui.overlay

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class QuickCategoryActionReceiverTest {

    @Test
    fun `resolves standard category ids, display names, and user keywords`() {
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("food")).isEqualTo("food")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("餐饮美食")).isEqualTo("food")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("日用购物")).isEqualTo("shopping")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("生活服务")).isEqualTo("life")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("交通出行")).isEqualTo("transport")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("数码订阅")).isEqualTo("digital")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("AI")).isEqualTo("ai")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("娱乐游戏")).isEqualTo("entertainment")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("居住水电")).isEqualTo("housing")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("医疗健康")).isEqualTo("health")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("旅行住宿")).isEqualTo("travel")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("打车")).isEqualTo("transport")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("校园水费")).isEqualTo("life")
        assertThat(QuickCategoryActionReceiver.resolveCategoryId("   ")).isNull()
    }

    @Test
    fun `HyperIsland focus param json includes quick category action buttons`() {
        val json = XiaomiHyperIslandHelper.buildFocusParamJson(
            badgeText = "已自动记账",
            merchantTitle = "智云食品有限责任公司",
            amountText = "-¥1.98",
            detailContent = "-¥1.98 · 支付宝 · 分类：餐饮美食",
            shortChipText = "-¥1.98",
            accentColorHex = "#0A84FF",
            actionSpecs = listOf(
                Triple("miui.focus.action_cat_1", "购物", false),
                Triple("miui.focus.action_cat_2", "交通", false),
                Triple("miui.focus.action_cat_more", "选分类", true),
            ),
            islandTimeoutSec = 30,
        )
        assertThat(json).contains("\"actions\"")
        assertThat(json).contains("\"miui.focus.action_cat_1\"")
        assertThat(json).contains("\"actionTitle\":\"购物\"")
        assertThat(json).contains("\"miui.focus.action_cat_more\"")
        assertThat(json).contains("\"actionTitle\":\"选分类\"")
        assertThat(json).contains("\"islandTimeout\":30")
    }
}
