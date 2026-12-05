package com.magicprop.repository

object CardMapping {

    data class CardKey(val suit: String, val rank: String) {
        val fileName: String get() = "$suit$rank"
    }

    val SUIT_MAP: Map<String, String> = mapOf(
        "红桃" to "红桃", "红心" to "红桃", "红圈" to "红桃",
        "方块" to "方块", "方片" to "方块", "红方" to "方块",
        "梅花" to "梅花", "草花" to "梅花", "梅花花" to "梅花",
        "黑桃" to "黑桃", "尖桃" to "黑桃", "黑尖" to "黑桃"
    )

    val RANK_MAP: Map<String, String> = mapOf(
        "A" to "A", "a" to "A", "一" to "A", "壹" to "A",
        "1" to "A", "ace" to "A", "已" to "A", "意" to "A", "易" to "A",
        "2" to "2", "二" to "2", "贰" to "2", "而" to "2", "尔" to "2",
        "3" to "3", "三" to "3", "叁" to "3", "伞" to "3", "散" to "3", "山" to "3",
        "4" to "4", "四" to "4", "肆" to "4", "思" to "4", "斯" to "4", "丝" to "4",
        "5" to "5", "五" to "5", "伍" to "5", "武" to "5", "舞" to "5", "误" to "5",
        "6" to "6", "六" to "6", "陆" to "6", "溜" to "6", "流" to "6", "柳" to "6",
        "7" to "7", "七" to "7", "柒" to "7", "期" to "7", "骑" to "7", "妻" to "7", "漆" to "7",
        "8" to "8", "八" to "8", "捌" to "8", "把" to "8", "巴" to "8",
        "9" to "9", "九" to "9", "玖" to "9", "酒" to "9", "就" to "9", "久" to "9", "救" to "9", "舅" to "9", "纠" to "9",
        "10" to "10", "十" to "10", "拾" to "10", "是" to "10", "事" to "10", "时" to "10", "师" to "10", "世" to "10", "市" to "10", "式" to "10",
        "J" to "勾", "j" to "勾", "钩" to "勾", "丁" to "勾",
        "杰" to "勾", "阶" to "勾", "捷" to "勾", "解" to "勾",
        "jack" to "勾", "11" to "勾",
        "Q" to "圈", "q" to "圈", "皮蛋" to "圈",
        "秋" to "圈", "丘" to "圈", "球" to "圈",
        "queen" to "圈", "12" to "圈",
        "K" to "K", "k" to "K", "老K" to "K",
        "凯" to "K", "开" to "K", "楷" to "K",
        "王" to "K", "king" to "K", "13" to "K",
        "A" to "A", "a" to "A",
        "诶" to "A", "哎" to "A", "埃" to "A", "爱" to "A",
        "1" to "A", "ace" to "A"
    )

