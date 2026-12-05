package com.magicprop.repository

import android.util.Log

object PinyinMatcher {

    private val CHAR_PINYIN = mapOf(
        // 花色: 红桃
        '红' to "hong", '宏' to "hong", '鸿' to "hong", '洪' to "hong", '虹' to "hong",
        '桃' to "tao", '涛' to "tao", '淘' to "tao", '陶' to "tao", '逃' to "tao", '萄' to "tao",
        // 花色: 方块
        '方' to "fang", '房' to "fang", '芳' to "fang", '防' to "fang",
        '块' to "kuai", '快' to "kuai", '筷' to "kuai",
        // 花色: 梅花
        '梅' to "mei", '美' to "mei", '玫' to "mei", '媒' to "mei", '眉' to "mei", '霉' to "mei", '没' to "mei",
        '花' to "hua", '华' to "hua", '画' to "hua", '话' to "hua", '化' to "hua",
        // 花色: 黑桃
        '黑' to "hei", '嘿' to "hei",
        // 数字
        '一' to "yi", '壹' to "yi", '伊' to "yi", '衣' to "yi", '医' to "yi", '依' to "yi", '已' to "yi", '意' to "yi", '易' to "yi", '益' to "yi",
        '二' to "er", '贰' to "er", '而' to "er", '耳' to "er", '儿' to "er", '尔' to "er",
        '三' to "san", '叁' to "san", '伞' to "san", '散' to "san", '山' to "shan",
        '四' to "si", '肆' to "si", '死' to "si", '寺' to "si", '似' to "si", '思' to "si", '斯' to "si", '撕' to "si", '丝' to "si",
        '五' to "wu", '伍' to "wu", '武' to "wu", '无' to "wu", '物' to "wu", '舞' to "wu", '雾' to "wu", '误' to "wu", '悟' to "wu",
        '六' to "liu", '陆' to "liu", '溜' to "liu", '流' to "liu", '留' to "liu", '柳' to "liu",
        '七' to "qi", '柒' to "qi", '期' to "qi", '骑' to "qi", '气' to "qi", '起' to "qi", '奇' to "qi", '妻' to "qi", '漆' to "qi", '旗' to "qi",
        '八' to "ba", '捌' to "ba", '把' to "ba", '吧' to "ba", '拔' to "ba", '巴' to "ba", '坝' to "ba",
        '九' to "jiu", '玖' to "jiu", '久' to "jiu", '酒' to "jiu", '就' to "jiu", '旧' to "jiu", '救' to "jiu", '舅' to "jiu", '纠' to "jiu",
        '十' to "shi", '拾' to "shi", '是' to "shi", '时' to "shi", '事' to "shi", '石' to "shi", '实' to "shi", '师' to "shi", '世' to "shi", '式' to "shi", '市' to "shi", '视' to "shi", '势' to "shi", '失' to "shi", '施' to "shi",
        '零' to "ling",
        // 人头牌
        '勾' to "gou", '钩' to "gou", '沟' to "gou", '狗' to "gou", '够' to "gou", '购' to "gou",
        '圈' to "quan", '全' to "quan", '权' to "quan", '劝' to "quan", '泉' to "quan", '拳' to "quan",
        '皮' to "pi", '蛋' to "dan", '但' to "dan", '淡' to "dan",
        // 凯/开 (K的中文读音)
        '凯' to "kai", '开' to "kai", '楷' to "kai",
        // 字母的中文谐音
        '诶' to "ei", '哎' to "ai", '埃' to "ai", '矮' to "ai", '爱' to "ai",
        '杰' to "jie", '阶' to "jie", '捷' to "jie", '解' to "jie", '结' to "jie",
        '秋' to "qiu", '丘' to "qiu", '求' to "qiu", '球' to "qiu",
        '丁' to "ding", '顶' to "ding", '钉' to "ding",
        '王' to "wang", '旺' to "wang", '忘' to "wang", '望' to "wang",
    )

    private val EXTRA_PINYIN = mapOf(
        'A' to "ei", 'a' to "ei",
        'J' to "jie", 'j' to "jie",
        'Q' to "qiu", 'q' to "qiu",
        'K' to "kai", 'k' to "kai",
        '1' to "yi", '2' to "er", '3' to "san", '4' to "si",
        '5' to "wu", '6' to "liu", '7' to "qi", '8' to "ba",
        '9' to "jiu", '0' to "ling",
    )

    private val STANDARD_PINYIN: Map<String, String> by lazy {
        CardMapping.ALL_STANDARD_NAMES.associateWith { name -> toPinyin(name) }
    }

    fun toPinyin(text: String): String {
        return text.map { c ->
            CHAR_PINYIN[c] ?: EXTRA_PINYIN[c] ?: c.toString().lowercase()
        }.joinToString("")
    }

    fun fuzzyMatch(text: String): CardMapping.CardKey? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        val textPinyin = toPinyin(trimmed)
        if (textPinyin.isEmpty()) return null

        // 1. 精确拼音匹配
        for ((standardName, standardPinyin) in STANDARD_PINYIN) {
            if (textPinyin == standardPinyin) {
                Log.d(TAG, "Pinyin exact match: \"$trimmed\" -> $standardName (pinyin: $textPinyin)")
                val suit = standardName.substring(0, 2)
                val rank = standardName.substring(2)
                return CardMapping.CardKey(suit, rank)
            }
        }

        // 2. 包含匹配 (识别结果可能比标准名多字)
        for ((standardName, standardPinyin) in STANDARD_PINYIN) {
            if (textPinyin.contains(standardPinyin) || standardPinyin.contains(textPinyin)) {
                val suit = standardName.substring(0, 2)
                val rank = standardName.substring(2)
                Log.d(TAG, "Pinyin contains match: \"$trimmed\" -> $standardName")
                return CardMapping.CardKey(suit, rank)
            }
        }

        // 3. 模糊匹配 (编辑距离)
        var bestMatch: String? = null
        var bestScore = 0
        for ((standardName, standardPinyin) in STANDARD_PINYIN) {
            val score = similarity(textPinyin, standardPinyin)
            if (score > bestScore && score >= 65) {
                bestScore = score
                bestMatch = standardName
            }
        }

        if (bestMatch != null) {
            val suit = bestMatch.substring(0, 2)
            val rank = bestMatch.substring(2)
            Log.d(TAG, "Pinyin fuzzy match: \"$trimmed\" -> $bestMatch (score: $bestScore%)")
            return CardMapping.CardKey(suit, rank)
        }

        Log.d(TAG, "Pinyin no match: \"$trimmed\" (pinyin: $textPinyin)")
        return null
    }

    private fun similarity(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 100
        val dist = levenshtein(a, b)
        return ((1.0 - dist.toDouble() / maxLen) * 100).toInt()
    }

    private fun levenshtein(a: String, b: String): Int {
        val la = a.length
        val lb = b.length
        val dp = Array(la + 1) { IntArray(lb + 1) }
        for (i in 0..la) dp[i][0] = i
        for (j in 0..lb) dp[0][j] = j
        for (i in 1..la) {
            for (j in 1..lb) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[la][lb]
    }

    private const val TAG = "PinyinMatcher"
}
