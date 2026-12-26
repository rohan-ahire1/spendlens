package com.rohan.spend.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rohan.spend.data.CatTotal
import com.rohan.spend.data.inr
import com.rohan.spend.data.inrShort
import com.rohan.spend.data.renewals
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

@Composable
fun HomeScreen(s: AppState, vm: AppViewModel, nav: Nav) {
    val st = s.stats
    val today = s.today
    val sel = today
    // The month paged back to, by name so midnight on the 1st doesn't shift it; null follows the current month.
    var viewed by rememberSaveable { mutableStateOf<String?>(null) }
    val ym = viewed?.let(YearMonth::parse)?.takeIf { it < st.thisMonth } ?: st.thisMonth
    val current = ym == st.thisMonth
    val daily = remember(st, ym) { st.dailyIn(ym) }
    val spent = daily.values.sum()
    val usual = s.usual()
    val due = remember(st) { renewals(st.subs, today, within = 2) }
    val lastMonth = st.thisMonth.minusMonths(1)
    val showRecap = recapDue(today) && lastMonth >= st.firstMonth && lastMonth.toString() !in s.recapsClosed
    val budgets = s.budgetsIn(ym)
    val prev: (() -> Unit)? = if (ym > st.firstMonth) ({ viewed = ym.minusMonths(1).toString() }) else null
    val next: (() -> Unit)? = if (!current) ({ viewed = ym.plusMonths(1).takeIf { it < st.thisMonth }?.toString() }) else null
    Refreshable(s.refreshing, vm::refresh) {
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BarClearance),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                MonthArrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", prev)
                Text(
                    ym.monthName() + if (ym.year != today.year) " ${ym.year}" else "", style = T.h3,
                    textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 116.dp).padding(horizontal = 10.dp),
                )
                MonthArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", next)
                Spacer(Modifier.weight(1f))
                RoundButton(Icons.Rounded.Search, "Search", { nav.push(Route.Search) })
            }
        }
        item { Headline(Modifier.rise(0), ym, today, daily, spent, usual, s.usualByDay, s.target > 0) }
        if (current) item { ReviewRow(s, Modifier.rise(1).padding(top = 14.dp)) { nav.push(Route.Review) } }
        if (current && showRecap) item {
            val last = remember(st) { st.dailyIn(lastMonth).values.sum() }
            RecapNudge(lastMonth, last, Modifier.rise(1).padding(top = 16.dp), { nav.push(Route.Recap(lastMonth.toString())) }, { vm.closeRecap(lastMonth) })
        }
        if (current && due.isNotEmpty()) item {
            RenewalCard(due, Modifier.rise(1).padding(top = if (showRecap) 8.dp else 16.dp)) { nav.push(Route.Category(com.rohan.spend.data.Cat.SUBSCRIPTIONS)) }
        }
        if (!current) item {
            Row(Modifier.rise(1).padding(top = 12.dp)) { Chip("See the ${ym.monthName()} recap", false, { nav.push(Route.Recap(ym.toString())) }) }
        }
        item {
            Calendar(
                Modifier.rise(1).padding(top = 12.dp), ym, today, daily, usual / ym.lengthOfMonth(), sel, prev, next,
            ) { nav.push(Route.Day(it.toEpochDay())) }
        }
        item {
            // Each side draws its own month, so the outgoing one fades out with its own categories.
            Crossfade(ym, Modifier.rise(2), tween(320), label = "where") { m ->
                val cats = remember(st, m) { st.byCatIn(m) }
                val now = m == st.thisMonth
                WhereItWent(Modifier.padding(top = 12.dp), cats, { nav.push(Route.Category(it, if (now) null else m.toString())) }) { nav.push(Route.Cats(m.toString())) }
            }
        }
        if (current && budgets.any { it.warn }) item { PaceCard(budgets, nav, Modifier.rise(3)) }
        if (current) item {
            val dayTxns = remember(st, sel) { st.onDay(sel) }
            SectionTitle(dayLabel(sel, today), Modifier.rise(3)) {
                Text(inr(st.daily[sel] ?: 0L), style = T.num.copy(color = C.muted))
            }
            FrostCard(Modifier.rise(4), pad = 14.dp) {
                Column {
                    if (dayTxns.isEmpty()) EmptyNote(if (sel.isAfter(today)) "This day hasn't happened yet." else "Nothing spent on this day.")
                    dayTxns.forEach { t -> TxnRow(t, s.catOf(t), s.notes[t.id], { nav.push(Route.TxnDetail(t.id)) }) }
                }
            }
        }
        if (!current) item(key = "past-$ym") { BiggestPayments(ym, s, nav, 3) }
    }
    }
}

