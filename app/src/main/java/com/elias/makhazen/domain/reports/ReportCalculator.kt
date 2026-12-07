package com.elias.makhazen.domain.reports

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.BatchInfo
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.MissingInvoiceResult
import com.elias.makhazen.domain.model.MovementType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.text.ArabicNormalizer
import java.time.LocalDate

object ReportCalculator {

    data class MovementRecord(
        val itemId: Long,
        val type: MovementType,
        val delta: Int,
        val unitPriceAtMovement: Double?,
        val timestampMillis: Long
    )

    data class ItemReportInput(
        val itemId: Long,
        val itemName: String,
        val sectionKey: String,
        val companyName: String?,
        val currentBalance: Int,
        val currentPrice: Double?,
        val batches: List<BatchInfo>
    )

    data class ItemMovementReportRow(
        val itemId: Long,
        val itemName: String,
        val sectionKey: String,
        val companyName: String?,
        val incomingQty: Int,
        val soldQty: Int,
        val soldValueAtMovement: Double,
        val compensationQty: Int,
        val transferOutQty: Int,
        val returnQty: Int,
        val endingBalance: Int,
        val expiredQty: Int,
        val earliestValidExpiry: String?
    )

    fun buildMovementReport(
        items: List<ItemReportInput>,
        movements: List<MovementRecord>,
        today: LocalDate = LocalDate.now()
    ): List<ItemMovementReportRow> {
        val byItem = movements.groupBy { it.itemId }
        return items.map { item ->
            val mvs = byItem[item.itemId].orEmpty()
            var incoming = 0
            var sold = 0
            var soldValue = 0.0
            var comp = 0
            var transferOut = 0
            var ret = 0

            for (mv in mvs) {
                when (mv.type) {
                    MovementType.INCOMING, MovementType.IMPORT_ADD, MovementType.IMPORT_REPLACE -> {
                        if (mv.delta > 0) incoming += mv.delta
                    }
                    MovementType.SALE -> {
                        val qty = -mv.delta
                        if (qty > 0) {
                            sold += qty
                            soldValue += qty * (mv.unitPriceAtMovement ?: 0.0)
                        }
                    }
                    MovementType.COMPENSATION -> {
                        val qty = -mv.delta
                        if (qty > 0) comp += qty
                    }
                    MovementType.TRANSFER_OUT -> {
                        val qty = -mv.delta
                        if (qty > 0) transferOut += qty
                    }
                    MovementType.RETURN_IN -> {
                        if (mv.delta > 0) ret += mv.delta
                    }
                    MovementType.STOCKTAKE_ADJUST,
                    MovementType.MANUAL_ADJUST,
                    MovementType.BATCH_RECONCILE,
                    MovementType.REVERSAL -> Unit
                }
            }

            val expiredQty = InventoryRules.expiredBatchQuantity(item.batches, today)
            val earliest = item.batches
                .filter { !it.isHidden && it.quantity > 0 && !ExpiryDateParser.isExpired(it.expiryDate, today) }
                .minByOrNull { ExpiryDateParser.effectiveLocalDate(it.expiryDate) ?: LocalDate.MAX }
                ?.expiryDate

            ItemMovementReportRow(
                itemId = item.itemId,
                itemName = item.itemName,
                sectionKey = item.sectionKey,
                companyName = item.companyName,
                incomingQty = incoming,
                soldQty = sold,
                soldValueAtMovement = soldValue,
                compensationQty = comp,
                transferOutQty = transferOut,
                returnQty = ret,
                endingBalance = item.currentBalance,
                expiredQty = expiredQty,
                earliestValidExpiry = earliest
            )
        }
    }

    data class CompanySummaryRow(
        val companyName: String,
        val itemCount: Int,
        val soldQtyCurrent: Int,
        val soldQtyPrevious: Int,
        val returnQtyCurrent: Int,
        val returnRatioPercent: Double,
        val stagnantCount: Int,
        val stockValue: Double,
        val highReturnAlert: Boolean,
        val stagnantAlert: Boolean,
        val suggestedCustomers: List<String>
    )

