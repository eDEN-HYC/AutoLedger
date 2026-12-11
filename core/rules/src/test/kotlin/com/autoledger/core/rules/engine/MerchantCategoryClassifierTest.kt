package com.autoledger.core.rules.engine

import com.autoledger.core.model.TransactionType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MerchantCategoryClassifierTest {

    @Test
    fun classifiesCustomMerchantRulesAccurately() {
        val valve = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "VALVE SOFTWARE",
        )
        assertThat(valve.categoryId).isEqualTo("entertainment")
        assertThat(valve.suggestedNote).isEqualTo("Steam游戏支付")

        val deepseek = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "杭州深度求索人工智能基础技术研究有限公司",
        )
        assertThat(deepseek.categoryId).isEqualTo("ai")

        val google = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "GOOGLE *SERVICES",
        )
        assertThat(google.categoryId).isEqualTo("ai")

        val openai = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "OPENAI *CHATGPT SUBSCR",
        )
        assertThat(openai.categoryId).isEqualTo("ai")

        val noteGpt = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "个人转账",
            note = "拼车 GPT Plus 月费",
        )
        assertThat(noteGpt.categoryId).isEqualTo("ai")

        val noteGemini = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "代付",
            note = "Gemini Advanced 订阅",
        )
        assertThat(noteGemini.categoryId).isEqualTo("ai")

        val noteGoogleCn = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "礼品卡",
            note = "谷歌账号充值",
        )
        assertThat(noteGoogleCn.categoryId).isEqualTo("ai")

        val utility = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "某高校学生公寓水电费",
        )
        assertThat(utility.categoryId).isEqualTo("housing")
        assertThat(utility.suggestedNote).isEqualTo("水电费")

        val canteen = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "示例校园食堂",
        )
        assertThat(canteen.categoryId).isEqualTo("food")

        val ujing = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "U净自助洗衣",
        )
        assertThat(ujing.categoryId).isEqualTo("life")
        assertThat(ujing.suggestedNote).isEqualTo("洗衣类服务")
    }

    @Test
    fun leavesUnknownExpenseNullForQuickCategorize() {
        val unknown = MerchantCategoryClassifier.classify(
            txType = TransactionType.EXPENSE,
            merchantName = "张三小店",
        )
        assertThat(unknown.categoryId).isNull()
    }
}
