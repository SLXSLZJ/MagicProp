package com.magicprop.stt

import com.magicprop.repository.CardMapping
import org.json.JSONArray

object CardGrammarGenerator {

    fun generateVoskGrammar(): String {
        val phrases = mutableSetOf<String>()

        for (name in CardMapping.ALL_STANDARD_NAMES) {
            phrases.add(name)
        }

        for (variant in CardMapping.CHINESE_TO_STANDARD.keys) {
            phrases.add(variant)
        }

        for (suitVariant in CardMapping.SUIT_MAP.keys) {
            phrases.add(suitVariant)
        }

        for (rankVariant in CardMapping.RANK_MAP.keys) {
            phrases.add(rankVariant)
        }

        val singleChars = mutableSetOf<Char>()
        for (phrase in phrases) {
            for (c in phrase) {
                if (c !in '0'..'9' && c !in 'a'..'z' && c !in 'A'..'Z') {
                    singleChars.add(c)
                }
            }
        }
        for (c in singleChars) {
            phrases.add(c.toString())
        }

        val jsonArray = JSONArray()
        for (phrase in phrases.sorted()) {
            jsonArray.put(phrase)
        }

        return jsonArray.toString()
    }
}
