package com.rohan.spend.data

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Turns bank SMS into [Txn]s.
 *
 * One message often names several amounts (what was paid, the balance left, a card limit, the most an autopay may
 * take), so the first "Rs" in it isn't good enough. Each message is cut into sentences, each sentence has to say
 * that money has already moved, and the amount taken is the one tied to those words.
 */
object SmsParser {
    private val I = setOf(RegexOption.IGNORE_CASE)

    private val bankSender = Regex(
        "HDFC|ICICI|SBI|AXIS|KOTAK|IDFC|YESB|INDUS|PNB|BOB|CANBNK|UNION|FEDBNK|AUBANK|PAYTM|AMEX|ONECRD|SCB|CITI|RBL|BANK",
        I,
    )
    // TRAI marks promo senders with -P.
    private val promoSender = Regex("""-P$""", I)

    // ---- Amounts

    private const val NUM = """(\d[\d,]*(?:\.\d{1,2})?)(?!\d)"""
    private val rupees = Regex("""(?:\bRs\b|\bINR|(?<![a-z])Rs|₹)\s*[.:]?\s*$NUM""", I)
    private val foreign = Regex("""\b(USD|EUR|GBP|AED|SGD|AUD|CAD|THB|JPY|MYR|CHF|HKD)\s*$NUM""")
    // SBI writes "debited by 250.0" with no currency at all.
    private val bareAmount = Regex("""\b(?:debited|credited)\s+(?:by|with|for)\s+$NUM""", I)
    /** Words just before an amount that make it a balance, a limit or a ceiling. */
    private val notPaid = Regex(
        """(?:\bbal(?:ance)?|\blimit|\blmt|outstanding|\bo/s|\bavl|\bavbl|\bdue|\bmax(?:imum)?(?:\s+(?:amount|amt|debit))?|\bup\s?to|\babove|\bbelow|""" +
            """\bmin(?:imum)?|\bworth|\bsave|\bconvert|\bwin|\bget)\W*(?:amount|amt)?\W*(?:is|of|now|as)?\W*$""",
        I,
    )
    private val notPaidAfter = Regex("""^\s*/?-?\s*(?:lakhs?|lacs?|crores?|max\b|limit\b|off\b|cashback\b(?!\s+(?:credited|received|has|is|was))|vouchers?\b)""", I)
    private val fee = Regex("""(?:fees?|charges?|gst|tax|incl\w*)\W*(?:of|is)?\W*$""", I)

    /** Rough rupee rates, only for card alerts that name no rupee amount. The payment is marked as an estimate. */
    private val rates = mapOf(
        "USD" to 90.0, "EUR" to 104.0, "GBP" to 120.0, "AED" to 24.5, "SGD" to 69.0, "AUD" to 59.0,
        "CAD" to 64.0, "THB" to 2.7, "JPY" to 0.59, "MYR" to 21.0, "CHF" to 111.0, "HKD" to 11.5,
    )

    // ---- What a sentence says

