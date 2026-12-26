package com.rohan.spend.data

/** What the user says a message really meant, where the reading got it wrong. Null leaves that part as read. */
data class Fix(val amount: Long? = null, val debit: Boolean? = null) {
    val empty: Boolean get() = amount == null && debit == null

    fun write(): String = "${amount ?: ""},${debit?.let { if (it) "out" else "in" } ?: ""}"

    companion object {
        fun read(s: String): Fix? {
            val debit = when (s.substringAfter(',', "")) { "out" -> true; "in" -> false; else -> null }
            return Fix(s.substringBefore(',').toLongOrNull()?.takeIf { it > 0 }, debit).takeIf { !it.empty }
        }
    }
}

object Fixes {
    /** [names] maps a payee's key as read to the name the user gave it, so every payment to it changes together. */
    fun apply(txns: List<Txn>, fixes: Map<Long, Fix>, names: Map<String, String>): List<Txn> {
        if (fixes.isEmpty() && names.isEmpty()) return txns
        return txns.map { t ->
            val f = fixes[t.id]
            val name = names[t.payeeKey]
            if (f == null && name == null) t
            else t.copy(
                amount = f?.amount ?: t.amount,
                debit = f?.debit ?: t.debit,
                payee = name ?: t.payee,
                payeeKey = name?.let(SmsParser::keyOf) ?: t.payeeKey,
                fixed = f != null,
            )
        }
    }
}
