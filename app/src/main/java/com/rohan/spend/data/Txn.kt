package com.rohan.spend.data

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

enum class Channel(val label: String) { UPI("UPI"), CARD("Card"), BANK("Bank"), ATM("ATM") }

/** One money movement read from a bank SMS. Amounts are in paise. */
data class Txn(
    val id: Long,
    val time: Long,
    val amount: Long,
    val debit: Boolean,
    val payee: String,
    val payeeKey: String,
    val account: String?,
    val channel: Channel,
    val balance: Long?,
    val body: String,
    val sender: String,
    /** The user corrected the amount or the direction, so there's nothing left to doubt. */
    val fixed: Boolean = false,
) {
    val signed: Long get() = if (debit) -amount else amount

    // Every screen asks these of every payment, many times over, so each is worked out once.
    /** The day the message says the money moved, or the day it arrived when it doesn't say. */
    val day: LocalDate = dayOf(time).let { SmsParser.dateIn(body, it) ?: it }
    val yearMonth: YearMonth = YearMonth.of(day.year, day.monthValue)
    /** The category its text suggests, before the user's edits. Lives here so it outlasts each new [com.rohan.spend.ui.AppState]. */
    val auto: Cat by lazy(LazyThreadSafetyMode.PUBLICATION) { Categorizer.auto(this) }
    /** "USD 11.80" when the bank gave no rupee amount and [amount] is our estimate. */
    val estimatedFrom: String? by lazy(LazyThreadSafetyMode.PUBLICATION) { if (fixed) null else SmsParser.estimatedFrom(body) }
}

/** ₹1,20,966 style grouping. */
fun inr(paise: Long, signed: Boolean = false): String {
    val rupees = (abs(paise) + 50) / 100
    val sign = when {
        !signed -> if (paise < 0) "−" else ""
        paise < 0 -> "−"
        else -> "+"
    }
    return "$sign₹${groupIndian(rupees)}"
}

fun groupIndian(n: Long): String {
    val s = n.toString()
    if (s.length <= 3) return s
    val last = s.takeLast(3)
    var rest = s.dropLast(3)
    val parts = ArrayList<String>()
    while (rest.length > 2) {
        parts.add(0, rest.takeLast(2))
        rest = rest.dropLast(2)
    }
    if (rest.isNotEmpty()) parts.add(0, rest)
    return parts.joinToString(",") + "," + last
}

/** ₹42k, ₹1.2L */
fun inrShort(paise: Long): String {
    val r = abs(paise) / 100.0
    val sign = if (paise < 0) "−" else ""
    return when {
        // Rounded, not cut: ₹1,975 reads as ₹2k, and anything that would round to 100k is a lakh.
        r >= 99_500 -> sign + "₹" + trim(r / 100_000) + "L"
        r >= 1_000 -> sign + "₹" + Math.round(r / 1_000) + "k"
        else -> sign + "₹" + r.toLong()
    }
}

private fun trim(d: Double): String {
    val s = String.format(java.util.Locale.US, "%.1f", d)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}

private val refRe = Regex("""(?:\bref(?:erence)?|refno|\brrn|\butr|\btxn ?id|\bupi)[\s.:#]*(?:no\.?[\s:]*)?([A-Za-z0-9]*\d[A-Za-z0-9]{5,})|UPI/(?:P2[AM]|CR|DR)/(\d{6,})""", RegexOption.IGNORE_CASE)

/** The bank's reference number from the message, when it has one. */
val Txn.ref: String? get() = refRe.find(body)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