    private val credits = Regex("""\b(?:credited|received|deposited|refund(?:ed)?|revers(?:ed|al)|cashback|added)\b""", I)
    private val debits = Regex(
        """\b(?:debited|deducted|spent|sent|paid|withdrawn|withdrawal|wdl|purchase|transferred|charged|debit\s+(?:by|of)|""" +
            """payment\s+successful|(?:transaction|txn|transaction number \w+)\s+(?:of|for)\b(?=.{0,140}?\b(?:made|done|using|by|at)\b))""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val moneyBack = Regex("""\b(?:refunded|reversed|reversal|refund|cashback|chargeback)\b""", I)
    /** The clause about the user's own account settles which way the money went. */
    private val ownSide = Regex(
        """\byour\b[^;,\n]{0,60}?\b(debited|credited)\b|\b(credited|deposited|added|received|sent|debited|deducted|withdrawn)\b[^;\n]{0,30}?\b(?:to|in|into|from)\s+your\b|\bsent\s+(you)\b""",
        I,
    )

    private val otp = Regex(
        """\b(?:OTP|one.?time password|verification code)\b\s*(?:is\b|for\b|to\b|:|\d)|\b(?:is|as)\s+(?:the\s+|your\s+)?(?:\w+\s+){0,2}?(?:OTP|one.?time password|verification code)\b""",
        I,
    )
    /** Hasn't happened, didn't happen, or isn't about the user's own money. */
    private val notMoved = Regex(
        """\b(?:will|would|shall|to|can|could|may)\s+(?:be\s+|get\s+)(?:auto.?)?(?:debited|deducted|charged|credited|transferred|paid|processed|sent|refunded|reversed)\b|""" +
            """\bis due\b|\bdue\s+(?:on|by|date|in)\b|\b(?:minimum|total)\s+(?:amount\s+)?due\b|""" +
            """\bhas\s+(?:been\s+)?requested\b|\brequest(?:ed|ing)?\s+(?:for|of|from|money|payment)\b|\bfor processing\b|""" +
            """declined|unsuccessful|\bfail(?:ed|ure|s)?\b|\bcould\s?n[o'’]t\b|\bnot\s+(?:been\s+)?(?:processed|completed|debited|credited|successful)\b|insufficient|\brejected\b|\bbounced\b|""" +
            """\bconvert\b.{0,80}\bEMI|\bblock your\b""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    /** Setting up or changing an autopay names an amount but takes nothing. */
    private val autopaySetup = Regex(
        """\b(?:e-?\s?mandate|mandate|auto\s?-?pay|standing instruction|nach|umrn|umn)\b""", I,
    )
    private val firmDebit = Regex("""\b(?:debited|deducted|spent|withdrawn)\b|^\s*sent\b|\bpayment\s+successful\b""", I)
    private val offer = Regex(
        """\b(?:get|win|won|claim|avail|unlock|grab|redeem|could|eligible)\b[\s\S]{0,80}\b(?:vouchers?|gift cards?|cashback|rewards?|offers?|loan)\b|""" +
            """\bearn\b[\s\S]{0,80}\b(?:vouchers?|gift cards?|cashback|rewards?)\b|\b(?:vouchers?|gift cards?)\s+(?:worth|of)\b|\bpre-?approved\b|\bapply\s+(?:now|here)\b|""" +
            """\bloan\b[\s\S]{0,120}\b(?:up\s?to|offer|instant|click|T&C|in\s+(?:just\s+)?\d+\s*(?:sec|min)\w*|missed call|avail)\b|\b(?:instant|insta)\s+(?:personal\s+)?loan\b|\bjumbo\s+loan\b""",
        I,
    )
    private val offerTransfer = Regex("""\b(?:transferred|credited|funds?)\b[\s\S]{0,60}\b(?:in\s+(?:just\s+)?\d+\s*(?:sec|min)\w*|in\s+a\s+click|instantly)\b""", I)
    /** The card company saying thanks for a bill payment. The bank account's own debit is the one that counts. */
    private val cardBillThanks = Regex(
        """\bpayment\b[\s\S]{0,60}\b(?:received|credited)\b[\s\S]{0,60}\bcard\b|\breceived\b[\s\S]{0,40}\b(?:towards|as payment|on)\b[\s\S]{0,30}\bcredit card\b""", I,
    )
    private val someoneElses = Regex("""credited to (?:the\s+|your\s+)?(?:beneficiary|payee)""", I)

    /** Everything from here on is advice ("Not you? Call…"), and its numbers aren't money or people. */
    private val footer = Regex(
        """\bnot\s+(?:done\s+by\s+)?(?:you|u)\b|\bif\s+not\s+(?:done|you|u|by)\b|\bfraud\s*\?|\bto\s+(?:dispute|report)\b|\bSMS\s+BLOCK|\bto\s+block\b|\bcall\s+\+?\d|\bhelpline\b|\bdo not share\b|\bnever share\b""", I,
    )

    // ---- Sentences

    private val abbreviation = Regex("""(?:\b(?:rs|no|ref|avl|mr|mrs|ms|dr|pvt|co|st|a/c|ac|acct|dt|[a-z]))$""", I)
    private val newSentence = Regex("""\.\s*(?=(?:Avl|Avbl|Avail|Available|Aval|Avb|Bal|New Bal|Updated|Total|UPI|RRN|Not|Info|Cheque|Your|You|If|Call|Get|Duplicate|Maintain)\b)|\.\s+(?=[A-Z][a-z])""")

    private fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        for (m in newSentence.findAll(text)) {
            if (abbreviation.containsMatchIn(text.substring(from, m.range.first))) continue
            out += text.substring(from, m.range.first)
            from = m.range.last + 1
        }
        out += text.substring(from)
        return out.filter { it.isNotBlank() }
    }

    /** Some banks send styled Unicode letters and odd spaces, which no pattern would match. */
    private fun plain(body: String): String =
        (if (body.all { it.code < 128 }) body else Normalizer.normalize(body, Normalizer.Form.NFKC)).replace('\u00A0', ' ').replace("\r", "").trim()

    private class Found(val amount: Long, val debit: Boolean, val sentence: String)

    private fun read(sentence: String, whole: String): Found? {
        if (notMoved.containsMatchIn(sentence) || offer.containsMatchIn(sentence) || offerTransfer.containsMatchIn(whole)) return null
        if (autopaySetup.containsMatchIn(sentence) && !firmDebit.containsMatchIn(sentence)) return null
        if (someoneElses.containsMatchIn(sentence) && !Regex("debited", I).containsMatchIn(sentence)) return null

        val back = moneyBack.findAll(sentence).firstOrNull { m ->
            // "Paid Rs.500, earned cashback of Rs.10" is a payment; the later words carry their own amount.
            val before = sentence.substring(0, m.range.first)
            !(debits.containsMatchIn(before) && rupees.containsMatchIn(before) && rupees.containsMatchIn(sentence.substring(m.range.last)))
        }
        if (back == null && cardBillThanks.containsMatchIn(sentence)) return null
        val d = debits.find(sentence)?.range
        val c = credits.find(sentence)?.range
        val own = ownSide.find(sentence)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.lowercase()
        val debit = when {
            back != null -> false
            own != null && own in setOf("debited", "deducted", "withdrawn") -> true
            own != null -> false
            d == null && c == null -> return null
            else -> (d?.first ?: Int.MAX_VALUE) < (c?.first ?: Int.MAX_VALUE)
        }
        val verb = (if (back != null) back.range else if (debit) d else c) ?: d ?: c ?: return null
        val amount = amountNear(sentence, verb) ?: return null
        return if (amount > 0) Found(amount, debit, sentence) else null
    }

    private fun amountNear(s: String, verb: IntRange): Long? {
        fun gap(r: IntRange) = if (r.first > verb.last) r.first - verb.last else (verb.first - r.last).coerceAtLeast(0)
        fun paid(m: MatchResult) = !notPaid.containsMatchIn(s.substring(maxOf(0, m.range.first - 32), m.range.first)) &&
            !notPaidAfter.containsMatchIn(s.substring(m.range.last + 1))
        val all = rupees.findAll(s).filter(::paid).toList()
        val main = all.filter { !fee.containsMatchIn(s.substring(maxOf(0, it.range.first - 20), it.range.first)) }.ifEmpty { all }
        main.minByOrNull { gap(it.range) }?.let { return paise(it.groupValues[1]) }
        foreign.findAll(s).filter(::paid).minByOrNull { gap(it.range) }?.let { m ->
            return Math.round(rates.getValue(m.groupValues[1]) * (paise(m.groupValues[2]) ?: return null))
        }
        return if (rupees.containsMatchIn(s)) null else bareAmount.find(s)?.let { paise(it.groupValues[1]) }
    }

    fun parse(id: Long, sender: String, body: String, time: Long): Txn? {
        if (!bankSender.containsMatchIn(sender) || promoSender.containsMatchIn(sender)) return null
        val text = plain(body)
        val main = footer.findAll(text).firstOrNull { it.range.first > 15 }?.let { text.substring(0, it.range.first) } ?: text
        if (otp.containsMatchIn(main) || !accountMarker.containsMatchIn(main)) return null
        val found = sentences(main).firstNotNullOfOrNull { read(it, main) } ?: return null
        val s = found.sentence

        val account = accountIn(s, found.debit) ?: accountIn(main, found.debit)
        val channel = when {
            atmRe.containsMatchIn(main) -> Channel.ATM
            usedCard.containsMatchIn(s) -> Channel.CARD
            upiRe.containsMatchIn(main) || sentByUpi.containsMatchIn(text) -> Channel.UPI
            anyCard.containsMatchIn(s) || accountIn(s, found.debit) == null && anyCard.containsMatchIn(main) -> Channel.CARD
            else -> Channel.BANK
        }
        val raw = if (channel == Channel.ATM && found.debit) "Cash withdrawal" else findPayee(main, found.debit)
        val payee = cleanName(raw ?: if (found.debit) "Payment" else "Money in")
        return Txn(
            id = id, time = time, amount = found.amount, debit = found.debit,
            payee = payee, payeeKey = keyOf(raw ?: payee), account = account, channel = channel,
            balance = balanceRe.find(main)?.groupValues?.get(1)?.let(::paise), body = body.trim(), sender = sender,
        )
    }

    // ---- Account, channel and balance

    private val accountMarker = Regex("""a/?c|acct|account|card|upi|vpa|\b[x*]{2,}\d{3,}""", I)
    private val accountRe = Regex(
        """(\byour\s+(?:\w+\s+){0,4})?(?:\bA/?c|\bAcct?|\bAccount|Card|\bCA)(?:\s*(?:no|number|ending|with|in)\b\.?|\s*[:.\-])*\s*[*x•.]*\s*(\d{3,})\b""", I,
    )
    private val maskedFrom = Regex("""\bfrom\s+[x*]+(\d{3,})\b""", I)
    private val balanceRe = Regex(
        """(?<!min )(?<!minimum )(?<!maintain )\bbal(?:ance)?\b\.?\s*(?:is|:|-)?\s*:?\s*(?:Rs\.?|INR|₹)\s*[.:]?\s*$NUM|\bAvl\s+(?:Rs\.?|INR|₹)\s*$NUM""", I,
    )
    private val upiRe = Regex("UPI|VPA|@[a-z]", I)
    /** HDFC's "Sent Rs…" alert is UPI but says so only in its "SMS BLOCK UPI" footer. */
    private val sentByUpi = Regex("""^Sent\b[\s\S]*\bBLOCK\s?UPI|^Sent\b[\s\S]*\nRef\b""", I)
    private val usedCard = Regex("""\b(?:spent|using|on|by|via|thru)\b[^.\n]{0,45}\b(?:(?:credit|debit)\s?card\b(?!\s+(?:bill|payment))|card\s+(?:no\.?\s*)?[x*]*\d{4})|\bcredit card\s+[x*]*\d+\s+debited|\bspent\b[\s\S]{0,60}\bcard\b""", I)
    private val anyCard = Regex("""\bcard\b(?!\s+(?:bill|payment))""", I)
    private val atmRe = Regex("""\bATM\b|cash withdrawal|cash\s*wdl|\bwithdrawn\b""", I)

    private fun accountIn(s: String, debit: Boolean): String? {
        val all = accountRe.findAll(s).toList()
        val m = (if (debit) null else all.firstOrNull { it.groupValues[1].isNotEmpty() }) ?: all.firstOrNull()
        return (m?.groupValues?.get(2) ?: maskedFrom.find(s)?.groupValues?.get(1))?.takeLast(4)
    }

    // ---- Who it went to

    private val vpaRe = Regex("""([\w.\-]+@[a-zA-Z][\w.]*)""")
    /** "on 03-Sep-25 on Swiggy": the date isn't the shop. */
    private const val DATE = """(?!(?:date\s*)?\d{1,4}\s?[-/]?\s?(?:\d|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))"""
    /** What can follow a name. */
    private const val END =
        """(?=\s*\n|\s+on\s+\d|\s+dt\b|\s*\(|\s+UPI|\s+Ref|\s+RRN|\s+thru\b|\s+via\b|\s+from\b|\s+for\s|\s+has\b|\s+\d{1,2}-\d{1,2}-\d{2,4}|/UPI|;|\.\s|\.{1,2}$|\.Avl|\s*$)"""
    private val upiPath = Regex("""UPI/(?:P2[AM]|CR|DR)/\d+/([^\n/]+)""", I)
    private val otherCredited = Regex(""";\s*([^;\n]+?)\s+credited\b""", I)
    private val payeeTo = Regex("""\b(?:to|towards)\s+(?:VPA\s+)?([^\n]+?)$END""", I)
    private val payeeAt = Regex("""\bat\s+([^\n]+?)(?:(?=\s+by\s)|$END)""", I)
    /** Axis and ICICI cards: "on SWIGGY 04-12-2025", "on 06-Sep-25 on Swiggy." */
    private val payeeOn = Regex("""\bon\s+$DATE([^\n]+?)$END""", I)
    /** Axis card alerts put the shop on its own line after the time. */
    private val lineAfterTime = Regex("""\d{2}:\d{2}(?::\d{2})?\s*(?:IST)?\s*\n\s*([^\n]+)""", I)
    private val autopayFrom = Regex("""\bactivated\b[^\n]*?,\s*from\s+([^\n]+?)$END""", I)
    private val payeeFor = Regex("""\bfor\s+([^\n]+?)\s+mandate\b""", I)
    private val neftRe = Regex("""(?:NEFT|IMPS|RTGS)\s*Cr-[^-]+-([^-\n]+)""", I)
    private val fundTransfer = Regex("""\bfor\s+FT-\s*[^\n]*?-\s*([A-Za-z][A-Za-z .&]{3,}?)\s*(?:DSCNB.*)?-""", I)
    private val interest = Regex("""\bfor\s+(?:monthly\s+)?(interest)\b""", I)
    private val byMobile = Regex("""\blinked to mobile\s+[x*\d]+\s*[-\u2013]\s*([A-Za-z][^(\n]*?)\s*\(""", I)
    private val payeeFrom = Regex("""\b(?:from|by)\s+(?:VPA\s+|a/c linked to VPA\s+)?([^\n]+?)$END""", I)
    private val notAName = Regex(
        """^(?:(?:your|a/?c|acct?|account|block|the|an?|mobile|vpa|bank|ist|card|avl|date)\b|upi\b(?!-\d)|rs\b|rs\.?\d|inr|₹|\(|[+\d][\d\s\-/:.,]*$|[x*]+\d+)|\bbank\s+(?:a/?c|acct?|account|(?:credit |debit )?card)\b""", I,
    )

    private fun name(r: Regex, body: String, ok: (MatchResult) -> Boolean = { true }): MatchResult? =
        r.findAll(body).firstOrNull { ok(it) && !notAName.containsMatchIn(it.groupValues[1].trim()) }

    private fun findPayee(body: String, debit: Boolean): String? {
        name(upiPath, body)?.let { return it.groupValues[1].trim() }
        if (!debit) {
            for (r in listOf(neftRe, fundTransfer, interest, byMobile, payeeFrom)) name(r, body)?.let { return it.groupValues[1].trim() }
            return vpaRe.find(body)?.groupValues?.get(1)
        }
        name(otherCredited, body)?.let { return it.groupValues[1].trim() }
        val to = name(payeeTo, body)
        val at = name(payeeAt, body)
        listOfNotNull(to, at).minByOrNull { it.range.first }?.let { return it.groupValues[1].trim() }
        for (r in listOf(autopayFrom, lineAfterTime, payeeOn, payeeFor)) name(r, body)?.let { return it.groupValues[1].trim() }
        return vpaRe.find(body)?.groupValues?.get(1)
    }

    /** Stable key used for rules: the VPA handle or the lowercased name. */
    fun keyOf(raw: String): String {
        val v = vpaRe.find(raw)
        val base = v?.groupValues?.get(1) ?: raw
        return base.lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ").trim()
    }

    private val suffixRe = Regex("""\b(pvt|private|ltd|limited|llp|india|technologies|marketplace|payments?)\b\.?""", I)
    private val padding = Regex("""^[.\s_*]+|^UPI-\d+-|[_\s*]+$|\s+0{3,}$""", I)

    fun cleanName(raw: String): String {
        val vpa = vpaRe.find(raw)?.groupValues?.get(1)
        var s = if (vpa != null) {
            val handle = vpa.substringBefore('@').replace(Regex("""[._\-]"""), " ")
            val letters = handle.replace(Regex("""\d+"""), " ").trim()
            if (letters.length >= 3) letters else vpa
        } else raw.replace(padding, "")
        s = s.replace(suffixRe, " ").replace(Regex("""\s+"""), " ").trim().trimEnd('.', ',', '-')
        if (s.isEmpty()) s = raw.trim()
        return s.split(' ').joinToString(" ") { w ->
            if (w.contains('@')) w else w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }.take(40)
    }

    private fun paise(s: String): Long? = s.replace(",", "").toBigDecimalOrNull()?.movePointRight(2)?.toLong()

    // ---- Facts read again later from a saved message

    /** "USD 11.80" when the message gave no rupee amount, so [Txn.amount] is an estimate. */
    fun estimatedFrom(body: String): String? {
        val text = plain(body)
        val m = foreign.find(text) ?: return null
        val rupee = rupees.findAll(text).any { !notPaid.containsMatchIn(text.substring(maxOf(0, it.range.first - 32), it.range.first)) }
        return if (rupee) null else "${m.groupValues[1]} ${m.groupValues[2]}"
    }

    private val isoDate = Regex("""\b(20\d\d)-(\d\d)-(\d\d)""")
    private val numDate = Regex("""\b(\d{1,2})[-/](\d{1,2})[-/](\d{4}|\d{2})\b""")
    private val wordDate = Regex("""\b(\d{1,2})[- ]?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[-, ]*(\d{4}|\d{2})\b""", I)
    private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** The date written in the message. Alerts can arrive after midnight or days late. */
    fun dateIn(body: String, arrived: LocalDate): LocalDate? = writtenDate(body, arrived)?.second

    /** Where in the message that date is. */
    fun dateRange(body: String, arrived: LocalDate): IntRange? = writtenDate(body, arrived)?.first

    private fun writtenDate(body: String, arrived: LocalDate): Pair<IntRange, LocalDate>? {
        fun ymd(y: String, m: Int, d: String) = runCatching { LocalDate.of(y.toInt().let { if (it < 100) 2000 + it else it }, m, d.toInt()) }.getOrNull()
        val all = isoDate.findAll(body).map { it.range to ymd(it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3]) } +
            numDate.findAll(body).map { it.range to ymd(it.groupValues[3], it.groupValues[2].toInt(), it.groupValues[1]) } +
            wordDate.findAll(body).map { it.range to ymd(it.groupValues[3], monthNames.indexOf(it.groupValues[2].lowercase()) + 1, it.groupValues[1]) }
        return all.mapNotNull { (r, d) -> d?.let { r to it } }.firstOrNull { (_, d) -> !d.isAfter(arrived) && !d.isBefore(arrived.minusDays(5)) }
    }
}
