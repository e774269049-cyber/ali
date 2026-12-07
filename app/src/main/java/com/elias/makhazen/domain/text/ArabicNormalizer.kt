package com.elias.makhazen.domain.text

import kotlin.math.max
import kotlin.math.min

object ArabicNormalizer {

    private val DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun toLatinDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                '٫' -> sb.append('.')
                '،' -> sb.append(',')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalizeArabic(input: String): String {
        if (input.isBlank()) return ""
        val digitsNormalized = toLatinDigits(input.trim())
        val noDiacritics = DIACRITICS_REGEX.replace(digitsNormalized, "")
        val sb = StringBuilder(noDiacritics.length)
        for (ch in noDiacritics) {
            when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى' -> sb.append('ي')
                'ؤ' -> sb.append('و')
                'ئ' -> sb.append('ي')
                'گ' -> sb.append('ك')
                'پ' -> sb.append('ب')
                'چ' -> sb.append('ج')
                'ڤ' -> sb.append('ف')
                else -> sb.append(ch.lowercaseChar())
            }
        }
        val cleaned = NON_ALNUM_REGEX.replace(sb.toString(), " ")
        return MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
    }

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, b.length + 1)
        }
        return prev[b.length]
    }

    fun similarityScore(rawA: String, rawB: String): Double {
        val a = normalizeArabic(rawA)
        val b = normalizeArabic(rawB)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val maxLen = max(a.length, b.length)
        val charSim = 1.0 - (levenshteinDistance(a, b).toDouble() / maxLen.toDouble())

        val tokensA = a.split(" ").filter { it.isNotEmpty() }.toSet()
        val tokensB = b.split(" ").filter { it.isNotEmpty() }.toSet()
        val intersection = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.toDouble().coerceAtLeast(1.0)
        val tokenSim = intersection / union

        val containmentBonus = if (a.contains(b) || b.contains(a)) 0.15 else 0.0
        return (charSim * 0.55 + tokenSim * 0.45 + containmentBonus).coerceIn(0.0, 0.99)
    }

    /**
     * Local spell-check detector: flags registered items that look like a 1-3 edit typo of [readName]
     * when there is no exact match.
     */
    fun findSpellingAlerts(
        readName: String,
        knownItems: List<Pair<Long, String>>
    ): List<Pair<Long, String>> {
        val normRead = normalizeArabic(readName)
        if (normRead.length < 3) return emptyList()
        val exactExists = knownItems.any { normalizeArabic(it.second) == normRead }
        if (exactExists) return emptyList()

        return knownItems.mapNotNull { (id, name) ->
            val normKnown = normalizeArabic(name)
            if (normKnown.isEmpty()) return@mapNotNull null
            val dist = levenshteinDistance(normRead, normKnown)
            val maxAllowed = when {
                normKnown.length <= 5 -> 1
                normKnown.length <= 10 -> 2
                else -> 3
            }
            if (dist in 1..maxAllowed || similarityScore(normRead, normKnown) >= 0.80) {
                id to name
            } else {
                null
            }
        }.take(3)
    }
}
