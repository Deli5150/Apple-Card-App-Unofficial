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
        // Find the header row (skip any title lines above it).
        val headerIdx = rows.indexOfFirst { r -> r.any { it.contains("date", true) } && r.any { it.contains("amount", true) || it.contains("debit", true) } }
            .coerceAtLeast(0)
        val header = rows[headerIdx].map { it.trim().trim('"').lowercase() }
        fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOfFirst { it == n }.takeIf { it >= 0 } }
            ?: names.firstNotNullOfOrNull { n -> header.indexOfFirst { it.startsWith(n) }.takeIf { it >= 0 } } ?: -1
        val iDate = col("transaction date", "date", "posted date", "post date").let { if (it >= 0) it else header.indexOfFirst { h -> "date" in h && "clearing" !in h } }
        val iClear = col("clearing date", "posting date", "posted date").takeIf { it != iDate } ?: -1
        val iDesc = col("description", "details", "memo")
        val iMerchant = col("merchant", "payee", "name")
        val iCat = col("category")
        val iType = col("type", "transaction type")
        val iAmount = col("amount (usd)", "amount")
        val iDebit = col("debit")
        val iCredit = col("credit")
        if (iDate < 0 || (iAmount < 0 && iDebit < 0)) {
            throw CsvFormatException("This doesn't look like an Apple Card export (columns: ${header.joinToString()}).")
        }
        val body = rows.drop(headerIdx + 1)
        val out = body.mapIndexedNotNull { idx, r ->
            fun at(i: Int) = if (i in r.indices) r[i].trim() else ""
            val date = parseDate(at(iDate)) ?: parseDate(at(iClear)) ?: return@mapIndexedNotNull null
            val amount = (if (iAmount >= 0) parseMoney(at(iAmount)) else null)
                ?: run { // separate Debit / Credit columns
                    val d = parseMoney(at(iDebit)); val c = parseMoney(at(iCredit))
                    if (d == null && c == null) null else (d?.let { kotlin.math.abs(it) } ?: 0.0) - (c?.let { kotlin.math.abs(it) } ?: 0.0)
                } ?: return@mapIndexedNotNull null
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
        if (out.isEmpty() && body.isNotEmpty()) {
            // Explain the format without revealing anything: digits → 9, letters → a.
            val shape = body.first().joinToString(",").map { c -> when { c.isDigit() -> '9'; c.isLetter() -> 'a'; else -> c } }
                .joinToString("").take(140)
            throw CsvFormatException("0 of ${body.size} rows readable. Columns: ${header.joinToString()}. First row looks like: $shape")
        }
        return out
    }

    /** Apple's known 3% partners can be recognised by name; everything else is left unknown. */
    fun guessCashPercent(merchant: String, type: TxType): Int? {
        if (type != TxType.PURCHASE && type != TxType.INSTALLMENT) return null
        val m = merchant.lowercase()
        return if (m.startsWith("apple") || m == "apple") 3 else null
    }

    private fun prettify(s: String): String =
        if (s.length > 3 && s == s.uppercase()) s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else s

    private val dateFormats = listOf("MM/dd/yyyy", "M/d/yyyy", "yyyy-MM-dd", "yyyy/MM/dd", "MM/dd/yy", "M/d/yy", "MM-dd-yyyy", "yyyyMMdd")
        .map { DateTimeFormatter.ofPattern(it) }
    private val wordyFormats = listOf("MMM d, yyyy", "MMMM d, yyyy", "MMM d yyyy", "d MMM yyyy", "EEE, MMM d, yyyy")
        .map { DateTimeFormatter.ofPattern(it, java.util.Locale.US) }

    fun parseDate(s: String): LocalDate? {
        if (s.isBlank()) return null
        // "12/05/2026", "2026-12-05", "12/05/2026 10:31 AM", "2026-12-05T10:31:00Z"
        val t = s.trim().trim('"')
        // "Dec 5, 2026" / "December 5, 2026 10:31 AM": try month-name formats on the leading part first
        val wordy = Regex("""^([A-Za-z]{3,9},? )?[A-Za-z]{3,9}\.? \d{1,2},? \d{4}|^\d{1,2} [A-Za-z]{3,9} \d{4}""").find(t)?.value?.replace(".", "")
        if (wordy != null) for (f in wordyFormats) runCatching { return LocalDate.parse(wordy, f) }
        val d = t.split(' ', 'T').first()
        for (f in dateFormats) runCatching { return LocalDate.parse(d, f) }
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
