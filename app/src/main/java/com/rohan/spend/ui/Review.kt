package com.rohan.spend.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rohan.spend.data.Cat
import com.rohan.spend.data.Checks
import com.rohan.spend.data.Doubt
import com.rohan.spend.data.Gap
import com.rohan.spend.data.Txn
import com.rohan.spend.data.date
import com.rohan.spend.data.inr
import kotlinx.coroutines.launch

/** One thing for the user to settle: an amount that looks off, or a payee whose name says nothing. */
private sealed interface Ask {
    val key: String
    data class Amount(val q: Question) : Ask { override val key get() = "a${q.t.id}"; val t get() = q.t }
    data class Payee(val p: Checks.Unfiled) : Ask { override val key get() = "p${p.key}" }
}

/** One amount to ask about. [all] is every payment the answer covers, [t] the first of them. */
data class Question(val t: Txn, val doubt: Doubt, val all: List<Txn>)

/** Works through what the app isn't sure of, one card at a time, biggest money first. */
@Composable
fun ReviewScreen(s: AppState, vm: AppViewModel, nav: Nav) {
    val asks = remember(s.questions, s.unfiled) { s.questions.map { Ask.Amount(it) } + s.unfiled.map { Ask.Payee(it) } }
    // Skipped cards go to the back of the pile, and a tapped one comes to the front.
    var order by rememberSaveable { mutableStateOf(listOf<String>()) }
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    val pile = remember(asks, order, first) { asks.sortedBy { if (it.key == first) -1 else order.indexOf(it.key) + 1 } }
    var allGaps by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val total = remember(s.stats) { s.visible.sumOf { if (s.stats.counts(it)) s.stats.spend(it) else 0L } }
    val open = s.unfiled.sumOf { it.total }
    val sorted = if (total <= 0) 1f else (1f - open.toFloat() / total).coerceIn(0f, 1f)

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), state = list,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
    ) {
        item(key = "bar") { TopBar("Check and sort", nav::pop) }
        item(key = "sorted") {
            Column(Modifier.rise(0).padding(top = 4.dp, bottom = 18.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    // Rounding up would call it all sorted with payees still waiting.
                    Text("${(sorted * 100).toInt()}%", style = T.display)
                    Text("of your spending sorted", style = T.label, modifier = Modifier.weight(1f).padding(start = 10.dp, bottom = 11.dp))
                    if (open > 0) Text("${inr(open)} left", style = T.tiny, modifier = Modifier.padding(bottom = 11.dp))
                }
                Spacer(Modifier.height(6.dp))
                GrowBar(sorted, C.heat[3], height = 10.dp)
            }
        }
        item(key = "card") {
            Pile(pile.firstOrNull(), pile.size, s, vm, nav, Modifier.rise(1)) { k -> order = order - k + k; if (first == k) first = null }
        }
        val next = pile.drop(1)
        if (next.isNotEmpty()) item(key = "next") { SectionTitle("Up next", Modifier.animateItem()) { Text("${next.size}", style = T.label) } }
        items(next, key = { it.key }) { a ->
            NextRow(a, s, Modifier.animateItem()) { first = a.key; scope.launch { list.animateScrollToItem(0) } }
        }
        if (s.gaps.isNotEmpty()) {
            item(key = "gaps") {
                Column(Modifier.animateItem()) {
                    SectionTitle("Moved without a message")
                    Text("Your balance changed by this much between two messages, and no message explains it. It isn't in your totals.", style = T.small, modifier = Modifier.padding(bottom = 10.dp))
                    FrostCard(pad = 6.dp) {
                        Column {
                            (if (allGaps) s.gaps else s.gaps.take(3)).forEach { g ->
                                GapRow(g, s, { nav.push(Route.TxnDetail(g.after.id)) }) { vm.undoable("Marked as fine") { vm.markChecked(g.after.id) } }
                            }
                            if (!allGaps && s.gaps.size > 3) Text(
                                "${s.gaps.size - 3} older", style = T.label,
                                modifier = Modifier.fillMaxWidth().press({ allGaps = true }).padding(horizontal = 12.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NextRow(a: Ask, s: AppState, modifier: Modifier, onClick: () -> Unit) {
    val (name, sub, amount) = when (a) {
        is Ask.Amount -> Triple(a.t.payee, if (a.q.all.size > 1) "Check ${a.q.all.size} amounts" else "Check the amount", a.q.all.sumOf { it.amount })
        is Ask.Payee -> Triple(a.p.payee, times(a.p.txns.size), a.p.total)
    }
    Row(modifier.fillMaxWidth().press(onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        CatIcon(if (a is Ask.Amount) s.catOf(a.t) else s.catOf((a as Ask.Payee).p.txns.first()), 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = T.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = T.tiny)
        }
        Text(inr(amount), style = T.num)
    }
}

private fun times(n: Int) = if (n == 1) "1 payment" else "$n payments"

/** The front card, with the edges of the ones behind it showing below. */
@Composable
private fun Pile(ask: Ask?, left: Int, s: AppState, vm: AppViewModel, nav: Nav, modifier: Modifier, onSkip: (String) -> Unit) {
    Column(modifier.animateContentSize(tween(260)), horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(
            ask, label = "ask", contentKey = { it?.key },
            transitionSpec = {
                (fadeIn(tween(240, 60)) + scaleIn(tween(300), initialScale = .94f)) togetherWith
                    (slideOutHorizontally(tween(280)) { it } + fadeOut(tween(240)))
            },
        ) { a ->
            when (a) {
                null -> FrostCard {
                    Column(Modifier.padding(vertical = 10.dp)) {
                        Text("All sorted", style = T.h2)
                        Text("Every amount is checked and every payee has a category.", style = T.small, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                is Ask.Amount -> AmountCard(a, s, vm) { onSkip(a.key) }
                is Ask.Payee -> PayeeCard(a.p, s, vm, nav) { onSkip(a.key) }
            }
        }
        listOf(.93f to .75f, .86f to .45f).take((left - 1).coerceIn(0, 2)).forEach { (w, alpha) ->
            Box(Modifier.fillMaxWidth(w).height(8.dp).clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)).background(Color.White.copy(alpha = alpha)))
        }
    }
}

@Composable
private fun AmountCard(a: Ask.Amount, s: AppState, vm: AppViewModel, onSkip: () -> Unit) {
    val t = a.t
    val n = a.q.all.size
    val least = a.q.all.minOf { it.amount }
    val most = a.q.all.maxOf { it.amount }
    val raw = remember(s.txns, t.id) { s.txns.firstOrNull { it.id == t.id } ?: t }
    var fixing by rememberSaveable { mutableStateOf(false) }
    FrostCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (n > 1) "${t.payee} · $n payments" else "${t.payee} · ${dayLabel(t.date(), s.today)}", style = T.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("Skip", style = T.label, modifier = Modifier.press(onSkip).padding(start = 12.dp))
            }
            Text(if (n == 1) "Is ${inr(t.amount)} right?" else if (least == most) "Is ${inr(most)} each right?" else "Are ${inr(least)} to ${inr(most)} right?", style = T.h2, modifier = Modifier.padding(top = 6.dp))
            Text(
                when (a.q.doubt) {
                    Doubt.ESTIMATE -> if (n > 1) "Your bank only gave these in ${t.estimatedFrom?.substringBefore(' ')}. The rupees are our estimate." else "Your bank only said ${t.estimatedFrom}. The rupees are our estimate."
                    Doubt.BIG -> "It's far bigger than what you usually pay them, or anyone."
                    Doubt.BALANCE -> "Your bank balance moved by a different amount."
                },
                style = T.small, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
            )
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.bg).padding(14.dp)) { MarkedSms(raw) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Yes", true, { vm.undoable(if (n > 1) "$n payments confirmed" else "${inr(t.amount)} confirmed") { vm.markChecked(a.q.all.map { it.id }) } })
                SoftChip(if (n > 1) "Correct the latest" else "Correct it") { fixing = true }
                if (n == 1) SoftChip("Not a payment") { vm.undoable("Left out of your totals") { vm.toggleHidden(t) } }
            }
        }
    }
    if (fixing) FixSheet(t, raw, { fixing = false }) { amount, debit, name ->
        fixing = false
        vm.undoable("Corrected") { vm.fix(t, amount, debit, name); vm.markChecked(t.id) }
    }
}

/** A chip for use on a white card, where the usual white one would vanish. */
@Composable
private fun SoftChip(text: String, onClick: () -> Unit) {
    Box(Modifier.press(onClick, haptic = true).clip(CircleShape).background(C.bg).padding(horizontal = 14.dp, vertical = 8.dp)) { Text(text, style = T.label.copy(color = C.ink)) }
}

private val usualPicks = listOf(Cat.PEOPLE, Cat.EATING_OUT, Cat.GROCERIES, Cat.SHOPPING, Cat.FAMILY, Cat.BILLS, Cat.COMMUTE, Cat.MEDICAL)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PayeeCard(p: Checks.Unfiled, s: AppState, vm: AppViewModel, nav: Nav, onSkip: () -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    val t = p.txns.first()
    // The categories picked most for other payees come first.
    val picks = remember(s.payeeRules) {
        val used = s.payeeRules.values.groupingBy { it }.eachCount()
        (used.entries.sortedByDescending { it.value }.map { it.key }.filter { it in Cat.spendable && it != Cat.TRANSFER }.take(4) + usualPicks).distinct().take(8)
    }
    val file: (Cat) -> Unit = { c -> vm.undoable("${p.payee} goes to ${c.label}") { vm.setCategory(t, c, always = true) } }
    FrostCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What is this?", style = T.label, modifier = Modifier.weight(1f))
                Text("Skip", style = T.label, modifier = Modifier.press(onSkip).padding(start = 12.dp))
            }
            Text(p.payee, style = T.h2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            val last = dayLabel(t.date(), s.today).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }
            Text("${inr(p.total)} in ${times(p.txns.size)}, last $last", style = T.small, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.bg).padding(horizontal = 14.dp, vertical = 6.dp)) {
                p.txns.take(3).forEach { x ->
                    Row(Modifier.fillMaxWidth().press({ nav.push(Route.TxnDetail(x.id)) }).padding(vertical = 7.dp)) {
                        Text("${dayLabel(x.date(), s.today)}, ${x.timeLabel()}", style = T.small, modifier = Modifier.weight(1f))
                        Text(inr(x.amount), style = T.num.copy(fontSize = T.small.fontSize))
                    }
                }
            }
            FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                picks.forEach { c -> CatChip(c) { file(c) } }
                SoftChip("All categories") { all = true }
            }
        }
    }
    if (all) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet({ all = false }, sheetState = sheet, containerColor = Color(0xFFF7F8FB)) {
            CategoryPicker(null, Cat.spendable, keep = true, onKeep = null, payee = p.payee) { all = false; file(it) }
        }
    }
}

@Composable
private fun CatChip(c: Cat, onClick: () -> Unit) {
    val st = c.style()
    Row(
        Modifier.press(onClick, haptic = true).clip(CircleShape).background(st.bg).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(st.icon, null, tint = st.fg, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(c.label, style = T.label.copy(color = st.fg))
    }
}

@Composable
private fun GapRow(g: Gap, s: AppState, onOpen: () -> Unit, onFine: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onOpen).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(inr(kotlin.math.abs(g.amount)) + if (g.amount < 0) " went out" else " came in", style = T.body)
            val a = dayLabel(g.before.date(), s.today)
            val b = dayLabel(g.after.date(), s.today)
            Text("${bankName(g.after.sender)} ··${g.account}, " + if (a == b) a else "$a to $b", style = T.tiny)
        }
        SoftChip("It's fine", onFine)
    }
}
