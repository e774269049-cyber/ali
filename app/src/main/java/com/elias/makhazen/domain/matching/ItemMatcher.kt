package com.elias.makhazen.domain.matching

import com.elias.makhazen.domain.model.MatchCandidate
import com.elias.makhazen.domain.model.MatchResult
import com.elias.makhazen.domain.model.MatchStatus
import com.elias.makhazen.domain.text.ArabicNormalizer

object ItemMatcher {

    data class ItemDescriptor(
        val id: Long,
        val sectionKey: String,
        val name: String,
        val normalizedName: String,
        val aliasesNormalized: List<String> = emptyList()
    )

    fun matchItem(
        readName: String,
        targetSectionKey: String?,
        items: List<ItemDescriptor>,
        fuzzyThreshold: Double = 0.72
    ): MatchResult {
        val norm = ArabicNormalizer.normalizeArabic(readName)
        if (norm.isEmpty()) {
            return MatchResult(status = MatchStatus.NEW)
        }

        val scopedItems = if (!targetSectionKey.isNullOrBlank()) {
            items.filter { it.sectionKey == targetSectionKey }
        } else {
            items
        }

        // 1. Exact name or saved alias match
        val exactMatches = scopedItems.filter { item ->
            item.normalizedName == norm || item.aliasesNormalized.any { it == norm }
        }

        if (exactMatches.size == 1) {
            val hit = exactMatches.first()
            return MatchResult(
                status = MatchStatus.EXACT,
                matchedItemId = hit.id,
                matchedSectionKey = hit.sectionKey,
                candidates = listOf(MatchCandidate(hit.id, hit.name, hit.sectionKey, 1.0)),
                confidence = 1.0
            )
        }
        if (exactMatches.size > 1) {
            return MatchResult(
                status = MatchStatus.AMBIGUOUS,
                candidates = exactMatches.map { MatchCandidate(it.id, it.name, it.sectionKey, 1.0) },
                confidence = 1.0
            )
        }

        // 2. Fuzzy similarity match
        val scored = scopedItems.map { item ->
            val nameScore = ArabicNormalizer.similarityScore(norm, item.normalizedName)
            val aliasBest = item.aliasesNormalized.maxOfOrNull {
                ArabicNormalizer.similarityScore(norm, it)
            } ?: 0.0
            val best = maxOf(nameScore, aliasBest)
            MatchCandidate(item.id, item.name, item.sectionKey, best)
        }
            .filter { it.score >= fuzzyThreshold }
            .sortedByDescending { it.score }

        if (scored.isEmpty()) {
            return MatchResult(status = MatchStatus.NEW)
        }

        val top = scored.first()
        val closeCompetitors = scored.filter { top.score - it.score <= 0.04 }
        return if (closeCompetitors.size > 1) {
            MatchResult(
                status = MatchStatus.AMBIGUOUS,
                candidates = closeCompetitors.take(5),
                confidence = top.score
            )
        } else {
            MatchResult(
                status = MatchStatus.FUZZY,
                matchedItemId = top.itemId,
                matchedSectionKey = top.sectionKey,
                candidates = scored.take(5),
                confidence = top.score
            )
        }
    }

    /**
     * Resolves a section from a raw OCR/Excel section label using display names and keys.
     */
    fun matchSection(
        rawSection: String?,
        sections: List<Pair<String, String>> // (key, displayName)
    ): Pair<String?, Boolean> { // (sectionKey, isAmbiguous)
        val norm = ArabicNormalizer.normalizeArabic(rawSection.orEmpty())
        if (norm.isEmpty()) return null to false

        val exact = sections.filter { (key, name) ->
            ArabicNormalizer.normalizeArabic(name) == norm ||
                ArabicNormalizer.normalizeArabic(key) == norm
        }
        if (exact.size == 1) return exact.first().first to false
        if (exact.size > 1) return null to true

        val fuzzy = sections.map { (key, name) ->
            key to ArabicNormalizer.similarityScore(norm, name)
        }.filter { it.second >= 0.75 }.sortedByDescending { it.second }

        if (fuzzy.isEmpty()) return null to false
        val top = fuzzy.first()
        val tied = fuzzy.count { top.second - it.second <= 0.05 } > 1
        return if (tied) null to true else top.first to false
    }

    /**
     * Votes on the most likely section from a list of item names (used during Excel invoice import).
     */
    fun voteSectionFromItemNames(
        readNames: List<String>,
        items: List<ItemDescriptor>
    ): String? {
        if (readNames.isEmpty() || items.isEmpty()) return null
        val votes = mutableMapOf<String, Int>()
        for (raw in readNames) {
            val norm = ArabicNormalizer.normalizeArabic(raw)
            if (norm.isEmpty()) continue
            val hits = items.filter { it.normalizedName == norm || norm in it.aliasesNormalized }
            for (hit in hits) {
                votes[hit.sectionKey] = (votes[hit.sectionKey] ?: 0) + 1
            }
        }
        val maxVotes = votes.values.maxOrNull() ?: return null
        val winners = votes.filterValues { it == maxVotes }.keys
        return if (winners.size == 1) winners.first() else null
    }
}
