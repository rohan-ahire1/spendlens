package com.rohan.spend.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rohan.spend.bg.Alarms
import com.rohan.spend.bg.Notify
import com.rohan.spend.bg.Widget
import com.rohan.spend.bg.monthLeft
import com.rohan.spend.data.Cat
import com.rohan.spend.data.Audit
import com.rohan.spend.data.Checks
import com.rohan.spend.data.Counting
import com.rohan.spend.data.Doubt
import com.rohan.spend.data.Dupes
import com.rohan.spend.data.Fix
import com.rohan.spend.data.Fixes
import com.rohan.spend.data.Gap
import com.rohan.spend.data.Salary
import com.rohan.spend.data.Prefs
import com.rohan.spend.data.Refunds
import com.rohan.spend.data.Transfers
import com.rohan.spend.data.SmsParser
import com.rohan.spend.data.SmsSource
import com.rohan.spend.data.Split
import com.rohan.spend.data.Splits
import com.rohan.spend.data.TxnCache
import com.rohan.spend.data.sync
import com.rohan.spend.data.Stats
import com.rohan.spend.data.Txn
import com.rohan.spend.data.exportCsv
import com.rohan.spend.data.groupIndian
import com.rohan.spend.data.renewalsDue
import com.rohan.spend.data.summaryDue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

enum class Stage { NEEDS_PERMISSION, LOADING, SCANNING, READY }

/** Everything the slow numbers depend on. A state change that leaves these alone costs nothing to show. */
private data class Inputs(
    val txns: List<Txn>,
    val payeeRules: Map<String, Cat>,
    val txnCats: Map<Long, Cat>,
    val hidden: Set<Long>,
    val excludeFamily: Boolean,
    val countCardBills: Boolean,
    val today: LocalDate,
    val splits: Map<Long, Split>,
    val fixes: Map<Long, Fix>,
    val names: Map<String, String>,
)

/**
 * Categories, refunds, transfers and [Stats], worked out once for a set of [Inputs]. Every [AppState] copy starts
 * blank, so without this a scan starting or a note being saved would redo all of it on the main thread.
 */
private class Derived private constructor(private val i: Inputs) {
    /** Every payment, with the user's corrections in place. */
    val all: List<Txn> by lazy { Fixes.apply(i.txns, i.fixes, i.names) }
    // Every screen asks for categories many times over.
    private val catMemo = java.util.concurrent.ConcurrentHashMap<Long, Cat>()
    fun catOf(t: Txn): Cat = catMemo.getOrPut(t.id) {
        i.txnCats[t.id] ?: i.payeeRules[t.payeeKey] ?: Cat.TRANSFER.takeIf { t.id in transfers }
            ?: Cat.SALARY.takeIf { t.id in salary } ?: t.auto
    }
    val visible: List<Txn> by lazy { all.filter { it.id !in i.hidden && it.id !in dupes } }
    /** Second messages about a payment already counted. */
    val dupes: Set<Long> by lazy { Dupes.find(all) }
    private val salary: Set<Long> by lazy { Salary.find(visible) }
    val audit: Audit by lazy { Checks.audit(visible) }
    val unfiled: List<Checks.Unfiled> by lazy {
        Checks.unfiled(visible, { it.id in i.txnCats || it.payeeKey in i.payeeRules || it.id in transfers }, stats::spend)
    }
    val stats: Stats by lazy { Stats(visible, ::catOf, Counting(i.excludeFamily, i.countCardBills), i.today, ::net) }
    val netted: List<Txn> by lazy { visible.map { t -> if (t.debit) stats.spend(t).let { if (it != t.amount) t.copy(amount = it) else t } else t } }
    val byId: Map<Long, Txn> by lazy { all.associateBy { it.id } }
    val refundOf: Map<Long, Long> by lazy { Refunds.match(visible) { catOf(it) == Cat.REFUND } }
    val refundsOf: Map<Long, List<Txn>> by lazy {
        refundOf.entries.groupBy({ it.value }, { byId.getValue(it.key) }).mapValues { e -> e.value.sortedBy { it.time } }
    }
    fun net(t: Txn): Long = if (!t.debit) t.amount else Refunds.net(t.amount, i.splits[t.id]?.mine, refunded(t))
    fun refunded(t: Txn): Long = refundsOf[t.id]?.sumOf { it.amount } ?: 0
    // Only visible payments pair up, and one the user filed elsewhere frees its other side to be categorised as usual.
    val transfers: Map<Long, Long> by lazy {
        Transfers.find(visible) { t -> t.auto == Cat.REFUND || (i.txnCats[t.id] ?: i.payeeRules[t.payeeKey]).let { it != null && it != Cat.TRANSFER } }
    }

