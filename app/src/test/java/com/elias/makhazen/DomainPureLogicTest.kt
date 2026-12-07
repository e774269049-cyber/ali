package com.elias.makhazen

import com.elias.makhazen.domain.calculator.ExpressionEvaluator
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.matching.ItemMatcher
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.ocr.ExtractionMerger
import com.elias.makhazen.domain.reports.ReportCalculator
import com.elias.makhazen.domain.stocktake.StocktakeCalculator
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.domain.validation.DocumentValidator
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DomainPureLogicTest {

    @Test
    fun `arabic normalizer unifies hamzas taa marbuta yaa tashkeel and digits`() {
        val raw = "أَمُوكْسِيسِيلِينْ ٥٠٠ ملغ شركة الحياة"
        val expected = "اموكسيسيلين 500 ملغ شركه الحياه"
        assertEquals(expected, ArabicNormalizer.normalizeArabic(raw))
        assertEquals("12345.67", ArabicNormalizer.toLatinDigits("١٢٣٤٥٫٦٧"))
    }

    @Test
    fun `arabic normalizer detects spelling alerts`() {
        val known = listOf(1L to "أموكسيسيلين 500", 2L to "باراسيتامول 500")
        val alerts = ArabicNormalizer.findSpellingAlerts("اموكسسيلين 500", known)
        assertTrue(alerts.any { it.first == 1L })
    }

    @Test
    fun `item matcher handles exact alias fuzzy new and ambiguous`() {
        val descriptors = listOf(
            ItemMatcher.ItemDescriptor(1L, "sec_a", "أموكسيسيلين 500", ArabicNormalizer.normalizeArabic("أموكسيسيلين 500"), listOf("اموكسل 500")),
            ItemMatcher.ItemDescriptor(2L, "sec_a", "أوغمنتين 1000", ArabicNormalizer.normalizeArabic("أوغمنتين 1000")),
            ItemMatcher.ItemDescriptor(3L, "sec_b", "أموكسيسيلين 500", ArabicNormalizer.normalizeArabic("أموكسيسيلين 500"))
        )

        val exactAlias = ItemMatcher.matchItem("أموكسل ٥٠٠", "sec_a", descriptors)
        assertEquals(MatchStatus.EXACT, exactAlias.status)
        assertEquals(1L, exactAlias.matchedItemId)

        val ambiguousAcrossSections = ItemMatcher.matchItem("اموكسيسيلين 500", null, descriptors)
        assertEquals(MatchStatus.AMBIGUOUS, ambiguousAcrossSections.status)

        val fuzzy = ItemMatcher.matchItem("اوغمنتين 1000 ملغ", "sec_a", descriptors)
        assertEquals(MatchStatus.FUZZY, fuzzy.status)
        assertEquals(2L, fuzzy.matchedItemId)

        val newItem = ItemMatcher.matchItem("دواء غير موجود نهائيا", "sec_a", descriptors)
        assertEquals(MatchStatus.NEW, newItem.status)
    }

    @Test
    fun `fefo deducts oldest valid first skips hidden and expired and respects same day`() {
        val today = LocalDate.of(2026, 6, 15)
        val batches = listOf(
            BatchInfo(1L, 10L, "2026-06-14", 50, isHidden = false), // expired yesterday
            BatchInfo(2L, 10L, "2026-06-15", 5, isHidden = false),  // expires today -> STILL valid!
            BatchInfo(3L, 10L, "2026-07", 10, isHidden = true),     // hidden -> skip
            BatchInfo(4L, 10L, "2026-08", 8, isHidden = false)      // valid
        )

        val result = InventoryRules.deductFefo(batches, 20, today)
        assertEquals(13, result.totalDeducted)
        assertEquals(7, result.unallocated) // never creates negative batch
        assertEquals(2, result.deductions.size)
        assertEquals(2L, result.deductions[0].batchId)
        assertEquals(5, result.deductions[0].quantity)
        assertEquals(4L, result.deductions[1].batchId)
        assertEquals(8, result.deductions[1].quantity)

        // Salable stock = totalBalance(73) - expired(50) = 23
        assertEquals(23, InventoryRules.salableStock(73, batches, today))
        assertTrue(InventoryRules.isFullyExpiredItem(50, listOf(batches[0]), today))
    }

    @Test
    fun `expiry parser converts month-only to end of month and preserves full date`() {
        val ym = ExpiryDateParser.parseExpiry("2026-02")!!
        assertTrue(ym.isMonthOnly)
        assertEquals("2026-02", ym.storedDate)
        assertEquals("2026-02-28", ym.effectiveEndDate)

        val full = ExpiryDateParser.parseExpiry("2026-02-10")!!
        assertFalse(full.isMonthOnly)
        assertEquals("2026-02-10", full.storedDate)
        assertEquals("2026-02-10", full.effectiveEndDate)
    }

    @Test
    fun `extraction merger trusts pass 1 and flags pass 2 differences`() {
        val pass1 = ExtractedDocument(
            documentType = "مبيعات أدوية",
            sectionName = "أدوية",
            documentNumber = "١٠٥",
            date = "2026-06-15",
            lines = listOf(ExtractedLine("بنادول", 10, 2, "2027-01", yPosition = 0.2))
        )
        val pass2 = ExtractedDocument(
            documentType = "مبيعات أدوية",
            sectionName = "أدوية",
            documentNumber = "105",
            date = "2026-06-15",
            lines = listOf(
                ExtractedLine("بنادول", 12, 2, "2027-01", yPosition = 0.2),
                ExtractedLine("فيتامين سي", 4, 0, "2027-03", yPosition = 0.4)
            )
        )
        val merged = ExtractionMerger.merge(pass1, pass2)
        assertEquals(DocumentType.SALE, merged.documentType)
        assertEquals("105", merged.documentNumber)
        assertEquals(2, merged.lines.size)
        assertEquals(10, merged.lines[0].quantity) // Pass 1 authoritative
        assertTrue(merged.lines[0].warnings.any { it.contains("اختلاف الكمية") })
        assertTrue(merged.lines[1].warnings.any { it.contains("القراءة الثانية فقط") })
    }

    @Test
    fun `document validator returns blocking errors and non-blocking warnings`() {
        val draft = DocumentValidator.DocumentDraft(
            type = DocumentType.SALE,
            sectionKey = "sec_1",
            number = "10",
            date = "2026-06-15",
            paymentType = PaymentType.CASH,
            customerCode = "",
            customerName = "", // triggers cash-no-name warning
            receivingBranch = "",
            tempNoticeNumber = "",
            lines = listOf(
                DocumentValidator.LineDraft(
                    readName = "بنادول",
                    matchedItemId = 1L,
                    matchStatus = MatchStatus.FUZZY, // warning
                    quantity = 10,
                    bonus = 0,
                    expiryDate = null, // warning: outgoing without expiry
                    currentItemBalance = 4 // warning: negative after save
                )
            )
        )
        val res = DocumentValidator.validate(
            draft,
            DocumentValidator.ValidationContext(today = LocalDate.of(2026, 6, 15))
        )
        assertTrue(res.canSave)
        assertFalse(res.canAutoSave)
        assertTrue(res.warnings.any { it.code == "CASH_NO_CUSTOMER_NAME" })
        assertTrue(res.warnings.any { it.code == "NEGATIVE_BALANCE" })
        assertTrue(res.warnings.any { it.code == "OUTGOING_NO_EXPIRY" })

        val errorDraft = draft.copy(number = "", lines = emptyList())
        val errRes = DocumentValidator.validate(errorDraft, DocumentValidator.ValidationContext())
        assertFalse(errRes.canSave)
        assertTrue(errRes.errors.any { it.code == "MISSING_NUMBER" })
        assertTrue(errRes.errors.any { it.code == "NO_LINES" })
    }

    @Test
    fun `stocktake calculator computes variance and settles by difference`() {
        assertEquals(-3, StocktakeCalculator.variance(countedQty = 17, systemQtyAtCount = 20))
        // If balance changed from 20 to 18 after counting, new balance = 18 + (17 - 20) = 15
        assertEquals(15, StocktakeCalculator.settledBalance(currentBalance = 18, countedQty = 17, systemQtyAtCount = 20))
        assertTrue(StocktakeCalculator.hasMovedSinceCount(18, 20))
    }

    @Test
    fun `report calculator finds missing invoices and respects ignored numbers`() {
        val docs = listOf(
            ReportCalculator.ArchivedDocKey(DocumentType.SALE, "sec_1", PaymentType.CASH, "1"),
            ReportCalculator.ArchivedDocKey(DocumentType.SALE, "sec_1", PaymentType.CASH, "2"),
            ReportCalculator.ArchivedDocKey(DocumentType.SALE, "sec_1", PaymentType.CASH, "5")
        )
        val cancelled = listOf(
            ReportCalculator.CancelledNumberEntry(DocumentType.SALE, "sec_1", PaymentType.CASH, 3L, "ورقة تالفة")
        )
        val missing = ReportCalculator.findMissingInvoices(docs, cancelled, mapOf("sec_1" to "أدوية"))
        assertEquals(1, missing.size)
        assertEquals(listOf(4L), missing[0].missingNumbers)
        assertEquals("ورقة تالفة", missing[0].ignoredNumbers[3L])
    }

    @Test
    fun `expression evaluator handles big decimal arithmetic and parentheses`() {
        val r1 = ExpressionEvaluator.evaluate("(10 + 5) × 2 ÷ 4") as ExpressionEvaluator.EvalResult.Success
        assertEquals("7.5", r1.formatted)
        val r2 = ExpressionEvaluator.evaluate("200 × 15%") as ExpressionEvaluator.EvalResult.Success
        assertEquals("30", r2.formatted)
        val rErr = ExpressionEvaluator.evaluate("5 ÷ 0")
        assertTrue(rErr is ExpressionEvaluator.EvalResult.Error)
    }
}