    val ALL_STANDARD_NAMES: Set<String> by lazy {
        val suits = listOf("红桃", "方块", "梅花", "黑桃")
        val ranks = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "勾", "圈", "K")
        suits.flatMap { suit -> ranks.map { rank -> "$suit$rank" } }.toSet()
    }

    val CHINESE_TO_STANDARD: Map<String, String> by lazy {
        val result = mutableMapOf<String, String>()
        val suits = mapOf(
            "红桃" to listOf("红桃", "红心"),
            "方块" to listOf("方块", "方片"),
            "梅花" to listOf("梅花", "草花"),
            "黑桃" to listOf("黑桃", "尖桃")
        )
        val ranks = mapOf(
            "A" to listOf("A", "一", "1", "已", "意", "易"),
            "2" to listOf("2", "二", "而", "尔"),
            "3" to listOf("3", "三", "伞", "散", "山"),
            "4" to listOf("4", "四", "思", "斯", "丝"),
            "5" to listOf("5", "五", "武", "舞", "误"),
            "6" to listOf("6", "六", "溜", "流", "柳"),
            "7" to listOf("7", "七", "期", "骑", "妻", "漆"),
            "8" to listOf("8", "八", "把", "巴"),
            "9" to listOf("9", "九", "酒", "就", "久", "救", "舅", "纠"),
            "10" to listOf("10", "十", "是", "事", "时", "师", "世", "市", "式"),
            "勾" to listOf("J", "j", "钩", "杰", "阶", "捷"),
            "圈" to listOf("Q", "q", "皮蛋", "秋", "丘", "球"),
            "K" to listOf("K", "k", "老K", "凯", "开", "楷")
        )
        for ((suitStd, suitCns) in suits) {
            for ((rankStd, rankCns) in ranks) {
                val standard = "$suitStd$rankStd"
                for (sc in suitCns) {
                    for (rc in rankCns) {
                        result["$sc$rc"] = standard
                        result["$sc $rc"] = standard
                    }
                }
            }
        }
        result
    }

    fun parseCardFromText(text: String): CardKey? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        val collapsed = trimmed.replace("\\s+".toRegex(), "")

        CHINESE_TO_STANDARD[collapsed]?.let {
            val suit = it.substring(0, 2)
            val rank = it.substring(2)
            return CardKey(suit, rank)
        }

        var suit: String? = null
        var remaining = collapsed
        for ((cn, std) in SUIT_MAP) {
            if (collapsed.startsWith(cn)) {
                suit = std
                remaining = collapsed.removePrefix(cn)
                break
            }
        }
        if (suit != null) {
            val rank = RANK_MAP[remaining]
            if (rank != null) {
                return CardKey(suit, rank)
            }
        }

        return PinyinMatcher.fuzzyMatch(collapsed)
    }

    fun isStandardName(fileName: String): Boolean {
        val nameWithoutExt = fileName.substringBeforeLast(".")
        return nameWithoutExt in ALL_STANDARD_NAMES
    }

    fun guessCardFromFileName(fileName: String): CardKey? {
        val nameWithoutExt = fileName.substringBeforeLast(".")

        for (standard in ALL_STANDARD_NAMES) {
            if (nameWithoutExt == standard) {
                val suit = standard.substring(0, 2)
                val rank = standard.substring(2)
                return CardKey(suit, rank)
            }
        }

        val lower = nameWithoutExt.lowercase()

        val suitPrefixes = mapOf(
            "红桃" to listOf("红桃", "红心", "heart", "ht_", "redheart"),
            "方块" to listOf("方块", "方片", "diamond", "fk_", "fangpian"),
            "梅花" to listOf("梅花", "草花", "club", "mh_", "caohua"),
            "黑桃" to listOf("黑桃", "尖桃", "spade", "sp_", "jiantao")
        )
        val rankSuffixes = mapOf(
            "A" to listOf("a", "1", "ace"),
            "2" to listOf("2"),
            "3" to listOf("3"),
            "4" to listOf("4"),
            "5" to listOf("5"),
            "6" to listOf("6"),
            "7" to listOf("7"),
            "8" to listOf("8"),
            "9" to listOf("9"),
            "10" to listOf("10"),
            "勾" to listOf("j", "11", "jack"),
            "圈" to listOf("q", "12", "queen"),
            "K" to listOf("k", "13", "king")
        )

        val parts = lower.split("_", "-", " ", ".")
        if (parts.size >= 2) {
            val suitPart = parts[0]
            val rankPart = parts[1]
            for ((suit, prefixes) in suitPrefixes) {
                if (suitPart in prefixes) {
                    for ((rank, suffixes) in rankSuffixes) {
                        if (rankPart in suffixes) {
                            return CardKey(suit, rank)
                        }
                    }
                }
            }
        }

        for ((suit, prefixes) in suitPrefixes) {
            for (prefix in prefixes) {
                if (lower.startsWith(prefix)) {
                    val rest = lower.removePrefix(prefix)
                        .trimStart('_', '-', ' ', '.')
                    for ((rank, suffixes) in rankSuffixes) {
                        if (rest in suffixes) {
                            return CardKey(suit, rank)
                        }
                    }
                }
            }
        }

        return null
    }

    fun standardFileName(cardKey: CardKey, originalExt: String = "jpg"): String {
        val ext = if (originalExt.startsWith(".")) originalExt else ".$originalExt"
        return "${cardKey.fileName}$ext"
    }
}
