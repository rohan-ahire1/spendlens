package com.rohan.spend.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** One made-up message per bank format, with what it should be read as. */
class BankFormatsTest {
    private fun parse(body: String, sender: String = "VM-HDFCBK-S", time: Long = 0) = SmsParser.parse(1, sender, body, time)

    /** "out|in rupees payee account channel balance", so a failure prints the whole reading. */
    private fun read(body: String, sender: String): String = parse(body, sender)?.let {
        listOf(if (it.debit) "out" else "in", "%.2f".format(it.amount / 100.0), it.payee, it.account ?: "-", it.channel.name, it.balance?.let { b -> "%.2f".format(b / 100.0) } ?: "-").joinToString(" | ")
    } ?: "nothing"

    private fun check(sender: String, vararg cases: Pair<String, String>) {
        val wrong = cases.mapNotNull { (body, want) -> read(body, sender).takeIf { it != want }?.let { "\n  $body\n    want $want\n    got  $it" } }
        assertEquals("", wrong.joinToString(""))
    }

    @Test fun hdfc() = check("VM-HDFCBK-S",
        "Sent Rs.1950.00\nFrom HDFC Bank A/C *1234\nTo GOOGLE PLAY\nOn 25/08/26\nRef 625293222376\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808" to "out | 1950.00 | Google Play | 1234 | UPI | -",
        "Spent Rs.572.25 On HDFC Bank Card 5678 At ..GAME ON On 2026-11-22:08:26:20.Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 5678 to 7308080808" to "out | 572.25 | Game On | 5678 | CARD | -",
        "Spent Rs.90 On HDFC Bank Card 5678 At ..CORNER CAFE HOU_ On 2026-11-22:08:26:20.Not You? To Block+Reissue Call 18002586161" to "out | 90.00 | Corner Cafe Hou | 5678 | CARD | -",
        "Payment Successful! Rs. 12345.67 from A/c ****4321 to ACMEPOWER via HDFC Bank NetBanking. Not you?Call 18002586161" to "out | 12345.67 | Acmepower | 4321 | BANK | -",
        "A transaction of Rs. 2,379.11 was made using your HDFC Bank Pixel Play Credit Card at acme.bus@axis via UPI 412345678901 on 16/11/26 at 21:37. Not you? SMS BLOCKPCC 0000" to "out | 2379.11 | Acme Bus | - | CARD | -",
        "Update! INR 1,20,000.00 deposited in HDFC Bank A/c XX1234 on 30-SEP-26 for NEFT Cr-CITI0100000-ACME SOFTWARE PVT LTD-A PERSON-CITIN99999.Avl bal INR 2,10,000.50. Cheque deposits in A/C are subject to clearing" to "in | 120000.00 | Acme Software | 1234 | BANK | 210000.50",
        "Update! INR 1,066.00 deposited in HDFC Bank A/c XX1234 on 30-SEP-26 for Interest paid till 30-SEP-2026.Avl bal INR 2,58,268.55" to "in | 1066.00 | Interest | 1234 | BANK | 258268.55",
        "Update! INR 10,000.00 deposited in HDFC Bank A/c XX1234 on 16-OCT-26 for FT- TESTREF0001-BSE-XXXXXXXXXX1111 - TEST BROKER PVT LTD DSCNB A/C -.Avl bal INR 11,653.89." to "in | 10000.00 | Test Broker | 1234 | BANK | 11653.89",
        "Transaction Reversed!On HDFC Bank CREDIT Card xx5555 Amt: Rs.862.16 By AMAZON                000 On 2026-08-21:05:20:26" to "in | 862.16 | Amazon | 5555 | CARD | -",
        "Rs.500.00 credited to HDFC Bank A/c XX1234 on 20-10-26 from VPA asha.rao@okaxis (UPI 412345678901)" to "in | 500.00 | Asha Rao | 1234 | UPI | -",
    )