/** The month's total, how it compares with a usual month by the same date, and both drawn day by day. */
@Composable
private fun Headline(modifier: Modifier, ym: YearMonth, today: LocalDate, daily: Map<LocalDate, Long>, spent: Long, usual: Long, byDay: List<Long>, isTarget: Boolean) {
    val current = ym == YearMonth.from(today)
    val name = if (isTarget) "target" else "usual"
    Column(modifier.fillMaxWidth().padding(top = 2.dp)) {
        CountUp(spent, T.display)
        if (usual > 0) {
            // Set against the same day of a usual month: against a whole one, every month looks cheap until it ends.
            val then = if (current) byDay.getOrNull(today.dayOfMonth - 1) ?: usual else usual
            val off = spent - then
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (kotlin.math.abs(off) < 100) "Same as $name" else "${inr(kotlin.math.abs(off))} ${if (off > 0) "more" else "less"} than $name",
                    style = T.label.copy(color = if (off > 0) C.warnInk else C.green),
                )
                Text(if (current) " by the ${ordinal(today.dayOfMonth)}" else "", style = T.label, modifier = Modifier.weight(1f))
                Text("$name ${inr(usual)}", style = T.tiny)
            }
        }
        if (spent > 0 || usual > 0) PaceLine(ym, today, daily, if (current) byDay else emptyList(), Modifier.padding(top = 12.dp))
    }
}

fun ordinal(n: Int): String = "$n" + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/** Spending adding up through the month, over a dashed line of how it usually does. */
@Composable
private fun PaceLine(ym: YearMonth, today: LocalDate, daily: Map<LocalDate, Long>, usual: List<Long>, modifier: Modifier) {
    val n = ym.lengthOfMonth()
    val upTo = if (ym == YearMonth.from(today)) today.dayOfMonth else n
    val run = remember(daily, ym, upTo) {
        var sum = 0L
        (1..upTo).map { sum += daily[ym.atDay(it)] ?: 0L; sum }
    }
    val grown = growth(1f, 150)
    val max = maxOf(run.lastOrNull() ?: 0L, usual.lastOrNull() ?: 0L).coerceAtLeast(1)
    Canvas(modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics {}) {
        val r = 4.5.dp.toPx()
        val w = size.width - r * 2
        val h = size.height - r * 2
        fun x(day: Int) = r + w * (day - 1) / (n - 1)
        fun y(v: Long) = r + h * (1f - v.toFloat() / max)
        // Steps, since money leaves in one go: a slope between two days would draw spending that never happened.
        fun steps(l: List<Long>) = Path().apply {
            l.forEachIndexed { i, v ->
                if (i == 0) moveTo(x(1), y(v)) else { lineTo(x(i + 1), y(l[i - 1])); lineTo(x(i + 1), y(v)) }
            }
        }
        drawLine(C.line, Offset(0f, size.height - r), Offset(size.width, size.height - r), 1.dp.toPx())
        if (usual.size == n) drawPath(steps(usual), C.barOff, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
        if (run.isEmpty()) return@Canvas
        val end = x(run.size)
        clipRect(right = (end + r) * grown.value) {
            val line = steps(run)
            val fill = Path().apply { addPath(line); lineTo(end, size.height - r); lineTo(x(1), size.height - r); close() }
            drawPath(fill, Brush.verticalGradient(listOf(C.heat[2].copy(alpha = .28f), C.heat[2].copy(alpha = .03f))))
            drawPath(line, C.heat[3], style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
            drawCircle(C.bg, r, Offset(end, y(run.last())))
            drawCircle(C.today, r * .75f, Offset(end, y(run.last())))
        }
    }
}

/** What still needs the user's eye. Gone once there's nothing left. */
@Composable
private fun ReviewRow(s: AppState, modifier: Modifier, onClick: () -> Unit) {
    val check = s.questions.size + s.gaps.size
    val payees = s.unfiled.size
    if (check + payees == 0) return
    val title = when {
        check == 0 -> "Sort $payees ${if (payees == 1) "payee" else "payees"}"
        payees == 0 -> "Check $check ${if (check == 1) "amount" else "amounts"}"
        else -> "Check $check, sort $payees ${if (payees == 1) "payee" else "payees"}"
    }
    val money = s.unfiled.sumOf { it.total }
    Row(modifier.fillMaxWidth().press(onClick).frost(18.dp).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(C.today))
        Spacer(Modifier.width(12.dp))
        Text(title, style = T.body, modifier = Modifier.weight(1f))
        if (money > 0) Text("${inrShort(money)} unsorted", style = T.tiny)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = C.faint, modifier = Modifier.size(20.dp))
    }
}

/** Heat bucket for a day's spend against an ordinary day's share of the usual month. */
fun level(amount: Long, perDay: Long): Int = when {
    perDay <= 0 -> if (amount > 0) 1 else 0
    amount < perDay / 2 -> 0
    amount < perDay -> 1
    amount < perDay * 3 -> 2
    else -> 3
}

/** 1.7k, 25k, 30: tight enough for a calendar cell. */
fun short(paise: Long): String {
    val r = paise / 100
    return when {
        r >= 10_000 -> "${r / 1000}k"
        r >= 1_000 -> String.format(Locale.US, "%.1fk", r / 1000.0).replace(".0k", "k")
        else -> "$r"
    }
}

