package com.rohan.spend.data

/** A piece of a bank message that a payment's details came from. */
enum class Part(val label: String) { AMOUNT("Amount"), PAYEE("Paid to"), ACCOUNT("Account"), DATE("Date"), BALANCE("Balance") }

data class Mark(val part: Part, val range: IntRange)

/** Finds where in the message each detail of a payment was read, so the user can see it for themselves. */
object Reading {
    private val number = Regex("""\d[\d,]*(?:\.\d+)?""")

    /** [t] as it was read, before any fix of the user's. In message order, never overlapping. */
    fun marks(t: Txn): List<Mark> {
        val out = ArrayList<Mark>()
        fun add(part: Part, r: IntRange?) {
            if (r == null || r.isEmpty() || out.any { it.range.first <= r.last && r.first <= it.range.last }) return
            out += Mark(part, r)
        }
        add(Part.AMOUNT, t.estimatedFrom?.let { find(t.body, it.split(' ')) } ?: money(t.body, t.amount))
        t.balance?.let { b -> add(Part.BALANCE, money(t.body, b, last = true)) }
        add(Part.DATE, SmsParser.dateRange(t.body, dayOf(t.time)))
        t.account?.let { a -> add(Part.ACCOUNT, Regex("""(?<![\dA-Za-z])[xX*]*${Regex.escape(a)}(?!\d)""").find(t.body)?.range) }
        add(Part.PAYEE, find(t.body, t.payee.split(' ')))
        return out.sortedBy { it.range.first }
    }

    /** The number worth [paise], with its "Rs." or "INR" when it has one. */
    private fun money(body: String, paise: Long, last: Boolean = false): IntRange? {
        val hits = number.findAll(body).filter { m ->
            m.value.replace(",", "").toBigDecimalOrNull()?.movePointRight(2)?.compareTo(paise.toBigDecimal()) == 0
        }.map { m ->
            val sign = Regex("""(?:rs\.?|inr|₹)[\s:]*$""", RegexOption.IGNORE_CASE).find(body.substring(0, m.range.first))
            (sign?.range?.first ?: m.range.first)..m.range.last to (sign != null)
        }.toList()
        val best = hits.filter { it.second }.ifEmpty { hits }
        return (if (last) best.lastOrNull() else best.firstOrNull())?.first
    }

    /** [words] in order. Names are tidied for show, so a dropped "India" or "Pvt" may sit between two of them. */
    private fun find(body: String, words: List<String>): IntRange? {
        val w = words.filter { it.isNotBlank() }.map(Regex::escape)
        if (w.isEmpty()) return null
        return Regex(w.joinToString("""[\W_\d]*(?:\w+[\W_]+)?"""), RegexOption.IGNORE_CASE).find(body)?.range
    }
}
