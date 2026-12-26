package com.rohan.spend.data

import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong

private const val DAY_MS = 24L * 3600 * 1000

/**
 * Ties refunds back to the payment they undo, so the money comes off that payment's
 * category and month instead of showing up as money in.
 *
 * A refund we can't place stays as money in: guessing a payment to take it off would
 * bend some category's numbers more than leaving it out of spending does.
 */
object Refunds {
    const val DAYS = 60L

    /** Refund id → id of the payment it gives money back for. */
    fun match(txns: List<Txn>, isRefund: (Txn) -> Boolean): Map<Long, Long> {
        val debits = txns.filter { it.debit }
        val left = HashMap<Long, Long>()
        val out = HashMap<Long, Long>()
        for (r in txns.filter { !it.debit && isRefund(it) }.sortedBy { it.time }) {
            val pool = debits.filter { it.time in (r.time - DAYS * DAY_MS)..r.time && (left[it.id] ?: it.amount) >= r.amount }
            val named = pool.filter { samePayee(it, r) }
            // Many reversal SMS name no one; then only a lone payment of the same amount on the same account will do.
            val pick = named.ifEmpty { listOfNotNull(pool.singleOrNull { it.amount == r.amount && it.account != null && it.account == r.account }) }
                .maxWithOrNull(compareBy<Txn>({ it.amount == r.amount }, { it.time })) ?: continue
            out[r.id] = pick.id
            left[pick.id] = (left[pick.id] ?: pick.amount) - r.amount
        }
        return out
    }

    private val generic = setOf(
        "money", "payment", "refund", "refunded", "reversal", "reversed", "cashback", "from", "bank", "upi", "the", "and",
        "your", "account", "card", "credit", "debit", "transfer", "received", "towards", "for", "neft", "imps", "via", "ref",
    )

    private val nonLetters = Regex("[^a-z]+")
    // Matching compares each refund with every recent payment, so the same few payee names come up thousands of times.
    private val wordsOf = ConcurrentHashMap<String, Set<String>>()

    private fun words(s: String) = wordsOf.getOrPut(s) { s.lowercase().split(nonLetters).filter { it.length >= 3 && it !in generic }.toSet() }

    fun samePayee(a: Txn, b: Txn): Boolean =
        (a.payeeKey == b.payeeKey && words(a.payeeKey).isNotEmpty()) || words(a.payee).any { it in words(b.payee) }

    /**
     * What a payment really cost: [mine] if it was split, else the whole [amount], scaled down by
     * whatever was [refunded], since a refund shrinks everyone's share alike.
     */
    fun net(amount: Long, mine: Long?, refunded: Long): Long {
        if (amount <= 0) return 0
        val kept = (amount - refunded).coerceIn(0, amount)
        return ((mine ?: amount).toDouble() * kept / amount).roundToLong()
    }
}

/** Money moved between the user's own accounts: not spending and not income. */
object Transfers {
    /**
     * IMPS and UPI between your own banks land within seconds; NEFT goes out in half-hourly
     * batches. Two hours covers a slow NEFT plus late SMS while keeping chance matches rare.
     */
    const val WINDOW_MS = 2 * 3600 * 1000L

    /**
     * Pairs a debit on one account with a credit of the same amount on a different account
     * within [WINDOW_MS]. Card lines and cash are left out: a card credit is a refund or bill
     * payment, not a transfer. Either side for which [skip] says yes is left out too.
     * Returns id → the other side, both ways round.
     */
    fun find(txns: List<Txn>, skip: (Txn) -> Boolean = { false }): Map<Long, Long> {
        val credits = txns.filter { !it.debit && it.account != null && it.channel != Channel.CARD && !skip(it) }.groupBy { it.amount }
        val out = HashMap<Long, Long>()
        for (d in txns.filter { it.debit && it.account != null && it.channel != Channel.CARD && it.channel != Channel.ATM && !skip(it) }.sortedBy { it.time }) {
            val c = credits[d.amount].orEmpty()
                .filter { it.id !in out && it.account != d.account && abs(it.time - d.time) <= WINDOW_MS }
                .minByOrNull { abs(it.time - d.time) } ?: continue
            out[d.id] = c.id
            out[c.id] = d.id
        }
        return out
    }
}