    /** The August bug: a limit or an autopay ceiling read as money spent. */
    @Test fun limitsAndCeilingsAreNotSpending() = check("VM-HDFCBK-S",
        "USD 2.00 spent on HDFC Bank Card 5678 at GOOGLE CLOUD on 2026-08-09:10:11:12. Avl Limit: INR 3,74,000.00. Not you?" to "out | 180.00 | Google Cloud | 5678 | CARD | -",
        "E-Mandate!\nRs.1950.00 will be deducted on 25/08/26, 00:00:00\nFor Google Play mandate\nUMN 6cc417efb7894c0593@ybl\nMaintain Balance\n-HDFC Bank" to "nothing",
        "UPI Mandate: You've successfully created a mandate of Rs.4,00,000.00 to be paid to ANGEL ONE from A/c XX1234. UMN abc@okaxis" to "nothing",
        "Auto Pay HDFC Bank NACH Mandate : Rs. 400000.00 UMRN:HDFC7031703262015557 To:ClearingCorp Freq ADHO received today for processing." to "nothing",
        "Dear Customer, auto pay facility has been successfully activated on your Bank Card XX4356 for Rs. 400000.00, from Google Cloud. An initial amount of Rs. 2.00 has been debited from your account. Google Cloud can initiate subsequent transactions for a max amount upto Rs. 400000.00." to "out | 2.00 | Google Cloud | 4356 | CARD | -",
        "Rs.4,00,000 can be transferred to your HDFC Bank A/c in 10 seconds! Get your pre-approved Personal Loan now" to "nothing",
        "Get Rs.4,00,000 transferred to HDFC Bank A/c XX1234 as Insta Loan. Click https://hdfcbk.io/x T&C" to "nothing",
        "Convert Rs.36190 spent on your HDFC Bank Credit Card ending xx0000 to SmartEMI: https://example.com/a T&C" to "nothing",
        "New Bill Alert:\nYour Bill 1234567890 of Rs.1500.00 is due on 15-Jan-2026. To pay, login to HDFC Bank Net/Mobile Banking>BillPay" to "nothing",
        "Block your HDFC Bank Credit Card for transactions above Rs. 5,000.00? SMS BLOCKPCC 0000 to 1800000000" to "nothing",
        "Payment of Rs.500 to ZEPTO from A/c XX1234 failed. If debited, it will be refunded." to "nothing",
    )

    @Test fun sbi() = check("VM-SBIUPI",
        "Dear UPI user A/C X6789 debited by 250.0 on date 12Nov24 trf to ZOMATO Refno 431712345678. If not u? call 1800111109. -SBI" to "out | 250.00 | Zomato | 6789 | UPI | -",
        "Dear Customer, Your A/C XXXXX6789 has a debit by transfer of Rs 1,200.00 on 05Nov26. Avl Bal Rs 8,450.10.-SBI" to "out | 1200.00 | Payment | 6789 | BANK | 8450.10",
        "Dear SBI UPI User, ur A/cX6789 credited by Rs500 on 12Nov24 by (Ref no 431712345678)" to "in | 500.00 | Money In | 6789 | UPI | -",
        "Dear Customer, Your a/c no. XXXXXXXX1234 is credited by Rs.2500.50 on 12-11-26 by a/c linked to mobile XXXXXXXXXX-ASHA RAO (IMPS Ref no 510048508040).If not done by you, call 1800000000. -SBI" to "in | 2500.50 | Asha Rao | 1234 | BANK | -",
        "Dear Customer, transaction number 1234 for Rs.383.00 by SBI Debit Card 0000 done at CORNERSHOP on 13Sep25 at 21:38:26. Your updated available balance is Rs.9999. If not done by you, forward this SMS" to "out | 383.00 | Cornershop | 0000 | CARD | 9999.00",
        "Rs.259.00 spent on your SBI Credit Card ending with 1234 at JIOPOSTPAID on 15/11/26. Your available limit is Rs.1,235.00. If not done by you, call 39020202." to "out | 259.00 | Jiopostpaid | 1234 | CARD | -",
        "Your payment of Rs.1,644.55 has been credited to your SBI Credit Card ending with 5667. Your available limit is Rs.48,355.45." to "nothing",
        "Rs.90.00 \uD835\uDDCC\uD835\uDDC9\uD835\uDDBE\uD835\uDDC7\uD835\uDDCD on your SBI Credit Card ending 5667 at SUPREMEGOURMET on 13/02/26." to "out | 90.00 | Supremegourmet | 5667 | CARD | -",
    )

