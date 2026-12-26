package io.github.ahanafy41.waraqa.domain

sealed class PageRangeResult {
    data class Valid(val pages: List<Int>) : PageRangeResult()
    data class Invalid(val messageAr: String) : PageRangeResult()
}

object PageRangeParser {
    private const val FIRST_PAGE = 1
    private const val ASCII_COMMA = ','
    private const val ARABIC_COMMA = '،'
    private const val RANGE_DELIMITER = '-'
    private const val ARABIC_ZERO = '\u0660'
    private const val ARABIC_NINE = '\u0669'
    private const val ERR_INVALID_TOTAL_PAGES = "عدد صفحات الكتاب غير صالح."
    private const val ERR_EMPTY_TOKEN = "صيغة نطاق الصفحات غير صالحة لوجود فاصلة زائدة."
    private const val ERR_NON_NUMERIC = "يرجى إدخال أرقام صفحات صحيحة فقط."
    private const val ERR_MALFORMED_RANGE = "صيغة نطاق الصفحات غير صالحة. استخدم مثالاً مثل: 1-5، 8."

    fun parse(expression: String?, totalPages: Int): PageRangeResult {
        if (totalPages < FIRST_PAGE) {
            return PageRangeResult.Invalid(ERR_INVALID_TOTAL_PAGES)
        }
        if (expression.isNullOrBlank()) {
            return PageRangeResult.Valid((FIRST_PAGE..totalPages).toList())
        }
        val normalized = normalizeDigits(expression)
        val collectedPages = sortedSetOf<Int>()
        for (rawToken in normalized.split(ASCII_COMMA, ARABIC_COMMA)) {
            val errorMessage = parseToken(rawToken, totalPages, collectedPages)
            if (errorMessage != null) {
                return PageRangeResult.Invalid(errorMessage)
            }
        }
        return PageRangeResult.Valid(collectedPages.toList())
    }

    private fun parseToken(rawToken: String, totalPages: Int, collectedPages: MutableSet<Int>): String? {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) {
            return ERR_EMPTY_TOKEN
        }
        val parts = trimmed.split(RANGE_DELIMITER)
        return when (parts.size) {
            1 -> parseSinglePage(parts[0], totalPages, collectedPages)
            2 -> parseRange(parts[0], parts[1], totalPages, collectedPages)
            else -> ERR_MALFORMED_RANGE
        }
    }

    private fun parseSinglePage(rawNumber: String, totalPages: Int, collectedPages: MutableSet<Int>): String? {
        val page = rawNumber.trim().toIntOrNull() ?: return ERR_NON_NUMERIC
        if (page !in FIRST_PAGE..totalPages) {
            return "رقم الصفحة ($page) خارج النطاق المسموح (من 1 إلى $totalPages)."
        }
        collectedPages.add(page)
        return null
    }

    private fun parseRange(
        rawStart: String,
        rawEnd: String,
        totalPages: Int,
        collectedPages: MutableSet<Int>,
    ): String? {
        val start = rawStart.trim().toIntOrNull() ?: return ERR_NON_NUMERIC
        val end = rawEnd.trim().toIntOrNull() ?: return ERR_NON_NUMERIC
        if (start !in FIRST_PAGE..totalPages || end !in FIRST_PAGE..totalPages) {
            return "نطاق الصفحات ($start-$end) خارج النطاق المسموح (من 1 إلى $totalPages)."
        }
        if (start > end) {
            return "نطاق الصفحات معكوس ($start-$end): رقم البداية أكبر من النهاية."
        }
        collectedPages.addAll(start..end)
        return null
    }

    private fun normalizeDigits(rawText: String): String {
        return buildString(rawText.length) {
            for (ch in rawText) {
                val mapped = if (ch in ARABIC_ZERO..ARABIC_NINE) ('0' + (ch - ARABIC_ZERO)) else ch
                append(mapped)
            }
        }
    }
}
