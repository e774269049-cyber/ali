package com.elias.makhazen.domain.stocktake

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.BalanceIntegrityIssue
import com.elias.makhazen.domain.model.BatchInfo
import com.elias.makhazen.domain.model.BatchIntegrityIssue
import com.elias.makhazen.domain.model.StocktakeLineStatus
import com.elias.makhazen.domain.model.StocktakeScope
import java.time.LocalDate

object StocktakeCalculator {

    fun variance(countedQty: Int, systemQtyAtCount: Int): Int = countedQty - systemQtyAtCount

    fun lineStatus(countedQty: Int?, systemQtyAtCount: Int): StocktakeLineStatus {
        if (countedQty == null) return StocktakeLineStatus.UNCOUNTED
        val diff = variance(countedQty, systemQtyAtCount)
        return when {
            diff == 0 -> StocktakeLineStatus.MATCHED
            diff < 0 -> StocktakeLineStatus.SHORTAGE
            else -> StocktakeLineStatus.SURPLUS
        }
    }

    /**
     * Variance-based settlement: New balance = Current balance + (Counted - SystemAtCount).
     */
    fun settledBalance(currentBalance: Int, countedQty: Int, systemQtyAtCount: Int): Int {
        return currentBalance + (countedQty - systemQtyAtCount)
    }

    fun hasMovedSinceCount(currentSystemQty: Int, systemQtyAtCount: Int): Boolean {
        return currentSystemQty != systemQtyAtCount
    }

    fun systemQtyForScope(
        totalBalance: Int,
        batches: List<BatchInfo>,
        scope: StocktakeScope,
        today: LocalDate = LocalDate.now()
    ): Int {
        return when (scope) {
            StocktakeScope.ALL -> totalBalance
            StocktakeScope.NON_EXPIRED -> InventoryRules.salableStock(totalBalance, batches, today)
            StocktakeScope.EXPIRED_ONLY -> InventoryRules.expiredBatchQuantity(batches, today)
        }
    }

    data class ItemSnapshot(
        val itemId: Long,
        val itemName: String,
        val sectionKey: String,
        val balance: Int,
        val batches: List<BatchInfo>,
        val movementSum: Int
    )

    fun detectBatchIntegrityIssues(items: List<ItemSnapshot>): List<BatchIntegrityIssue> {
        return items.mapNotNull { item ->
            val sum = item.batches.sumOf { it.quantity }
            if (sum != item.balance) {
                BatchIntegrityIssue(
                    itemId = item.itemId,
                    itemName = item.itemName,
                    sectionKey = item.sectionKey,
                    itemBalance = item.balance,
                    batchSum = sum
                )
            } else null
        }
    }

    fun detectBalanceIntegrityIssues(items: List<ItemSnapshot>): List<BalanceIntegrityIssue> {
        return items.mapNotNull { item ->
            if (item.movementSum != item.balance) {
                BalanceIntegrityIssue(
                    itemId = item.itemId,
                    itemName = item.itemName,
                    sectionKey = item.sectionKey,
                    currentBalance = item.balance,
                    movementSum = item.movementSum
                )
            } else null
        }
    }

    fun filterForBatchStocktake(
        batches: List<BatchInfo>,
        includeExpired: Boolean,
        today: LocalDate = LocalDate.now()
    ): List<BatchInfo> {
        return batches.filter { b ->
            !b.isHidden && (includeExpired || !ExpiryDateParser.isExpired(b.expiryDate, today))
        }.sortedBy { ExpiryDateParser.effectiveLocalDate(it.expiryDate) ?: LocalDate.MAX }
    }
}
