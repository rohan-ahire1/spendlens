package com.rohan.spend.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private fun at(d: LocalDate, hour: Int = 12) = d.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

class ChecksTest {
    private val day = LocalDate.of(2026, 9, 10)
    private fun txn(id: Long, rupees: Long, debit: Boolean = true, bal: Long? = null, payee: String = "Shop", time: Long = at(day) + id * 60_000, body: String = "", account: String = "1234", channel: Channel = Channel.UPI) =
        Txn(id, time, rupees * 100, debit, payee, payee.lowercase(), account, channel, bal?.times(100), body, "VM-HDFCBK-S")

    @Test fun balancesProveTheAmountsBetweenThem() {
        val a = Checks.audit(listOf(txn(1, 100, bal = 10_000), txn(2, 300), txn(3, 200, bal = 9_500)))
        assertEquals(setOf(2L, 3L), a.proven)
        assertTrue(a.doubts.isEmpty() && a.gaps.isEmpty())
    }

    @Test fun balanceCatchesAnAmountReadTooBig() {
        val a = Checks.audit(listOf(txn(1, 100, bal = 10_000), txn(2, 400_000, bal = 9_998)))
        assertEquals(mapOf(2L to Doubt.BALANCE), a.doubts)
    }

    @Test fun balanceShowsMoneyWithNoMessage() {
        val a = Checks.audit(listOf(txn(1, 100, bal = 10_000), txn(2, 300, bal = 8_700)))
        assertEquals(listOf(-1_000_00L), a.gaps.map { it.amount })
        assertTrue(a.doubts.isEmpty())
    }

    @Test fun flagsAOneOffBigPaymentButNotOneThatRepeats() {
        assertEquals(mapOf(1L to Doubt.BIG), Checks.audit(listOf(txn(1, 4_00_000, payee = "Google Cloud"), txn(2, 2, payee = "Google Cloud"))).doubts)
        assertTrue(Checks.audit(listOf(txn(1, 60_000, payee = "Asha Landlord", time = at(day.minusDays(30))), txn(2, 60_000, payee = "Asha Landlord"))).doubts.isEmpty())
    }

    @Test fun flagsDollarEstimates() {
        val t = SmsParser.parse(5, "VM-HDFCBK-S", "USD 11.80 spent on HDFC Bank Card 5678 at OPENAI on 03-Sep-26. Avl Limit: INR 3,95,899.53", at(day))!!
        assertEquals(mapOf(5L to Doubt.ESTIMATE), Checks.audit(listOf(t)).doubts)
    }

    @Test fun unfiledPayeesComeBiggestFirst() {
        val l = Checks.unfiled(listOf(txn(1, 100, payee = "Zepto"), txn(2, 200, payee = "Asha"), txn(3, 500, payee = "Ravi"), txn(4, 400, payee = "Asha"), txn(5, 900, payee = "Filed")), { it.payee == "Filed" }, { it.amount })
        assertEquals(listOf("Asha" to 600_00L, "Ravi" to 500_00L), l.map { it.payee to it.total })
    }
}

class DupesTest {
    private fun txn(id: Long, body: String, debit: Boolean = true, amount: Long = 500_00, days: Long = 0) =
        Txn(id, at(LocalDate.of(2026, 9, 1).plusDays(days)), amount, debit, "Zepto", "zepto", "1234", Channel.UPI, null, body, "VM-HDFCBK-S")

    @Test fun laterCopyGoes() = assertEquals(setOf(2L), Dupes.find(listOf(txn(2, "UPI Ref No 431712345678", days = 1), txn(1, "UPI:431712345678"))))

    @Test fun differentPaymentsStay() {
        assertTrue(Dupes.find(listOf(txn(1, "Ref 431712345678"), txn(2, "Ref 431712345679"))).isEmpty())
        assertTrue("other amount", Dupes.find(listOf(txn(1, "Ref 431712345678"), txn(2, "Ref 431712345678", amount = 1_00))).isEmpty())
        assertTrue("other way", Dupes.find(listOf(txn(1, "Ref 431712345678"), txn(2, "Ref 431712345678", debit = false))).isEmpty())
        assertTrue("a week on", Dupes.find(listOf(txn(1, "Ref 431712345678"), txn(2, "Ref 431712345678", days = 7))).isEmpty())
        assertTrue("no reference", Dupes.find(listOf(txn(1, "Sent"), txn(2, "Sent"))).isEmpty())
    }
}

class SalaryTest {
    private fun pay(id: Long, d: LocalDate, rupees: Long = 40_000, payee: String = "Acme Software") =
        Txn(id, at(d), rupees * 100, false, payee, payee.lowercase(), "1234", Channel.UPI, null, "Rs credited", "VM-HDFCBK-S")

    @Test fun findsSteadyMonthlyPayAcrossMonthEnds() =
        assertEquals(setOf(1L, 2L, 3L), Salary.find(listOf(pay(1, LocalDate.of(2026, 7, 31)), pay(2, LocalDate.of(2026, 9, 1), 42_000), pay(3, LocalDate.of(2026, 9, 30)), pay(4, LocalDate.of(2026, 9, 14), 90_000))))

    @Test fun ignoresOneOffsAndSmallMoney() {
        assertTrue(Salary.find(listOf(pay(1, LocalDate.of(2026, 8, 1)), pay(2, LocalDate.of(2026, 9, 1)))).isEmpty())
        assertTrue(Salary.find((7..9).map { pay(it.toLong(), LocalDate.of(2026, it, 1), 5_000) }).isEmpty())
        assertTrue(Salary.find((7..9).map { pay(it.toLong(), LocalDate.of(2026, it, (it - 6) * 9)) }).isEmpty())
    }
}

class ExportTest {
    private fun csv(payee: String, note: String = "") = exportCsv(
        listOf(Txn(1, at(LocalDate.of(2026, 9, 1)), 1_234_50, true, payee, "x", "1234", Channel.UPI, null, "", "VM-HDFCBK-S")), { Cat.GROCERIES }, { 600_25 }, mapOf(1L to note),
    ).lines()[1]

    @Test fun numbersUseADotInEveryLanguage() {
        val was = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("\"2026-09-01\",\"Zepto\",\"1234.50\",\"600.25\",\"out\",\"Groceries\",\"UPI\",\"1234\",\"for \"\"home\"\"\"", csv("Zepto", "for \"home\""))
        } finally { Locale.setDefault(was) }
    }

    @Test fun formulasStayText() = assertTrue(csv("=HYPERLINK(1)", "+1").let { "\"'=HYPERLINK(1)\"" in it && "\"'+1\"" in it })
}

class StatsAccountsTest {
    @Test fun accountTotalFollowsTheCountingRules() {
        val today = LocalDate.of(2026, 9, 20)
        fun t(id: Long, r: Long) = Txn(id, at(today), r * 100, true, "P$id", "p$id", "1234", Channel.UPI, null, "", "VM-HDFCBK-S")
        val s = Stats(listOf(t(1, 100), t(2, 5_000), t(3, 300)), { if (it.id == 2L) Cat.CARD_BILL else Cat.GROCERIES }, Counting(), today) { if (it.id == 3L) 100_00 else it.amount }
        assertEquals(200_00L, s.accounts.single().monthSpend)
    }
}