    @Test fun icici() = check("VM-ICICIB",
        "ICICI Bank Acct XX123 debited for Rs 120.00 on 05-Nov-26; SWIGGY credited. UPI:431712345678. Call 18002662 for dispute. SMS BLOCK 123 to 9215676766." to "out | 120.00 | Swiggy | 123 | UPI | -",
        "USD 11.80 spent using ICICI Bank Card XX7004 on 03-Sep-25 on JetBrains AI . Avl Limit: INR 17,95,899.53. If not you, call 1800 2662/SMS BLOCK 7004 to 9215676766." to "out | 1062.00 | Jetbrains Ai | 7004 | CARD | -",
        "INR 500.00 spent using ICICI Bank Card XX5678 on 06-Sep-25 on Swiggy. Avl Limit: INR 1,50,000.00." to "out | 500.00 | Swiggy | 5678 | CARD | -",
        "ICICI Bank Savings Account XX123 is debited for Rs 60.00 on 01-Jan-30 at 12:07:21 for payment to TEST TIFFIN from UPI App. UPI Ref. No.: 100000000001. Call 18002662 for dispute." to "out | 60.00 | Test Tiffin | 123 | UPI | -",
        "Your account has been debited with Rs 649.00 towards Netflix Entertainment Ser for AutoPay MERCHANTMANDATE. RRN 421723106963. Avl Bal Rs 10,000.00-ICICI Bank" to "out | 649.00 | Netflix Entertainment Ser | - | BANK | 10000.00",
        "Your account will be debited with Rs 649.00 on 03-Oct-25 towards Netflix Entertainment Ser for AutoPay MERCHANTMANDATE, RRN 421723106963-ICICI Bank." to "nothing",
        "ICICI Bank Account XX566 credited:Rs. 18,832.00 on 28-Feb-25. Info INF*000169831922*ACME SAL FE. Available Balance is Rs. 28,076.14." to "in | 18832.00 | Money In | 566 | BANK | 28076.14",
        "ICICI Bank Acc XX921 debited Rs. 10,000.00 on 20-Jan-26 NFSCASH WDL. Avb Bal Rs. 3,943.84. To dispute Call 18002662" to "out | 10000.00 | Cash Withdrawal | 921 | ATM | 3943.84",
        "Payment of Rs 26,266.00 has been received on your ICICI Bank Credit Card XX9006 through Bharat Bill Payment System on 06-DEC-25." to "nothing",
        "ICICI BANK NEFT Transaction with reference number IN0000 for Rs. 22050.00 has been credited to the beneficiary account on 01-02-2026" to "nothing",
        "123456 is One-Time Password for INR 478.00 transaction towards SAMPLE using ICICI Bank Card XX1234. OTPs are SECRET." to "nothing",
        "Get a Personal Loan up to Rs 10 lakh credited to your Savings Account through your ICICI Bank Credit Card. T&Cs apply." to "nothing",
    )

    @Test fun axis() = check("AX-AXISBK",
        "INR 120.00 debited\nA/c no. XX1234\n05-11-26, 10:15:20\nUPI/P2M/431712345678/SWIGGY LIMITED\nNot you? SMS BLOCKUPI Cust ID to 919951860002\nAxis Bank" to "out | 120.00 | Swiggy | 1234 | UPI | -",
        "INR 1,500.00 credited\nA/c no. XX1234\n05-11-26, 10:30:45 IST\nUPI/P2A/431712345679/RAHUL SHARMA" to "in | 1500.00 | Rahul Sharma | 1234 | UPI | -",
        "Spent INR 131\nAxis Bank Card no. XX1234\n24-10-26 17:31:29 IST\nSWIGGY FOOD\nAvl Limit: INR 217162.72\nNot you? SMS BLOCK 1234 to 919951860002" to "out | 131.00 | Swiggy Food | 1234 | CARD | -",
        "Spent INR 623 \nusing Axis Bank Credit Card no. XX1234 on 24-10-26 17:31:29 IST at \nBLINKIT. \nAvl limit: INR 50376.49. Not you? SMS BLOCK 1234 to +919951860002." to "out | 623.00 | Blinkit | 1234 | CARD | -",
        "INR 209.00 debited from A/c no. XX312225 on BURGRILL 04-12-2025 13:13:27 IST. Avl bal: INR 10000.00. Not you? SMS BLOCKCARD XX0023 to +919951860002 - Axis Bank" to "out | 209.00 | Burgrill | 2225 | BANK | 10000.00",
    )