/** The same payment told twice: some banks send a second SMS, or one from the card and one from UPI. */
object Dupes {
    const val DAYS = 3L

    /**
     * Ids of the later copies. A copy has the same bank reference, amount and direction. The two sides of a move
     * between accounts share a reference as well, so money out is never matched with money in.
     */
    fun find(txns: List<Txn>): Set<Long> {
        val out = HashSet<Long>()
        txns.filter { it.ref != null }.groupBy { Triple(it.ref!!.uppercase(), it.amount, it.debit) }.values.forEach { same ->
            var kept: Txn? = null
            for (t in same.sortedWith(compareBy({ it.time }, { it.id }))) {
                val k = kept
                if (k != null && t.time - k.time <= DAYS * DAY_MS) out += t.id else kept = t
            }
        }
        return out
    }
}

/**
 * Finds pay that no message calls a salary: the same payer, about the same amount, around the same day,
 * month after month.
 */
object Salary {
    const val MIN = 15_000_00L
    private const val MONTHS = 3
    private const val DAYS_APART = 4

    fun find(txns: List<Txn>): Set<Long> {
        val money = txns.filter { !it.debit && it.auto == Cat.RECEIVED && it.amount >= MIN && it.payee != "Money In" }
        val newest = money.maxOfOrNull { it.yearMonth } ?: return emptySet()
        val out = HashSet<Long>()
        money.groupBy { it.payeeKey }.values.forEach { l ->
            val recent = l.filter { it.yearMonth > newest.minusMonths(6) }
            if (recent.size < MONTHS) return@forEach
            val amount = recent.map { it.amount }.sorted()[recent.size / 2]
            fun steady(t: Txn) = abs(t.amount - amount) <= amount / 4
            // The pay day most of the others agree with. Pay on the 31st one month and the 1st the next is one day apart.
            val day = recent.filter(::steady).maxByOrNull { d -> recent.count { steady(it) && apart(d, it) <= DAYS_APART } }?.day ?: return@forEach
            val fits = l.filter { steady(it) && apart(day.dayOfMonth, it.day.dayOfMonth) <= DAYS_APART }
            if (fits.filter { it.yearMonth > newest.minusMonths(6) }.distinctBy { payMonth(it) }.size >= MONTHS) out += fits.map { it.id }
        }
        return out
    }

    /** Pay sent on the 31st and pay sent on the 1st belong to two different months, not one. */
    private fun payMonth(t: Txn) = YearMonth.from(t.day.plusDays(DAYS_APART + 1L))
    private fun apart(a: Txn, b: Txn) = apart(a.day.dayOfMonth, b.day.dayOfMonth)
    private fun apart(a: Int, b: Int) = abs(a - b).let { minOf(it, 31 - it) }
}

/** A payment shared with others. [people] counts you too; 0 means you typed your own share. */
data class Split(val people: Int, val mine: Long) {
    /** What one other person owes: an even share, or all the rest when there's no head count. */
    fun share(amount: Long): Long = (amount - mine) / maxOf(1, people - 1)

    companion object {
        fun even(amount: Long, people: Int) = Split(people, (amount.toDouble() / people).roundToLong())
    }
}

object Splits {
    const val DAYS = 30L

    /** People round when they pay back, so within ₹10 or 5%, whichever is more. */
    fun near(paid: Long, due: Long) = abs(paid - due) <= maxOf(10_00, due / 20)

    /** What the others still owe: their part of the payment, less refunds and anything paid back. */
    fun owed(amount: Long, split: Split, refunded: Long, paidBack: Long): Long =
        (Refunds.net(amount, amount - split.mine, refunded) - paidBack).coerceAtLeast(0)

    /** Credits in the [DAYS] after [t] that look like someone paying back one share, or all that's left. */
    fun candidates(t: Txn, split: Split, owed: Long, credits: List<Txn>): List<Txn> {
        if (owed <= 0) return emptyList()
        val share = split.share(t.amount)
        return credits.filter {
            !it.debit && it.time > t.time && it.time <= t.time + DAYS * DAY_MS &&
                (near(it.amount, share) || near(it.amount, owed)) && (it.amount <= owed || near(it.amount, owed))
        }.sortedBy { it.time }
    }
}
