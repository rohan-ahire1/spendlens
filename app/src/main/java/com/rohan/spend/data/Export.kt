package com.rohan.spend.data

import java.util.Locale

/** The payments as a CSV any spreadsheet opens the same way, whatever language the phone is in. */
fun exportCsv(txns: List<Txn>, catOf: (Txn) -> Cat, share: (Txn) -> Long, notes: Map<Long, String>): String = buildString {
    append("date,payee,amount,my_share,direction,category,channel,account,note\n")
    for (t in txns) {
        val cells = listOf(
            t.date().toString(), text(t.payee), money(t.amount), money(if (t.debit) share(t) else t.amount),
            if (t.debit) "out" else "in", t.let(catOf).label, t.channel.label, t.account ?: "", text(notes[t.id] ?: ""),
        )
        append(cells.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" }).append('\n')
    }
}

private fun money(paise: Long) = String.format(Locale.ROOT, "%.2f", paise / 100.0)

/** Payee names come from outside. A spreadsheet runs a cell that starts with one of these as a formula. */
private fun text(s: String) = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