    companion object {
        @Volatile private var last: Derived? = null
        fun of(i: Inputs): Derived = last?.takeIf { it.i == i } ?: Derived(i).also { last = it }
    }
}

/** How far a scan has got. Kept out of [AppState] so ticking it doesn't rebuild every screen's numbers. */
data class ScanProgress(val done: Int = 0, val total: Int = 0, val justFound: List<Txn> = emptyList())

data class AppState(
    val stage: Stage = Stage.NEEDS_PERMISSION,
    val foundCount: Int = 0,
    val txns: List<Txn> = emptyList(),
    val payeeRules: Map<String, Cat> = emptyMap(),
    val txnCats: Map<Long, Cat> = emptyMap(),
    val notes: Map<Long, String> = emptyMap(),
    val hidden: Set<Long> = emptySet(),
    val excludeFamily: Boolean = true,
    val countCardBills: Boolean = false,
    val autoRefresh: Boolean = true,
    val target: Long = 0,
    val refreshing: Boolean = false,
    val budgets: Map<Cat, Long> = emptyMap(),
    val recapsClosed: Set<String> = emptySet(),
    val rescanning: Boolean = false,
    /** The date every screen treats as today. The VM moves it on at midnight and on resume. */
    val today: LocalDate = LocalDate.now(),
    val splits: Map<Long, Split> = emptyMap(),
    /** Credit id → the split payment it paid back. */
    val paybacks: Map<Long, Long> = emptyMap(),
    val notPaybacks: Set<String> = emptySet(),
    val eveningSummary: Boolean = false,
    val renewalAlerts: Boolean = false,
    /** Payments and balance gaps the user has looked at and said are fine. */
    val checked: Set<Long> = emptySet(),
    val fixes: Map<Long, Fix> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
) {
    private val d: Derived by lazy { Derived.of(Inputs(txns, payeeRules, txnCats, hidden, excludeFamily, countCardBills, today, splits, fixes, names)) }

    fun catOf(t: Txn): Cat = d.catOf(t)
    val visible: List<Txn> get() = d.visible
    val stats: Stats get() = d.stats
    /** Visible payments with each debit cut to what you actually paid, after refunds and splits. */
    val netted: List<Txn> get() = d.netted
    /** [txns] with the user's corrections in place. Screens want this one; [txns] is what the messages said. */
    val all: List<Txn> get() = d.all
    /** What's normally been spent by each day of this month, scaled to the target when there is one. */
    val usualByDay: List<Long> by lazy {
        val by = stats.usualByDay
        val n = stats.thisMonth.lengthOfMonth()
        when {
            target <= 0 -> by
            by.isEmpty() || by.last() <= 0 -> (1..n).map { target * it / n }
            else -> by.map { (it.toDouble() * target / by.last()).toLong() }
        }
    }
    fun usual(): Long = if (target > 0) target else stats.usualMonth

    val byId: Map<Long, Txn> get() = d.byId
    /** Refund id → the payment it gives money back for. */
    val refundOf: Map<Long, Long> get() = d.refundOf
    /** Payment id → its refunds, oldest first. */
    val refundsOf: Map<Long, List<Txn>> get() = d.refundsOf
    /** What a payment counts for in totals. Credits are left as they are. */
    fun net(t: Txn): Long = d.net(t)
    private fun refunded(t: Txn): Long = d.refunded(t)
    /** Each side of a move between the user's own accounts → the other side. */
    val transfers: Map<Long, Long> get() = d.transfers

    val dupes: Set<Long> get() = d.dupes
    val audit: Audit get() = d.audit
    /** Payments that need a yes or no from the user, newest first. */
    val toCheck: List<Pair<Txn, Doubt>> by lazy {
        audit.doubts.entries.filter { it.key !in checked }.mapNotNull { e -> byId[e.key]?.let { it to e.value } }.sortedByDescending { it.first.time }
    }
    /** The same, with a payee's estimated charges asked about once: a monthly dollar bill is one question, not twelve. */
    val questions: List<Question> by lazy {
        toCheck.groupBy { (t, d) -> if (d == Doubt.ESTIMATE) t.payeeKey else t.id }
            .values.map { l -> Question(l.first().first, l.first().second, l.map { it.first }) }
    }
    val gaps: List<Gap> by lazy { audit.gaps.filter { it.after.id !in checked } }
    /** Payees still to be filed, most money first. */
    val unfiled: List<Checks.Unfiled> get() = d.unfiled

    /** Works the numbers out now, so a screen drawing this state finds them ready. Call it off the main thread. */
    fun warm() {
        stats.daily
        stats.usualMonth
        stats.usualByDay
        stats.subs
        netted
        audit
        unfiled
        questions
    }

    /** Split payment id → the paybacks confirmed for it, oldest first. */
    val paidBack: Map<Long, List<Txn>> by lazy {
        paybacks.entries.mapNotNull { (c, p) -> byId[c]?.let { p to it } }.groupBy({ it.first }, { it.second })
            .mapValues { e -> e.value.sortedBy { it.time } }
    }
    fun owed(t: Txn): Long = splits[t.id]?.let { Splits.owed(t.amount, it, refunded(t), paidBack[t.id]?.sumOf { c -> c.amount } ?: 0) } ?: 0
    /** Money in that looks like someone paying back their share of [t]. */
    fun paybackHints(t: Txn): List<Txn> {
        val sp = splits[t.id] ?: return emptyList()
        val pool = visible.filter { !it.debit && catOf(it) == Cat.RECEIVED && it.id !in paybacks && "${it.id}:${t.id}" !in notPaybacks }
        return Splits.candidates(t, sp, owed(t), pool)
    }
    /** Split payments someone still owes on, newest first, with what's owed. */
    val owedToYou: List<Pair<Txn, Long>> by lazy {
        splits.keys.mapNotNull { byId[it] }.filter { it.id !in hidden }.map { it to owed(it) }.filter { it.second > 0 }
            .sortedByDescending { it.first.time }
    }
}