    @Test fun kotakIdfcPnb() = check("VM-KOTAKB",
        "Sent Rs.500.00 from Kotak Bank AC X9999 to 9876543210@paytm on 15-10-25.UPI Ref 1111111111. Not you, https://kotak.com/KBANKT/Fraud" to "out | 500.00 | 9876543210@paytm | 9999 | UPI | -",
        "Received Rs.250.00 in your Kotak Bank AC X3333 from john.doe@oksbi on 14-10-25.UPI Ref 2222222222. Not you" to "in | 250.00 | John Doe | 3333 | UPI | -",
        "Sent Rs.51.00 from XXXXXX9722 to DINESH RAMJI on 30/04/2026. UPI ref no. 648604626824. Not you? Tap https://kotk.in/x to report -Kotak" to "out | 51.00 | Dinesh Ramji | 9722 | UPI | -",
        "INR 20 spent on Kotak Credit Card x5236 on 23-JAN-2026 at UPI-638903921672-CORN. Avl limit INR 73733.02 Fraud?" to "out | 20.00 | Corn | 5236 | CARD | -",
        "Cashback of Rs.50.00 has been sent to your Kotak Bank A/c x5555. Credited on 14-10-25. UPI Ref 9999999999" to "in | 50.00 | Money In | 5555 | UPI | -",
        "INR 2 from Airport Lounge refunded to your Kotak Credit Card x8848 on 17-Jul-2026. Opted for EMI? Please call 18602662666 to cancel." to "in | 2.00 | Airport Lounge | 8848 | CARD | -",
        "Your A/c XX4614 debited by Rs. 1,172.06 on 15/01/26; REDBUS credited. RRN 060649915527. Available balance Rs. 9,134.15. Team IDFC FIRST Bank" to "out | 1172.06 | Redbus | 4614 | BANK | 9134.15",
        "Your A/C XXXXXXX1234 is credited by INR 125.50 on 01/01/25 for monthly interest. New Bal :INR 15125.50" to "in | 125.50 | Interest | 1234 | BANK | 15125.50",
        "Your a/c no XX1234 is debited for Rs 1000 on 01-01-25 12:00:00 and a/c XX456 credited (IMPS Ref no 123456789012) .If not done by you" to "out | 1000.00 | Payment | 1234 | BANK | -",
        "A/c X0000 debited INR 125.00 Dt 01-01-26 12:00:00 to Swiggy thru UPI:000000000001.Bal INR 9000.00-PNB" to "out | 125.00 | Swiggy | 0000 | UPI | 9000.00",
        "Ac XX1111 debited with Rs.270.00 on 05-10-2026 towards PNB credit card payment. Avl Bal Rs.5000.00 -PNB" to "out | 270.00 | Pnb Credit Card | 1111 | BANK | 5000.00",
        "A/c X0000 credited INR 125.00 From Example Shop Ltd/UPI:000000000003. Bal INR 9000.00-PNB" to "in | 125.00 | Example Shop | 0000 | UPI | 9000.00",
    )

    @Test fun lateMessageCountsOnTheDayItSays() {
        val arrived = LocalDate.of(2026, 9, 1).atTime(0, 4).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 8, 31), parse("Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo ZEPTO\nOn 31/08/26\nRef 1234567890", time = arrived)!!.day)
        // A date far from when it arrived is about something else.
        assertEquals(LocalDate.of(2026, 9, 1), parse("Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo ZEPTO\nOn 01/02/26\nRef 1234567890", time = arrived)!!.day)
    }

    @Test fun foreignChargeSaysItIsAnEstimate() {
        assertEquals("USD 11.80", parse("USD 11.80 spent on HDFC Bank Card 5678 at OPENAI on 03-Sep-26. Avl Limit: INR 3,95,899.53")!!.estimatedFrom)
        assertNull(parse("USD 11.80 (INR 1,040.20) spent on HDFC Bank Card 5678 at OPENAI on 03-Sep-26. Avl Limit: INR 3,95,899.53")!!.estimatedFrom)
    }
}
