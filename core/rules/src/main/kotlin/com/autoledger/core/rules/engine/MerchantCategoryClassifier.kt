package com.autoledger.core.rules.engine

import com.autoledger.core.model.TransactionType

data class CategoryClassification(
    val categoryId: String?,
    val suggestedNote: String? = null,
)

/**
 * 统一商户/商品/备注自动归类器（供账单导入、实时通知/短信/邮箱融合与 UI 兜底共用）：
 * - 优先匹配用户高频/自定义商户与备注规则（AI：Google/Gemini/OpenAI/GPT/DeepSeek、Valve/Steam、湖南工商大学学生公寓水电费、悦信互动餐饮、U净洗衣生活服务）
 * - 再匹配通用消费关键词；未命中时返回 null，保留未归类状态以便首页展示「一键快速归类」胶囊。
 */
object MerchantCategoryClassifier {

    fun classify(
        txType: TransactionType,
        merchantName: String,
        itemDescription: String = "",
        note: String = "",
        rawText: String = "",
    ): CategoryClassification {
        when (txType) {
            TransactionType.REFUND -> return CategoryClassification("refund")
            TransactionType.INCOME -> return CategoryClassification("income")
            TransactionType.TRANSFER -> return CategoryClassification("transfer")
            TransactionType.EXPENSE -> Unit
        }

        val combined = buildString {
            append(merchantName)
            if (itemDescription.isNotBlank()) {
                append(' ')
                append(itemDescription)
            }
            if (note.isNotBlank()) {
                append(' ')
                append(note)
            }
            if (rawText.isNotBlank()) {
                append(' ')
                append(rawText)
            }
        }.lowercase()

        if (combined.isBlank()) return CategoryClassification(null)

        // 1. 高优先级精准定制规则
        if (containsAny(combined, "valve", "steampowered", "steam")) {
            return CategoryClassification(categoryId = "entertainment", suggestedNote = "Steam游戏支付")
        }
        if (containsAny(combined, "湖南工商大学学生公寓水电费", "学生公寓水电")) {
            return CategoryClassification(categoryId = "housing", suggestedNote = "水电费")
        }
        if (containsAny(combined, "悦信互动")) {
            return CategoryClassification(categoryId = "food")
        }
        if (containsAny(combined, "u净")) {
            return CategoryClassification(categoryId = "life", suggestedNote = "洗衣类服务")
        }
        if (containsAny(combined, "趣智校园", "趣智科技")) {
            return CategoryClassification(categoryId = "life")
        }

        // 2. AI 分类（统一收录 Google / Gemini、OpenAI / GPT、DeepSeek 及主流 AI 服务，商户/商品/备注任一命中即自动归类）
        if (containsAny(
                combined,
                "openai", "chatgpt", "gpt", "sora",
                "gemini", "google", "谷歌", "deepmind", "ai studio", "vertex ai",
                "杭州深度求索", "深度求索", "deepseek",
                "claude", "anthropic", "openrouter",
                "moonshot", "月之暗面", "kimi", "智谱", "zhipu", "硅基流动", "siliconflow",
                "cursor", "perplexity", "poe.com", "midjourney", "grok", "xai", "copilot",
                "ai api", "aigc",
            )
        ) {
            return CategoryClassification(categoryId = "ai")
        }

        // 3. 居住水电与通讯
        if (containsAny(
                combined,
                "水电费", "电费", "水费", "燃气", "煤气", "物业", "房租", "租金",
                "宽带", "国家电网", "南方电网", "宿舍电", "充话费", "话费",
                "中国电信", "中国移动", "中国联通",
            )
        ) {
            return CategoryClassification(categoryId = "housing")
        }

        // 4. 生活服务（洗衣/快递/打印/理发等）
        if (containsAny(
                combined,
                "洗衣", "烘干", "干洗", "理发", "美发", "快递", "菜鸟", "顺丰",
                "丰巢", "中通", "圆通", "申通", "韵达", "极兔", "邮政",
                "打印", "复印", "健身", "洗车", "家政", "维修", "生活服务",
            )
        ) {
            return CategoryClassification(categoryId = "life")
        }

        // 5. 娱乐游戏
        if (containsAny(
                combined,
                "playstation", "nintendo", "xbox", "epic games", "米哈游", "mihoyo",
                "腾讯游戏", "网易游戏", "bilibili", "哔哩哔哩", "爱奇艺", "优酷",
                "腾讯视频", "芒果tv", "电影", "影城", "ktv", "网吧", "电竞",
                "网易云音乐", "qq音乐", "spotify", "游戏",
            )
        ) {
            return CategoryClassification(categoryId = "entertainment")
        }

        // 6. 餐饮美食
        if (containsAny(
                combined,
                "咖啡", "星巴克", "瑞幸", "库迪", "麦当劳", "肯德基", "汉堡王",
                "必胜客", "美团", "饿了么", "餐饮", "盒马", "茶颜悦色", "蜜雪",
                "霸王茶姬", "喜茶", "奈雪", "古茗", "茶百道", "书亦", "茶",
                "饭", "食堂", "餐厅", "餐馆", "面馆", "米粉", "烧烤", "火锅",
                "海底捞", "小吃", "烘焙", "面包", "奶茶", "零食", "水果", "甜品",
                "饮品", "食府", "食品", "烤肉", "麻辣烫", "炸鸡", "披萨", "粥", "包子", "饺子",
            )
        ) {
            return CategoryClassification(categoryId = "food")
        }

        // 7. 交通出行
        if (containsAny(
                combined,
                "地铁", "滴滴", "高德", "铁路", "12306", "公交", "加油",
                "中石油", "中石化", "出行", "打车", "曹操出行", "t3出行",
                "哈啰", "青桔", "美团单车", "停车", "高速", "etc", "顺风车", "网约车",
            )
        ) {
            return CategoryClassification(categoryId = "transport")
        }

        // 8. 医疗健康
        if (containsAny(
                combined,
                "医院", "诊所", "药房", "药店", "大药房", "医保", "体检",
                "牙科", "口腔", "眼科", "医疗", "挂号", "门诊",
            )
        ) {
            return CategoryClassification(categoryId = "health")
        }

        // 9. 旅行住宿
        if (containsAny(
                combined,
                "酒店", "宾馆", "民宿", "携程", "去哪儿", "飞猪", "同程",
                "华住", "如家", "全季", "亚朵", "hotel", "booking", "airbnb",
                "航空", "机票", "景区", "门票",
            )
        ) {
            return CategoryClassification(categoryId = "travel")
        }

        // 10. 数码订阅与云服务
        if (containsAny(
                combined,
                "apple", "icloud", "app store", "cloud", "github",
                "microsoft", "azure", "aws", "阿里云", "腾讯云", "华为云",
                "百度网盘", "夸克", "wps", "notion", "netflix", "youtube",
                "域名", "服务器", "vps", "订阅", "会员",
            )
        ) {
            return CategoryClassification(categoryId = "digital")
        }

        // 11. 日用购物
        if (containsAny(
                combined,
                "淘宝", "天猫", "京东", "拼多多", "唯品会", "得物", "小红书",
                "抖音", "超市", "便利店", "7-eleven", "全家", "罗森", "美宜佳",
                "屈臣氏", "名创优品", "永辉", "沃尔玛", "山姆", "优衣库",
                "迪卡侬", "mall", "百货", "商城", "商店", "小卖部", "购物",
            )
        ) {
            return CategoryClassification(categoryId = "shopping")
        }

        return CategoryClassification(null)
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
