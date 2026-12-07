package com.elias.makhazen.domain.date

import com.elias.makhazen.domain.model.ExpiryDateInfo
import com.elias.makhazen.domain.text.ArabicNormalizer
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

object ExpiryDateParser {

    private val ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE

    fun parseExpiry(rawInput: String?): ExpiryDateInfo? {
        val raw = ArabicNormalizer.toLatinDigits(rawInput?.trim().orEmpty())
            .replace('/', '-')
            .replace('.', '-')
        if (raw.isEmpty()) return null

        // yyyy-MM-dd
        val fullRegex = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$")
        fullRegex.matchEntire(raw)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: return null
            val formatted = date.format(ISO_DATE)
            return ExpiryDateInfo(
                raw = rawInput?.trim().orEmpty(),
                storedDate = formatted,
                effectiveEndDate = formatted,
                isMonthOnly = false
            )
        }

        // yyyy-MM or yyyy-M
        val ymRegex = Regex("^(\\d{4})-(\\d{1,2})$")
        ymRegex.matchEntire(raw)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val ym = runCatching { YearMonth.of(y, mo) }.getOrNull() ?: return null
            val stored = "%04d-%02d".format(y, mo)
            val endDate = ym.atEndOfMonth().format(ISO_DATE)
            return ExpiryDateInfo(
                raw = rawInput?.trim().orEmpty(),
                storedDate = stored,
                effectiveEndDate = endDate,
                isMonthOnly = true
            )
        }

        // MM-yyyy or M-yyyy
        val myRegex = Regex("^(\\d{1,2})-(\\d{4})$")
        myRegex.matchEntire(raw)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return null
            val y = m.groupValues[2].toIntOrNull() ?: return null
            val ym = runCatching { YearMonth.of(y, mo) }.getOrNull() ?: return null
            val stored = "%04d-%02d".format(y, mo)
            val endDate = ym.atEndOfMonth().format(ISO_DATE)
            return ExpiryDateInfo(
                raw = rawInput?.trim().orEmpty(),
                storedDate = stored,
                effectiveEndDate = endDate,
                isMonthOnly = true
            )
        }

        // dd-MM-yyyy
        val dmyRegex = Regex("^(\\d{1,2})-(\\d{1,2})-(\\d{4})$")
        dmyRegex.matchEntire(raw)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val y = m.groupValues[3].toIntOrNull() ?: return null
            val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: return null
            val formatted = date.format(ISO_DATE)
            return ExpiryDateInfo(
                raw = rawInput?.trim().orEmpty(),
                storedDate = formatted,
                effectiveEndDate = formatted,
                isMonthOnly = false
            )
        }

        return null
    }

    fun effectiveLocalDate(expiryStr: String?): LocalDate? {
        val parsed = parseExpiry(expiryStr) ?: return null
        return runCatching { LocalDate.parse(parsed.effectiveEndDate, ISO_DATE) }.getOrNull()
    }

    /**
     * Same day of expiry is STILL valid; expired strictly when effectiveDate < today.
     */
    fun isExpired(expiryStr: String?, today: LocalDate = LocalDate.now()): Boolean {
        val eff = effectiveLocalDate(expiryStr) ?: return false
        return eff.isBefore(today)
    }

    fun isExpiringSoon(
        expiryStr: String?,
        today: LocalDate = LocalDate.now(),
        withinDays: Long = 90L
    ): Boolean {
        val eff = effectiveLocalDate(expiryStr) ?: return false
        return !eff.isBefore(today) && !eff.isAfter(today.plusDays(withinDays))
    }

    fun parseDocumentDate(rawInput: String?): LocalDate? {
        val raw = ArabicNormalizer.toLatinDigits(rawInput?.trim().orEmpty())
            .replace('/', '-')
            .replace('.', '-')
        if (raw.isEmpty()) return null
        val ymd = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$").matchEntire(raw)
        if (ymd != null) {
            val y = ymd.groupValues[1].toIntOrNull() ?: return null
            val m = ymd.groupValues[2].toIntOrNull() ?: return null
            val d = ymd.groupValues[3].toIntOrNull() ?: return null
            return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        }
        val dmy = Regex("^(\\d{1,2})-(\\d{1,2})-(\\d{4})$").matchEntire(raw)
        if (dmy != null) {
            val d = dmy.groupValues[1].toIntOrNull() ?: return null
            val m = dmy.groupValues[2].toIntOrNull() ?: return null
            val y = dmy.groupValues[3].toIntOrNull() ?: return null
            return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        }
        return null
    }
}
