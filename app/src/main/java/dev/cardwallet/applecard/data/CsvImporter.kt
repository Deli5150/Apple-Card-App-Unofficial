package dev.cardwallet.applecard.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Parses the CSV produced by "Export Transactions" on card.apple.com (and in Wallet).
 * Expected header (column order is not assumed):
 *   Transaction Date, Clearing Date, Description, Merchant, Category, Type, Amount (USD), Purchased By
 */
object CsvImporter {

    class CsvFormatException(msg: String) : Exception(msg)

    fun parse(text: String): List<Transaction> {
        val rows = parseRows(text.removePrefix("﻿")).filter { r -> r.any { it.isNotBlank() } }
        if (rows.isEmpty()) throw CsvFormatException("The file is empty.")
        val header = rows.first().map { it.trim().lowercase() }
        fun col(vararg names: String) = header.indexOfFirst { h -> names.any { h.startsWith(it) } }
        val iDate = col("transaction date", "date")
        val iClear = col("clearing date")
        val iDesc = col("description")
        val iMerchant = col("merchant")
        val iCat = col("category")
        val iType = col("type")
        val iAmount = col("amount")
        if (iDate < 0 || iAmount < 0) {
            throw CsvFormatException("This doesn't look like an Apple Card export (no Transaction Date / Amount columns).")
        }
        return rows.drop(1).mapIndexedNotNull { idx, r ->
            fun at(i: Int) = if (i in r.indices) r[i].trim() else ""
            val date = parseDate(at(iDate)) ?: parseDate(at(iClear)) ?: return@mapIndexedNotNull null
            val amount = parseMoney(at(iAmount)) ?: return@mapIndexedNotNull null
            val rawType = at(iType).lowercase()
            val merchant = at(iMerchant).ifEmpty { at(iDesc) }.ifEmpty { "Unknown" }
            val type = when {
                "payment" in rawType -> TxType.PAYMENT
                "installment" in rawType -> TxType.INSTALLMENT
                "interest" in rawType -> TxType.INTEREST
                "fee" in rawType -> TxType.FEE
                "daily cash" in rawType -> TxType.DAILY_CASH
                "adjust" in rawType -> TxType.ADJUSTMENT
                "credit" in rawType || "refund" in rawType || "return" in rawType -> if (amount < 0) TxType.REFUND else TxType.CREDIT
                amount < 0 -> TxType.CREDIT
                else -> TxType.PURCHASE
            }
            val clearingBlank = iClear >= 0 && at(iClear).isEmpty()
            val method = if (type == TxType.INSTALLMENT) PayMethod.INSTALLMENTS else PayMethod.UNKNOWN
            Transaction(
                id = "csv-${date}-${idx}-${merchant.hashCode()}-${amount}",
                epochMillis = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                merchant = prettify(merchant),
                description = at(iDesc).ifEmpty { merchant },
                amount = amount,
                type = type,
                category = if (type == TxType.PURCHASE || type == TxType.INSTALLMENT) Category.fromApple(at(iCat)) else Category.OTHER,
                pending = clearingBlank,
                method = method,
                cashPercent = guessCashPercent(merchant, type),
                source = "csv",
            )
        }.sortedByDescending { it.epochMillis }
    }

    /** Apple's known 3% partners can be recognised by name; everything else is left unknown. */
    fun guessCashPercent(merchant: String, type: TxType): Int? {
        if (type != TxType.PURCHASE && type != TxType.INSTALLMENT) return null
        val m = merchant.lowercase()
        return if (m.startsWith("apple") || m == "apple") 3 else null
    }

    private fun prettify(s: String): String =
        if (s.length > 3 && s == s.uppercase()) s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else s

    private val dateFormats = listOf("MM/dd/yyyy", "M/d/yyyy", "yyyy-MM-dd", "MM/dd/yy", "M/d/yy").map { DateTimeFormatter.ofPattern(it) }

    fun parseDate(s: String): LocalDate? {
        if (s.isBlank()) return null
        for (f in dateFormats) runCatching { return LocalDate.parse(s.trim(), f) }
        return null
    }

    fun parseMoney(s: String): Double? {
        var t = s.trim()
        if (t.isEmpty()) return null
        val parens = t.startsWith("(") && t.endsWith(")")
        t = t.replace("[,$()\\s]".toRegex(), "").replace("USD", "")
        val v = t.toDoubleOrNull() ?: return null
        return if (parens) -v else v
    }

    /** RFC-4180-ish CSV reader (quoted fields, escaped quotes, CRLF). */
    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else inQuotes = false
                } else field.append(c)
            } else when (c) {
                '"' -> inQuotes = true
                ',' -> { row.add(field.toString()); field.clear() }
                '\r' -> {}
                '\n' -> { row.add(field.toString()); field.clear(); rows.add(row); row = mutableListOf() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }
}
