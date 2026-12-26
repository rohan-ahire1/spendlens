package com.rohan.spend.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FixesTest {
    private val time = LocalDate.of(2026, 9, 12).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun read(body: String, id: Long = 1) = SmsParser.parse(id, "VM-HDFCBK-S", body, time)!!

    @Test fun aFixChangesOnlyItsOwnPayment() {
        val a = read("Sent Rs.300.00\nFrom HDFC Bank A/C *1234\nTo RAVI KUMAR\nOn 12/09/26\nRef 425612345678")
        val b = a.copy(id = 2)
        val out = Fixes.apply(listOf(a, b), mapOf(1L to Fix(amount = 28_000)), emptyMap())
        assertEquals(listOf(28_000L, 30_000L), out.map { it.amount })
        assertEquals(listOf(true, false), out.map { it.fixed })
    }

    @Test fun aNewNameReachesEveryPaymentAndIsReadForItsCategory() {
        val a = read("Sent Rs.300.00\nFrom HDFC Bank A/C *1234\nTo SAI ENTERPRISES\nOn 12/09/26\nRef 425612345678")
        val out = Fixes.apply(listOf(a, a.copy(id = 2)), emptyMap(), mapOf(a.payeeKey to "Corner Bakery"))
        assertTrue(out.all { it.payee == "Corner Bakery" && it.payeeKey == "corner bakery" && it.auto == Cat.EATING_OUT })
    }

    @Test fun aFixedEstimateIsNoLongerAnEstimate() {
        val t = read("USD 2.00 spent on HDFC Bank Card 5678 at GOOGLE CLOUD on 2026-09-12:10:11:12. Avl Limit: INR 3,74,000.00.")
        assertEquals("USD 2.00", t.estimatedFrom)
        val fixed = Fixes.apply(listOf(t), mapOf(t.id to Fix(amount = 17_600)), emptyMap())
        assertNull(fixed[0].estimatedFrom)
        assertTrue(Checks.audit(fixed).doubts.isEmpty())
    }

    @Test fun savesAndReadsBack() {
        for (f in listOf(Fix(100, true), Fix(100, null), Fix(null, false))) assertEquals(f, Fix.read(f.write()))
        assertNull(Fix.read(","))
        assertNull(Fix.read("junk"))
    }

    private fun marked(t: Txn) = Reading.marks(t).associate { it.part to t.body.substring(it.range) }

    @Test fun marksWhereEachPartCameFrom() {
        val t = read("ICICI Bank Acct XX321 debited for Rs 1,200.00 on 12-Sep-26; RAVI KUMAR credited. UPI:431712345678. Avl Bal Rs 24,000.00.")
        assertEquals(
            mapOf(Part.ACCOUNT to "XX321", Part.AMOUNT to "Rs 1,200.00", Part.DATE to "12-Sep-26", Part.PAYEE to "RAVI KUMAR", Part.BALANCE to "Rs 24,000.00"),
            marked(t),
        )
    }

    @Test fun marksDollarsAndNamesThatWereTidied() {
        val usd = read("USD 2.00 spent on HDFC Bank Card 5678 at GOOGLE CLOUD on 2026-09-12:10:11:12. Avl Limit: INR 3,74,000.00.")
        assertEquals("USD 2.00", marked(usd)[Part.AMOUNT])
        val uber = read("Sent Rs.300.00\nFrom HDFC Bank A/C *1234\nTo UBER INDIA SYSTEMS PVT LTD\nOn 12/09/26\nRef 425612345678")
        assertEquals("UBER INDIA SYSTEMS", marked(uber)[Part.PAYEE])
    }

    @Test fun usualByDayEndsOnTheUsualMonth() {
        var id = 0L
        fun t(d: LocalDate, r: Long) = Txn(++id, d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), r * 100, true, "Zepto", "zepto", "1234", Channel.UPI, null, "", "VM-HDFCBK-S")
        val list = (4..8).flatMap { m -> listOf(t(LocalDate.of(2026, m, 2), 100), t(LocalDate.of(2026, m, 28), 100L * m)) }
        val st = Stats(list, { it.auto }, Counting(), LocalDate.of(2026, 9, 10))
        assertEquals(30, st.usualByDay.size)
        assertEquals(listOf(0L, 10_000L, 10_000L), listOf(st.usualByDay[0], st.usualByDay[1], st.usualByDay[9]))
        assertEquals(st.usualMonth, st.usualByDay.last())
    }
}