    fun buildCompanySummary(
        items: List<ItemReportInput>,
        currentMovements: List<MovementRecord>,
        previousMovements: List<MovementRecord>,
        customerSalesByCompany: Map<String, List<String>> = emptyMap(),
        returnHighlightThresholdPercent: Double = 15.0,
        today: LocalDate = LocalDate.now()
    ): List<CompanySummaryRow> {
        val currentByItem = currentMovements.groupBy { it.itemId }
        val prevByItem = previousMovements.groupBy { it.itemId }
        val grouped = items.groupBy { it.companyName?.ifBlank { "بدون شركة" } ?: "بدون شركة" }

        return grouped.map { (company, companyItems) ->
            var soldCurr = 0
            var soldPrev = 0
            var retCurr = 0
            var stagnant = 0
            var value = 0.0

            for (item in companyItems) {
                val cMvs = currentByItem[item.itemId].orEmpty()
                val pMvs = prevByItem[item.itemId].orEmpty()
                val itemSold = cMvs.filter { it.type == MovementType.SALE }.sumOf { (-it.delta).coerceAtLeast(0) }
                val itemPrevSold = pMvs.filter { it.type == MovementType.SALE }.sumOf { (-it.delta).coerceAtLeast(0) }
                val itemRet = cMvs.filter { it.type == MovementType.RETURN_IN }.sumOf { it.delta.coerceAtLeast(0) }

                soldCurr += itemSold
                soldPrev += itemPrevSold
                retCurr += itemRet

                val salable = InventoryRules.salableStock(item.currentBalance, item.batches, today)
                if (salable > 0 && itemSold == 0) {
                    stagnant++
                }
                if (item.currentBalance > 0 && item.currentPrice != null) {
                    value += item.currentBalance * item.currentPrice
                }
            }

            val ratio = if (soldCurr > 0) (retCurr.toDouble() / soldCurr.toDouble()) * 100.0
            else if (retCurr > 0) 100.0 else 0.0

            CompanySummaryRow(
                companyName = company,
                itemCount = companyItems.size,
                soldQtyCurrent = soldCurr,
                soldQtyPrevious = soldPrev,
                returnQtyCurrent = retCurr,
                returnRatioPercent = ratio,
                stagnantCount = stagnant,
                stockValue = value,
                highReturnAlert = ratio >= returnHighlightThresholdPercent && retCurr > 0,
                stagnantAlert = stagnant > 0 && soldCurr == 0,
                suggestedCustomers = customerSalesByCompany[company].orEmpty().take(5)
            )
        }.sortedByDescending { it.soldQtyCurrent }
    }

    data class ArchivedDocKey(
        val type: DocumentType,
        val sectionKey: String,
        val paymentType: PaymentType,
        val number: String
    )

    data class CancelledNumberEntry(
        val type: DocumentType,
        val sectionKey: String,
        val paymentType: PaymentType,
        val number: Long,
        val reason: String
    )

    fun findMissingInvoices(
        archivedDocs: List<ArchivedDocKey>,
        cancelled: List<CancelledNumberEntry>,
        sectionDisplayMap: Map<String, String>,
        rangeStartOverride: Long? = null,
        rangeEndOverride: Long? = null
    ): List<MissingInvoiceResult> {
        val grouped = archivedDocs.groupBy { Triple(it.type, it.sectionKey, it.paymentType) }
        val results = mutableListOf<MissingInvoiceResult>()

        for ((key, docs) in grouped) {
            val (type, sectionKey, paymentType) = key
            val numericPairs = docs.mapNotNull { doc ->
                val clean = ArabicNormalizer.toLatinDigits(doc.number).trim()
                clean.toLongOrNull()
            }.sorted()
            if (numericPairs.isEmpty()) continue

            val minNum = rangeStartOverride ?: numericPairs.first()
            val maxNum = rangeEndOverride ?: numericPairs.last()
            if (maxNum < minNum || (maxNum - minNum) > 50_000L) continue

            val existingSet = numericPairs.toHashSet()
            val cancelledMap = cancelled
                .filter { it.type == type && it.sectionKey == sectionKey && it.paymentType == paymentType }
                .associate { it.number to it.reason }

            val missing = mutableListOf<Long>()
            val ignored = linkedMapOf<Long, String>()

            for (n in minNum..maxNum) {
                if (n !in existingSet) {
                    val reason = cancelledMap[n]
                    if (reason != null) {
                        ignored[n] = reason
                    } else {
                        missing += n
                    }
                }
            }

            if (missing.isNotEmpty() || ignored.isNotEmpty()) {
                val secName = if (sectionKey.isBlank()) "عام" else (sectionDisplayMap[sectionKey] ?: sectionKey)
                val label = "${type.arabicLabel} - $secName - ${paymentType.arabicLabel}"
                results += MissingInvoiceResult(
                    groupLabel = label,
                    type = type,
                    sectionKey = sectionKey,
                    paymentType = paymentType,
                    minNumber = minNum,
                    maxNumber = maxNum,
                    missingNumbers = missing,
                    ignoredNumbers = ignored
                )
            }
        }
        return results
    }
}
