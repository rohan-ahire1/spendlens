package com.rohan.spend.data

import android.content.Context
import android.provider.Telephony

/** Small key-value store for the user's own edits. Everything stays on the phone. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("spend", Context.MODE_PRIVATE)

    var payeeRules: Map<String, Cat>
        get() = readMap("payeeRules").mapNotNull { (k, v) -> runCatching { k to Cat.valueOf(v) }.getOrNull() }.toMap()
        set(v) = writeMap("payeeRules", v.mapValues { it.value.name })

    var txnCats: Map<Long, Cat>
        get() = readMap("txnCats").mapNotNull { (k, v) -> runCatching { k.toLong() to Cat.valueOf(v) }.getOrNull() }.toMap()
        set(v) = writeMap("txnCats", v.mapKeys { it.key.toString() }.mapValues { it.value.name })

    var notes: Map<Long, String>
        get() = readMap("notes").mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
        set(v) = writeMap("notes", v.mapKeys { it.key.toString() })

    var hidden: Set<Long>
        get() = p.getStringSet("hidden", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = p.edit().putStringSet("hidden", v.map { it.toString() }.toSet()).apply()

    /** Doubtful payments the user has confirmed. */
    var checked: Set<Long>
        get() = p.getStringSet("checked", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = p.edit().putStringSet("checked", v.map { it.toString() }.toSet()).apply()

    /** Amounts and directions the user corrected, by payment. */
    var fixes: Map<Long, Fix>
        get() = readMap("fixes").mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> Fix.read(v)?.let { id to it } } }.toMap()
        set(v) = writeMap("fixes", v.entries.associate { it.key.toString() to it.value.write() })

    /** Names the user gave payees, by the key the message gave them. */
    var names: Map<String, String>
        get() = readMap("names")
        set(v) = writeMap("names", v)

    var excludeFamily: Boolean
        get() = p.getBoolean("excludeFamily", true)
        set(v) = p.edit().putBoolean("excludeFamily", v).apply()

    var countCardBills: Boolean
        get() = p.getBoolean("countCardBills", false)
        set(v) = p.edit().putBoolean("countCardBills", v).apply()

    var autoRefresh: Boolean
        get() = p.getBoolean("autoRefresh", true)
        set(v) = p.edit().putBoolean("autoRefresh", v).apply()

    /** 0 means "work it out from my history". */
    var target: Long
        get() = p.getLong("target", 0)
        set(v) = p.edit().putLong("target", v).apply()

    /** Months whose recap card the user closed on Home, as "2026-09". */
    var recapsClosed: Set<String>
        get() = p.getStringSet("recapsClosed", emptySet())!!
        set(v) = p.edit().putStringSet("recapsClosed", v).apply()

    /** The 9 pm notification with today's spend. Off until the user turns it on. */
    var eveningSummary: Boolean
        get() = p.getBoolean("eveningSummary", false)
        set(v) = p.edit().putBoolean("eveningSummary", v).apply()

    /** The last day the evening summary went out, as "2026-10-29", so a late or doubled alarm can't send two. */
    var summarySent: String
        get() = p.getString("summarySent", "")!!
        set(v) = p.edit().putString("summarySent", v).apply()

    /** Heads-ups before a subscription charges and when one costs more. Off until the user turns it on. */
    var renewalAlerts: Boolean
        get() = p.getBoolean("renewalAlerts", false)
        set(v) = p.edit().putBoolean("renewalAlerts", v).apply()

    /** [SubAlert] keys already shown, so each renewal and price change is told once. */
    var alertsSeen: Set<String>
        get() = p.getStringSet("alertsSeen", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("alertsSeen", v).apply()

    /** Back to defaults, except reminders: they stay on or off, and alerts already sent aren't sent again. */
    fun clear() {
        val e = p.edit()
        p.all.keys.filter { it !in kept }.forEach { e.remove(it) }
        e.apply()
    }

    private val kept = setOf("eveningSummary", "summarySent", "renewalAlerts", "alertsSeen")

    // Tab and newline never appear in keys we write, so a flat string is enough.
    private fun readMap(key: String): Map<String, String> =
        p.getString(key, "")!!.split('\n').filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

    private fun writeMap(key: String, m: Map<String, String>) =
        p.edit().putString(key, m.entries.joinToString("\n") { "${it.key.replace('\t', ' ')}\t${it.value.replace('\n', ' ')}" }).apply()

    /** Monthly budget per category, in paise. A category without one isn't in the map. */
    var budgets: Map<Cat, Long>
        get() = readMap("budgets").mapNotNull { (k, v) -> runCatching { Cat.valueOf(k) to v.toLong() }.getOrNull() }.toMap()
        set(v) = writeMap("budgets", v.mapKeys { it.key.name }.mapValues { it.value.toString() })

    /** Payment id → how it's split, as "people,mine". */
    var splits: Map<Long, Split>
        get() = readMap("splits").mapNotNull { (k, v) ->
            val id = k.toLongOrNull()
            val n = v.substringBefore(',').toIntOrNull()
            val mine = v.substringAfter(',').toLongOrNull()
            if (id == null || n == null || mine == null) null else id to Split(n, mine)
        }.toMap()
        set(v) = writeMap("splits", v.entries.associate { it.key.toString() to "${it.value.people},${it.value.mine}" })

    /** Credit id → the split payment it paid back. */
    var paybacks: Map<Long, Long>
        get() = readMap("paybacks").mapNotNull { (k, v) -> k.toLongOrNull()?.let { c -> v.toLongOrNull()?.let { c to it } } }.toMap()
        set(v) = writeMap("paybacks", v.entries.associate { it.key.toString() to it.value.toString() })

    /** "credit:payment" pairs the user said weren't a payback, so we stop asking. */
    var notPaybacks: Set<String>
        get() = p.getStringSet("notPaybacks", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("notPaybacks", v).apply()
}

object SmsSource {
    /** Reads the inbox newest first and reports progress as it goes. Only SMS above [afterId] or dated from [fromDate] on are read. */
    fun read(context: Context, monthsBack: Long = 18, afterId: Long = 0, fromDate: Long = Long.MAX_VALUE, onProgress: (done: Int, total: Int, found: List<Txn>) -> Unit): List<Txn> {
        val since = System.currentTimeMillis() - monthsBack * 31L * 24 * 3600 * 1000
        val out = ArrayList<Txn>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} > ? AND (${Telephony.Sms._ID} > ? OR ${Telephony.Sms.DATE} >= ?)",
            arrayOf(since.toString(), afterId.toString(), fromDate.toString()),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            val total = c.count
            val iId = c.getColumnIndexOrThrow(Telephony.Sms._ID)
            val iAddr = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val iDate = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            var i = 0
            while (c.moveToNext()) {
                val body = c.getString(iBody) ?: ""
                val addr = c.getString(iAddr) ?: ""
                SmsParser.parse(c.getLong(iId), addr, body, c.getLong(iDate))?.let(out::add)
                i++
                if (i % 40 == 0 || i == total) onProgress(i, total, out.takeLast(3))
            }
            if (total == 0) onProgress(0, 0, emptyList())
        }
        return out
    }
}
