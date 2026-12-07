package com.elias.makhazen.domain.inventory

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.model.BatchDeduction
import com.elias.makhazen.domain.model.BatchInfo
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.FefoResult
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

object InventoryRules {

    fun effectiveLineQuantity(quantity: Int?, bonus: Int?): Int {
        val q = max(0, quantity ?: 0)
        val b = max(0, bonus ?: 0)
        return q + b
    }

    fun aggregateLinesByItem(lines: List<Pair<Long, Int>>): Map<Long, Int> {
        val result = linkedMapOf<Long, Int>()
        for ((itemId, qty) in lines) {
            result[itemId] = (result[itemId] ?: 0) + max(0, qty)
        }
        return result
    }

    /**
     * Deducts [requestedQty] using FEFO (oldest valid expiry date first).
     * Never touches hidden, zero/negative, or expired batches.
     * If [preferredExpiryDate] is specified and a matching valid batch exists, prioritizes it first
     * before falling back to remaining FEFO batches; never creates negative batches.
     */
    fun deductFefo(
        batches: List<BatchInfo>,
        requestedQty: Int,
        today: LocalDate = LocalDate.now(),
        preferredExpiryDate: String? = null
    ): FefoResult {
        val req = max(0, requestedQty)
        if (req == 0) return FefoResult(emptyList(), 0, 0)

        val prefParsed = ExpiryDateParser.parseExpiry(preferredExpiryDate)?.storedDate

        val eligible = batches
            .filter { batch ->
                !batch.isHidden &&
                    batch.quantity > 0 &&
                    !ExpiryDateParser.isExpired(batch.expiryDate, today)
            }
            .sortedWith(
                compareBy<BatchInfo> {
                    if (prefParsed != null && ExpiryDateParser.parseExpiry(it.expiryDate)?.storedDate == prefParsed) 0 else 1
                }
                    .thenBy { ExpiryDateParser.effectiveLocalDate(it.expiryDate) ?: LocalDate.MAX }
                    .thenBy { it.id }
            )

        var remaining = req
        val deductions = mutableListOf<BatchDeduction>()
        for (batch in eligible) {
            if (remaining <= 0) break
            val take = min(remaining, batch.quantity)
            if (take > 0) {
                deductions.add(
                    BatchDeduction(
                        batchId = batch.id,
                        expiryDate = batch.expiryDate,
                        quantity = take
                    )
                )
                remaining -= take
            }
        }

        val deducted = req - remaining
        return FefoResult(
            deductions = deductions,
            totalDeducted = deducted,
            unallocated = remaining
        )
    }

    fun expiredBatchQuantity(batches: List<BatchInfo>, today: LocalDate = LocalDate.now()): Int {
        return batches
            .filter { it.quantity > 0 && ExpiryDateParser.isExpired(it.expiryDate, today) }
            .sumOf { it.quantity }
    }

    /**
     * Salable balance = total balance - expired batch quantities.
     */
    fun salableStock(totalBalance: Int, batches: List<BatchInfo>, today: LocalDate = LocalDate.now()): Int {
        return totalBalance - expiredBatchQuantity(batches, today)
    }

    /**
     * An item whose entire positive balance is expired hides from main stock and moves to Expired view.
     */
    fun isFullyExpiredItem(totalBalance: Int, batches: List<BatchInfo>, today: LocalDate = LocalDate.now()): Boolean {
        val expiredQty = expiredBatchQuantity(batches, today)
        return totalBalance > 0 && expiredQty > 0 && salableStock(totalBalance, batches, today) <= 0
    }

    fun balanceDeltaForDocument(type: DocumentType, effectiveQty: Int): Int {
        val qty = max(0, effectiveQty)
        return when (type) {
            DocumentType.SALE, DocumentType.COMPENSATION, DocumentType.TRANSFER -> -qty
            DocumentType.RETURN -> qty
        }
    }

    /**
     * Computes updated batch quantities after restoring [deductions] back to their exact batches.
     */
    fun restoreBatchDeductions(
        currentBatches: Map<Long, Int>,
        deductions: List<BatchDeduction>
    ): Map<Long, Int> {
        val updated = currentBatches.toMutableMap()
        for (d in deductions) {
            updated[d.batchId] = (updated[d.batchId] ?: 0) + max(0, d.quantity)
        }
        return updated
    }
}
