package com.rohan.spend.data

import kotlin.math.abs

/** Why a payment is worth a second look. */
enum class Doubt {
    /** The bank gave dollars or euros only, so the rupee figure is ours. */
    ESTIMATE,
    /** Far bigger than anything else paid lately, and no balance backs it up. */
    BIG,
    /** The bank's own balance before and after says a different amount moved. */
    BALANCE,
}

/** Money the balances say moved on [account] between two messages, with no message for it. Negative is money out. */
data class Gap(val account: String, val before: Txn, val after: Txn, val amount: Long)

/** How the readings hold up against the balances banks put in their messages. */
data class Audit(
    val doubts: Map<Long, Doubt>,
    val gaps: List<Gap>,
    /** Payments whose amount the balance either side of them agrees with. */
    val proven: Set<Long>,
)

object Checks {
    const val BIG_FROM = 50_000_00L
    private const val DAY_MS = 24L * 3600 * 1000

    fun audit(txns: List<Txn>): Audit {
        val doubts = HashMap<Long, Doubt>()
        val gaps = ArrayList<Gap>()
        val proven = HashSet<Long>()
        txns.filter { it.account != null && it.channel != Channel.CARD }.groupBy { it.account to it.sender.substringAfter('-').take(5) }.values.forEach { l ->
            var last: Txn? = null
            val between = ArrayList<Txn>()
            for (t in l.sortedWith(compareBy({ it.time }, { it.id }))) {
                between += t
                val now = t.balance ?: continue
                val was = last?.balance
                if (was != null) {
                    val moved = now - was
                    val read = between.sumOf { it.signed }
                    val off = moved - read
                    // Banks round balances, so a rupee either way is agreement.
                    if (abs(off) <= 100) proven += between.map { it.id }
                    else if (t.fixed) Unit
                    else if (between.size == 1 && abs(moved) < t.amount && (moved < 0) == t.debit) doubts[t.id] = Doubt.BALANCE
                    else gaps += Gap(t.account!!, last!!, t, off)
                }
                last = t
                between.clear()
            }
        }
        val debits = txns.filter { it.debit }.sortedBy { it.time }
        debits.forEachIndexed { i, t ->
            if (t.fixed || t.id in proven || t.id in doubts) return@forEachIndexed
            if (t.estimatedFrom != null) doubts[t.id] = Doubt.ESTIMATE
            else if (t.amount >= BIG_FROM) {
                // Rent or a card bill is big every month; what stands out is big once.
                val usual = debits.any { it.id != t.id && it.amount * 2 >= t.amount && abs(it.time - t.time) <= 120 * DAY_MS && Refunds.samePayee(it, t) }
                if (!usual) doubts[t.id] = Doubt.BIG
            }
        }
        return Audit(doubts, gaps.sortedByDescending { it.after.time }, proven)
    }

    /** Payees whose name told us nothing, most money first. Filing one sorts every payment to it. */
    data class Unfiled(val payee: String, val key: String, val total: Long, val txns: List<Txn>)

    fun unfiled(txns: List<Txn>, filed: (Txn) -> Boolean, spend: (Txn) -> Long): List<Unfiled> =
        txns.filter { it.debit && it.channel != Channel.ATM && !filed(it) && Categorizer.byName(it) == null }
            .groupBy { it.payeeKey }
            .map { (k, l) -> Unfiled(l.first().payee, k, l.sumOf(spend), l.sortedByDescending { it.time }) }
            .filter { it.total > 0 }
            .sortedByDescending { it.total }
}