/** The user's saved choices laid over [this]. The app and the background loader both build state this way. */
fun AppState.withPrefs(prefs: Prefs) = copy(
    payeeRules = prefs.payeeRules,
    txnCats = prefs.txnCats,
    notes = prefs.notes,
    hidden = prefs.hidden,
    excludeFamily = prefs.excludeFamily,
    countCardBills = prefs.countCardBills,
    autoRefresh = prefs.autoRefresh,
    target = prefs.target,
    budgets = prefs.budgets,
    recapsClosed = prefs.recapsClosed,
    splits = prefs.splits,
    paybacks = prefs.paybacks,
    notPaybacks = prefs.notPaybacks,
    eveningSummary = prefs.eveningSummary,
    renewalAlerts = prefs.renewalAlerts,
    checked = prefs.checked,
    fixes = prefs.fixes,
    names = prefs.names,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(AppState().withPrefs(prefs))
    val state: StateFlow<AppState> = _state
    private val _progress = MutableStateFlow(ScanProgress())
    val progress: StateFlow<ScanProgress> = _progress
    private var scanJob: Job? = null
    private var loadJob: Job? = null
    private val cacheFile = TxnCache.file(app)
    /** Highest SMS _ID already read, or -1 when there's no cache and everything must be read. */
    private var maxSmsId = -1L
    private var lastSmsDate = 0L

    init {
        if (hasPermission()) start()
        // Keeps the home-screen widget on the numbers this screen shows, after scans and after edits.
        viewModelScope.launch(Dispatchers.Default) {
            state.filter { it.stage == Stage.READY && !it.refreshing }.map { it.monthLeft() }.distinctUntilChanged()
                .collectLatest { runCatching { Widget.push(getApplication(), it) } }
        }
        viewModelScope.launch {
            while (true) {
                delay(msToMidnight())
                rollDate()
            }
        }
    }

    fun hasPermission() = ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.READ_SMS) ==
        PackageManager.PERMISSION_GRANTED

    fun onPermission(granted: Boolean) {
        if (granted) start()
    }

    fun onResume() {
        rollDate()
        val s = _state.value
        if (s.stage == Stage.NEEDS_PERMISSION && hasPermission()) start()
        else if (s.stage == Stage.READY && s.autoRefresh) scan(firstTime = false)
    }

    fun refresh() = scan(firstTime = false)

    /** Shows the saved transactions straight away and only reads what's new; the scan screen is for the very first run. */
    private fun start() {
        if (loadJob?.isActive == true) return
        if (maxSmsId >= 0) {
            if (_state.value.autoRefresh) scan(firstTime = false)
            return
        }
        if (!cacheFile.exists()) return scan(firstTime = true)
        // Stays on a blank screen rather than the scan screen, and the main thread stays free to draw it.
        _state.update { it.copy(stage = Stage.LOADING) }
        loadJob = viewModelScope.launch {
            val c = withContext(Dispatchers.IO) { TxnCache.load(cacheFile) } ?: return@launch scan(firstTime = true)
            maxSmsId = c.maxId
            lastSmsDate = c.lastDate
            withContext(Dispatchers.Default) { _state.value.copy(txns = c.txns).warm() }
            _state.update { it.copy(stage = Stage.READY, txns = c.txns, foundCount = c.txns.size) }
            if (_state.value.autoRefresh) scan(firstTime = false)
        }
    }

    private fun scan(firstTime: Boolean, full: Boolean = false) {
        if (scanJob?.isActive == true) return
        val showScreen = firstTime && _state.value.txns.isEmpty()
        val known = if (full) -1L else maxSmsId
        _progress.value = ScanProgress()
        _state.update { it.copy(stage = if (showScreen) Stage.SCANNING else it.stage, refreshing = !showScreen, rescanning = full) }
        scanJob = viewModelScope.launch {
            val started = System.currentTimeMillis()
            val app = getApplication<Application>()
            val snap = withContext(Dispatchers.IO) {
                synchronized(TxnCache.syncLock) {
                    // Background work may have read newer messages since; start from those.
                    val disk = if (full) null else TxnCache.load(cacheFile)?.takeIf { it.maxId > known || it.lastDate > lastSmsDate }
                    SmsSource.sync(app, disk?.maxId ?: known, disk?.lastDate ?: lastSmsDate, disk?.txns ?: _state.value.txns) { done, total, found ->
                        _progress.value = ScanProgress(done, total, found.reversed())
                    }!!.also { runCatching { TxnCache.save(cacheFile, it) } }
                }
            }
            maxSmsId = snap.maxId
            lastSmsDate = snap.lastDate
            _state.update { it.copy(foundCount = snap.txns.size) }
            // Done here so new numbers arrive ready, rather than stalling whatever frame first asks for them.
            withContext(Dispatchers.Default) { _state.value.copy(txns = snap.txns).warm() }
            // Let the scan animation land rather than flashing past.
            if (showScreen) delay((1800 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            _state.update { it.copy(stage = Stage.READY, txns = snap.txns, refreshing = false, rescanning = false) }
        }
    }

    fun setCategory(t: Txn, cat: Cat, always: Boolean) {
        val s = _state.value
        val rules = s.payeeRules.toMutableMap()
        val one = s.txnCats.toMutableMap()
        if (always) {
            rules[t.payeeKey] = cat
            // "All of them" means all: one-off picks for this payee give way to the rule.
            s.all.forEach { if (it.payeeKey == t.payeeKey) one.remove(it.id) }
        } else {
            one[t.id] = cat
        }
        prefs.payeeRules = rules
        prefs.txnCats = one
        _state.update { it.copy(payeeRules = rules, txnCats = one) }
    }

    fun setAlways(t: Txn, always: Boolean) {
        val s = _state.value
        val cat = s.catOf(t)
        val rules = s.payeeRules.toMutableMap()
        if (always) rules[t.payeeKey] = cat else rules.remove(t.payeeKey)
        prefs.payeeRules = rules
        _state.update { it.copy(payeeRules = rules) }
    }

    fun removeRule(key: String) {
        val rules = _state.value.payeeRules - key
        prefs.payeeRules = rules
        _state.update { it.copy(payeeRules = rules) }
    }

    fun setNote(t: Txn, note: String) {
        val notes = _state.value.notes.toMutableMap()
        if (note.isBlank()) notes.remove(t.id) else notes[t.id] = note.trim()
        prefs.notes = notes
        _state.update { it.copy(notes = notes) }
    }

    fun toggleHidden(t: Txn) {
        val h = _state.value.hidden.let { if (t.id in it) it - t.id else it + t.id }
        prefs.hidden = h
        _state.update { it.copy(hidden = h) }
    }

    /**
     * Corrects how [t] was read. A new [name] goes to every payment to that payee, past and future, and its category rule
     * comes along. Anything the same as the message is not kept as a correction.
     */
    fun fix(t: Txn, amount: Long, debit: Boolean, name: String) {
        val s = _state.value
        val raw = s.txns.firstOrNull { it.id == t.id } ?: return
        val f = Fix(amount.takeIf { it > 0 && it != raw.amount }, debit.takeIf { it != raw.debit })
        val fixes = if (f.empty) s.fixes - t.id else s.fixes + (t.id to f)
        val clean = name.trim().replace(Regex("\\s+"), " ")
        val names = if (clean.isEmpty() || clean == raw.payee) s.names - raw.payeeKey else s.names + (raw.payeeKey to clean)
        val key = names[raw.payeeKey]?.let(SmsParser::keyOf) ?: raw.payeeKey
        val rules = s.payeeRules[t.payeeKey]?.takeIf { key !in s.payeeRules }?.let { s.payeeRules + (key to it) } ?: s.payeeRules
        prefs.fixes = fixes
        prefs.names = names
        prefs.payeeRules = rules
        _state.update { it.copy(fixes = fixes, names = names, payeeRules = rules) }
    }

    /** The user looked at it and it's right. */
    fun markChecked(id: Long) = markChecked(listOf(id))

    fun markChecked(ids: List<Long>) {
        val c = _state.value.checked + ids
        prefs.checked = c
        _state.update { it.copy(checked = c) }
    }

    fun setExcludeFamily(v: Boolean) { prefs.excludeFamily = v; _state.update { it.copy(excludeFamily = v) } }
    fun setCountCardBills(v: Boolean) { prefs.countCardBills = v; _state.update { it.copy(countCardBills = v) } }
    fun setAutoRefresh(v: Boolean) { prefs.autoRefresh = v; _state.update { it.copy(autoRefresh = v) } }
    fun setEveningSummary(v: Boolean) {
        prefs.eveningSummary = v
        _state.update { it.copy(eveningSummary = v) }
        Alarms.schedule(getApplication())
        // Turned on after 9 pm: tonight's comes now rather than tomorrow.
        if (v && summaryDue(LocalDateTime.now(), prefs.summarySent)) viewModelScope.launch(Dispatchers.IO) { runCatching { Notify.summary(getApplication()) } }
    }
    fun setRenewalAlerts(v: Boolean) {
        prefs.renewalAlerts = v
        _state.update { it.copy(renewalAlerts = v) }
        Alarms.schedule(getApplication())
        // Turned on during the day: a charge due tomorrow gets its heads-up now, not on the day itself.
        if (v && renewalsDue(java.time.LocalTime.now())) viewModelScope.launch(Dispatchers.IO) { runCatching { Notify.renewals(getApplication()) } }
    }
    fun setTarget(paise: Long) { prefs.target = paise; _state.update { it.copy(target = paise) } }

    fun resetEdits() {
        prefs.clear()
        _state.update { it.withPrefs(prefs) }
        Alarms.schedule(getApplication())
    }

    fun exportCsv(uri: Uri) {
        val s = _state.value
        viewModelScope.launch {
            // A full disk, a revoked folder or a provider that won't open all land here.
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri) ?: error("No file to write to")
                    out.bufferedWriter().use { it.write(exportCsv(s.visible, s::catOf, s.stats::spend, s.notes)) }
                }
            }.isSuccess
            val n = s.visible.size
            say(if (!ok) "Couldn't save the file. Try another folder." else if (n == 1) "Saved 1 payment" else "Saved ${groupIndian(n.toLong())} payments")
        }
    }

    private val _snack = MutableStateFlow<Snack?>(null)
    val snack: StateFlow<Snack?> = _snack
    private var undoFn: (() -> Unit)? = null
    private var snackJob: Job? = null
    private var snackId = 0L

    /** Shows [text] at the bottom for a few seconds, with Undo when [undo] is given. Main thread only. */
    fun say(text: String, undo: (() -> Unit)? = null) {
        val s = Snack(++snackId, text, undo != null)
        undoFn = undo
        _snack.value = s
        snackJob?.cancel()
        snackJob = viewModelScope.launch {
            delay(if (undo != null) 5000 else 3500)
            if (_snack.value?.id == s.id) { _snack.value = null; undoFn = null }
        }
    }

    fun undo() {
        val f = undoFn ?: return
        undoFn = null
        snackJob?.cancel()
        _snack.value = null
        f()
    }

    /** Runs [change], then offers Undo that puts back exactly the edits it made, in prefs too. */
    fun undoable(text: String, change: () -> Unit) {
        val before = Edits.of(_state.value)
        change()
        val after = Edits.of(_state.value)
        if (before == after) return
        say(text) { putEdits(Edits.of(_state.value).revert(before, after)) }
    }

    private fun putEdits(e: Edits) {
        prefs.payeeRules = e.rules
        prefs.txnCats = e.txnCats
        prefs.hidden = e.hidden
        prefs.checked = e.checked
        prefs.fixes = e.fixes
        prefs.names = e.names
        _state.update { it.copy(payeeRules = e.rules, txnCats = e.txnCats, hidden = e.hidden, checked = e.checked, fixes = e.fixes, names = e.names) }
    }

    /** 0 or less clears the budget. */
    fun setBudget(cat: Cat, paise: Long) {
        val b = if (paise > 0) _state.value.budgets + (cat to paise) else _state.value.budgets - cat
        prefs.budgets = b
        _state.update { it.copy(budgets = b) }
    }

    fun closeRecap(month: java.time.YearMonth) {
        val v = _state.value.recapsClosed + month.toString()
        prefs.recapsClosed = v
        _state.update { it.copy(recapsClosed = v) }
    }

    /** Reads the whole inbox again rather than only what's new. Wired to "Rescan all messages". */
    fun fullRescan() {
        viewModelScope.launch {
            scanJob?.join()
            scan(firstTime = false, full = true)
        }
    }

    /** Moves "today" on when the date has changed, which rebuilds Stats for the new day and month. */
    private fun rollDate() {
        val now = LocalDate.now()
        if (now != _state.value.today) _state.update { it.copy(today = now) }
    }

    // A second past midnight, so LocalDate.now() has surely turned over. Doze can delay it; onResume catches that.
    private fun msToMidnight(): Long {
        val now = ZonedDateTime.now()
        return Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis() + 1000
    }

    /** Null removes the split; its paybacks go with it. */
    fun setSplit(t: Txn, split: Split?) {
        val s = _state.value
        val splits = if (split == null) s.splits - t.id else s.splits + (t.id to split)
        val paybacks = if (split == null) s.paybacks.filterValues { it != t.id } else s.paybacks
        prefs.splits = splits
        prefs.paybacks = paybacks
        _state.update { it.copy(splits = splits, paybacks = paybacks) }
    }

    fun confirmPayback(credit: Txn, payment: Txn) {
        val p = _state.value.paybacks + (credit.id to payment.id)
        prefs.paybacks = p
        _state.update { it.copy(paybacks = p) }
    }

    fun rejectPayback(credit: Txn, payment: Txn) {
        val n = _state.value.notPaybacks + "${credit.id}:${payment.id}"
        prefs.notPaybacks = n
        _state.update { it.copy(notPaybacks = n) }
    }

    fun unlinkPayback(credit: Txn) {
        val s = _state.value
        val p = s.paybacks - credit.id
        val n = s.paybacks[credit.id]?.let { s.notPaybacks + "${credit.id}:$it" } ?: s.notPaybacks
        prefs.paybacks = p
        prefs.notPaybacks = n
        _state.update { it.copy(paybacks = p, notPaybacks = n) }
    }
}