@Composable
private fun Calendar(
    modifier: Modifier, ym: YearMonth, today: LocalDate, daily: Map<LocalDate, Long>, perDay: Long, sel: LocalDate,
    prev: (() -> Unit)?, next: (() -> Unit)?, onPick: (LocalDate) -> Unit,
) {
    val gap = 6.dp
    val back by rememberUpdatedState(prev)
    val ahead by rememberUpdatedState(next)
    val swipe = Modifier.pointerInput(Unit) {
        var dx = 0f
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f },
            onDragEnd = { if (dx > 48.dp.toPx()) back?.invoke() else if (dx < -48.dp.toPx()) ahead?.invoke() },
        ) { change, by -> change.consume(); dx += by }
    }
    FrostCard(modifier.then(swipe), pad = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, style = T.tiny.copy(color = C.faint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            AnimatedContent(
                ym, label = "month",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(320)) { it / 3 * dir } + fadeIn(tween(320))) togetherWith
                        (slideOutHorizontally(tween(320)) { -it / 3 * dir } + fadeOut(tween(200))) using SizeTransform(clip = false)
                },
            ) { ym ->
            val first = ym.atDay(1)
            val offset = first.dayOfWeek.value - 1
            val weeks = (offset + ym.lengthOfMonth() + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(weeks) { w ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(7) { i ->
                        val n = w * 7 + i - offset + 1
                        if (n < 1 || n > ym.lengthOfMonth()) Spacer(Modifier.weight(1f))
                        else {
                            val d = first.withDayOfMonth(n)
                            DayCell(d, daily[d] ?: 0L, perDay, d.isAfter(today), d == sel) { onPick(d) }
                        }
                    }
                }
            }
            }
            }
        }
    }
}

@Composable
private fun MonthArrow(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(C.card).alpha(if (onClick != null) 1f else .35f)
            .then(if (onClick != null) Modifier.press(onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = C.ink, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun RowScope.DayCell(d: LocalDate, amount: Long, perDay: Long, future: Boolean, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val lvl = level(amount, perDay)
    val bg = if (future) C.bg else if (amount == 0L) C.noSpend else C.heat[lvl]
    val fg = if (future) C.faint else if (amount > 0 && lvl >= 2) Color.White else C.ink
    Column(
        Modifier.weight(1f).aspectRatio(1.14f).clip(shape).background(bg)
            .then(if (selected) Modifier.border(2.dp, C.today, shape) else Modifier)
            .clearAndSetSemantics {
                contentDescription = dayLabel(d) + if (future) "" else if (amount > 0) ", ${inr(amount)} spent" else ", nothing spent"
                role = Role.Button
                onClick { onClick(); true }
            }
            .press(onClick).padding(horizontal = 5.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("${d.dayOfMonth}", style = T.tiny.copy(color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp))
        if (!future && amount > 0) Text(
            short(amount), style = T.tiny.copy(color = fg, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 11.sp, fontFeatureSettings = "tnum"),
            textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The month's money as one bar to scale, then its five biggest categories. */
@Composable
private fun WhereItWent(modifier: Modifier, cats: List<CatTotal>, open: (com.rohan.spend.data.Cat) -> Unit, more: () -> Unit) {
    val total = cats.sumOf { it.total }
    if (total <= 0) return
    val top = cats.filter { it.total > 0 }.take(5)
    val rest = total - top.sumOf { it.total }
    FrostCard(modifier, pad = 14.dp) {
        Column {
            val grown = growth(1f, 200)
            Row(
                Modifier.padding(horizontal = 2.dp).padding(top = 2.dp, bottom = 8.dp).fillMaxWidth().height(18.dp)
                    .graphicsLayer { scaleX = grown.value.coerceAtLeast(.001f); transformOrigin = TransformOrigin(0f, .5f) }.clip(RoundedCornerShape(6.dp)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                top.forEach { c -> Box(Modifier.weight(c.total.toFloat() / total).fillMaxHeight().background(c.cat.style().fg)) }
                if (rest > 0) Box(Modifier.weight(rest.toFloat() / total).fillMaxHeight().background(C.barOff))
            }
            top.forEach { c ->
                Row(Modifier.fillMaxWidth().press({ open(c.cat) }).padding(horizontal = 2.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    CatIcon(c.cat, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(c.cat.label, style = T.body, maxLines = 1, modifier = Modifier.weight(1f))
                    val pct = (c.total * 100 + total / 2) / total
                    Text(if (pct < 1) "<1%" else "$pct%", style = T.tiny, modifier = Modifier.padding(end = 12.dp))
                    Text(inr(c.total), style = T.num, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 76.dp))
                }
            }
            if (rest > 0) Row(Modifier.fillMaxWidth().press(more).padding(start = 50.dp, top = 9.dp, bottom = 5.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${cats.size - top.size} more", style = T.label, modifier = Modifier.weight(1f))
                Text(inr(rest), style = T.num.copy(color = C.muted))
            }
        }
    }
}
