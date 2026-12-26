package com.rohan.spend.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rohan.spend.data.Mark
import com.rohan.spend.data.Part
import com.rohan.spend.data.Reading
import com.rohan.spend.data.Txn

private fun Part.colors(): Pair<Color, Color> = when (this) {
    Part.AMOUNT -> C.heat[3] to C.heat[0]
    Part.PAYEE -> Color(0xFFC4501F) to Color(0xFFFFE9E0)
    Part.ACCOUNT -> Color(0xFF1F6FC4) to Color(0xFFDEF0FF)
    Part.DATE -> Color(0xFF8A6A00) to Color(0xFFFFF3CC)
    Part.BALANCE -> C.green to Color(0xFFDFF5EA)
}

/** The bank's own message with each part we used marked in its colour, and a key underneath. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarkedSms(raw: Txn, modifier: Modifier = Modifier) {
    val marks = remember(raw) { Reading.marks(raw) }
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val text = remember(raw) {
        buildAnnotatedString {
            append(raw.body)
            marks.forEach { m -> addStyle(SpanStyle(color = m.part.colors().first, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1) }
        }
    }
    Column(modifier) {
        Text(
            text, style = T.small.copy(color = C.muted, lineHeight = 23.sp), onTextLayout = { laid = it },
            modifier = Modifier.fillMaxWidth().drawBehind { laid?.let { l -> marks.forEach { m -> behind(l, m) } } },
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            marks.map { it.part }.distinct().sortedBy { it.ordinal }.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(p.colors().first))
                    Spacer(Modifier.width(6.dp))
                    Text(if (p == Part.PAYEE && !raw.debit) "From" else p.label, style = T.tiny)
                }
            }
        }
    }
}

/** A rounded patch behind the marked words, one per line they run over. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.behind(l: TextLayoutResult, m: Mark) {
    if (m.range.last >= l.layoutInput.text.length) return
    val pad = 3.dp.toPx()
    for (line in l.getLineForOffset(m.range.first)..l.getLineForOffset(m.range.last)) {
        val from = maxOf(m.range.first, l.getLineStart(line))
        val to = minOf(m.range.last, l.getLineEnd(line, visibleEnd = true) - 1)
        if (to < from) continue
        val a = l.getBoundingBox(from)
        val b = l.getBoundingBox(to)
        drawRoundRect(m.part.colors().second, Offset(a.left - pad, a.top + 1.dp.toPx()), Size(b.right - a.left + pad * 2, a.height - 2.dp.toPx()), CornerRadius(6.dp.toPx()))
    }
}

/** Puts right what the message was read as. [raw] is the reading, [t] is what shows now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FixSheet(t: Txn, raw: Txn, onClose: () -> Unit, onSave: (amount: Long, debit: Boolean, name: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(t.payee) }
    var amount by rememberSaveable { mutableStateOf(plainRupees(t.amount)) }
    var debit by rememberSaveable { mutableStateOf(t.debit) }
    val paise = amount.toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: 0L
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onClose, sheetState = sheet, containerColor = Color(0xFFF7F8FB)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("Correct this payment", style = T.h2)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(if (debit) "Paid to" else "Came from") },
                supportingText = { Text("The name changes on every payment to them") })
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                amount, { v -> if (v.matches(Regex("""\d{0,9}(\.\d{0,2})?"""))) amount = v }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Amount") }, prefix = { Text("₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Row(Modifier.padding(top = 14.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Money out", debit, { debit = true })
                Chip("Money in", !debit, { debit = false })
            }
            PrimaryButton("Save", { if (paise > 0 && name.isNotBlank()) onSave(paise, debit, name) })
            if (t != raw) GhostButton("Use what the message said", { onSave(raw.amount, raw.debit, raw.payee) })
        }
    }
}

private fun plainRupees(paise: Long): String = paise.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()
