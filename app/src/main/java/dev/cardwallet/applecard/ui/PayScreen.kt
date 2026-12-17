package dev.cardwallet.applecard.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

@Composable
fun PayScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    // Only what has posted can be paid; pending purchases are paid once they post.
    // Extra toward installments is paid from the installment's own page.
    val max = a.payableBalance
    val pending = a.pendingBalance
    val statement = a.remainingStatement.coerceAtMost(max)
    val minimum = (a.data.summary.minimumPayment ?: 0.0).coerceAtMost(max)
    var amount by remember { mutableDoubleStateOf(if (statement > 0) statement else round(max * 0.48)) }
    var other by remember { mutableStateOf(false) }

    val due = a.data.summary.paymentDueEpoch?.let { Fmt.localDate(it) }
        ?: LocalDate.now().withDayOfMonth(1).plusMonths(2).minusDays(1)
    val dueText = "${due.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${due.dayOfMonth}"

    Box(Modifier.fillMaxSize().background(Wallet.Bg)) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF1A1A1C))
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(Wallet.Surface2).clickable { vm.back() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, "Close", tint = Wallet.Text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text("Choose Amount", style = Wallet.Title2)
            Text(
                if (statement > 0.005) "Pay ${Fmt.money(statement)} by 11:59 PM on $dueText to avoid interest."
                else "No payment due until 11:59 PM on $dueText.",
                style = Wallet.Body.copy(color = Wallet.Secondary),
            )
            Spacer(Modifier.height(18.dp))
            // With nothing payable yet the ring stays, grayed out and locked at $0.00.
            PaymentRing(amount, max, statement, minimum, pending = pending, onChange = { amount = it })
            Spacer(Modifier.height(18.dp))
            val (heading, body) = when {
                amount >= max - 0.005 && pending > 0.005 -> "Pay Your Available Balance" to "This pays everything that has posted. Pending purchases can be paid once they post."
                amount >= max - 0.005 -> "Pay Your Full Balance" to "Paying your full card balance frees up all of your available credit."
                amount >= statement - 0.005 && statement > 0 -> "Pay Your Statement Balance" to "Paying your statement balance in full means no interest charges this month."
                statement > 0 && amount < statement -> "Interest May Apply" to "If you pay less than your statement balance, interest is charged on the remaining amount."
                else -> "Pay More Toward Your Balance" to "Paying more of your card balance helps free up your available credit and reduces the amount to pay next month."
            }
            a.paymentInFlight?.let { p ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x33FF9F0A)).clickable { vm.go(Screen.Payments) }
                    .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, null, tint = Color(0xFFFF9F0A), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            p.pending -> "Your ${p.amount?.let(Fmt::money) ?: ""} payment is still processing."
                            p.title == "Autopay" -> "Autopay will pay ${p.amount?.let(Fmt::money) ?: "your balance"} on ${shortDay(p.date)}."
                            else -> "You have a ${p.amount?.let(Fmt::money) ?: ""} payment scheduled for ${shortDay(p.date)}."
                        }.replace("  ", " ") + " Check it before paying again.",
                        style = Wallet.Footnote.copy(color = Wallet.Text),
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            Text(heading, style = Wallet.Headline)
            Text(body, style = Wallet.Subhead.copy(color = Wallet.Secondary))
            if (pending > 0.005 && max > 0.0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${Fmt.money(pending)} in pending purchases isn't included. To pay extra toward a monthly installment, open it from Monthly Installments.",
                    style = Wallet.Footnote,
                )
            }
            Spacer(Modifier.height(8.dp))
            a.primaryBank?.let { b ->
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wallet.Surface2).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Default.AccountBalance, Wallet.Blue); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Pay From", style = Wallet.Footnote)
                        Text(b.label, style = Wallet.Body)
                    }
                    if (a.data.bankAccounts.size > 1) Text("Choose on next step", style = Wallet.Caption)
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.clickable { vm.go(Screen.Web("", "Learn More", hint = "")) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = Wallet.Blue, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("Learn More", color = Wallet.Blue, fontSize = 16.sp)
            }
            Row(Modifier.clickable { other = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Keyboard, null, tint = Wallet.Blue, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("Other Amount", color = Wallet.Blue, fontSize = 16.sp)
            }
            Spacer(Modifier.height(140.dp))
        }

        // One centred Pay button (scheduling isn't offered).
        PrimaryButton(
            "Pay ${Fmt.money(amount)}",
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 32.dp, vertical = 20.dp).fillMaxWidth(),
            enabled = amount > 0 && amount <= max + 0.005,
        ) { vm.go(Screen.Payment(amount)) }
    }

    if (other) {
        var text by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", amount)) }
        AlertDialog(
            onDismissRequest = { other = false },
            containerColor = Wallet.Surface2,
            title = { Text("Other Amount", color = Wallet.Text) },
            text = {
                OutlinedTextField(text, { text = it.filter { c -> c.isDigit() || c == '.' } }, prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            },
            confirmButton = {
                TextButton({
                    text.toDoubleOrNull()?.let { amount = it.coerceIn(0.0, max) }
                    other = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton({ other = false }) { Text("Cancel") } },
        )
    }
}

private fun shortDay(d: java.time.LocalDate) =
    "${d.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${d.dayOfMonth}"

/** Circular amount picker: drag the knob around the ring. */
@Composable
private fun PaymentRing(amount: Double, max: Double, statement: Double, minimum: Double, pending: Double, onChange: (Double) -> Unit) {
    val hasPending = pending > 0.005
    val enabled = max > 0.0
    val frac = if (enabled) (amount / max).toFloat().coerceIn(0f, 1f) else 0f
    val stmtFrac = if (enabled && statement > 0) (statement / max).toFloat() else -1f
    var lastFrac by remember { mutableStateOf(frac) }

    fun colorFor(f: Float): Color = when {
        !enabled -> Color(0xFF48484A)
        stmtFrac < 0 || f >= stmtFrac - 0.001f -> lerp(Color(0xFF9BE15D), Color(0xFF34C759), f)
        minimum > 0 && f < (minimum / max).toFloat() -> Color(0xFFFF453A)
        else -> lerp(Color(0xFFFF9F0A), Color(0xFFFFD60A), f / stmtFrac)
    }

    Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(max) {
                if (!enabled) return@pointerInput
                fun update(p: Offset) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    var ang = atan2(p.x - c.x, -(p.y - c.y)) // 0 at top, clockwise
                    if (ang < 0) ang += (2 * PI).toFloat()
                    var f = (ang / (2 * PI)).toFloat()
                    // don't let the knob jump across the 12 o'clock seam
                    if (lastFrac > 0.8f && f < 0.2f) f = 1f
                    if (lastFrac < 0.2f && f > 0.8f) f = 0f
                    lastFrac = f
                    val v = round(f * max * 100) / 100
                    // snap to the meaningful amounts
                    val snapped = listOf(statement, max, minimum).filter { it > 0 }.firstOrNull { kotlin.math.abs(it - v) < max * 0.015 } ?: v
                    onChange(snapped)
                }
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        e.changes.firstOrNull()?.let { if (it.pressed) { update(it.position); it.consume() } }
                    }
                }
            },
        ) {
            val stroke = size.minDimension * 0.13f
            val r = size.minDimension / 2f - stroke / 2f - 8f
            val c = center
            val arcRect = Rect(c - Offset(r, r), Size(r * 2, r * 2))
            drawCircle(Color(0xFF2C2C2E), r, c, style = Stroke(stroke))
            val col = colorFor(frac)
            rotate(-90f, c) {
                drawArc(
                    Brush.sweepGradient(listOf(lerp(col, Color.White, 0.25f), col, col), c),
                    0f, 360f * frac, false, arcRect.topLeft, arcRect.size, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            // statement-balance marker
            if (stmtFrac in 0f..1f && stmtFrac < 0.999f) {
                val ang = 2 * PI * stmtFrac - PI / 2
                drawCircle(Color.Black, stroke * 0.16f, Offset(c.x + r * cos(ang).toFloat(), c.y + r * sin(ang).toFloat()))
            }
            // knob
            val ka = 2 * PI * frac - PI / 2
            val kp = Offset(c.x + r * cos(ka).toFloat(), c.y + r * sin(ka).toFloat())
            drawCircle(Color.Black.copy(alpha = 0.25f), stroke * 0.55f, kp + Offset(0f, 3f))
            drawCircle(if (enabled) Color.White else Color(0xFF8E8E93), stroke * 0.52f, kp)
            drawCircle(col, stroke * 0.36f, kp)

            // curved captions inside the ring
            drawIntoCanvas { canvas ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color(0xFF8E8E93).toArgb(); textSize = stroke * 0.26f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    letterSpacing = 0.12f; textAlign = Paint.Align.CENTER
                }
                val inner = r - stroke * 0.95f
                val top = android.graphics.Path().apply { addArc(c.x - inner, c.y - inner, c.x + inner, c.y + inner, 200f, 140f) }
                canvas.nativeCanvas.drawTextOnPath("${if (hasPending) "AVAILABLE TO PAY" else "CARD BALANCE"}: ${Fmt.money(max)}", top, 0f, 0f, paint)
                val innerB = inner - paint.textSize * 0.2f
                val bottom = android.graphics.Path().apply { addArc(c.x - innerB, c.y - innerB, c.x + innerB, c.y + innerB, 160f, -140f) }
                val caption = when {
                    !enabled && hasPending -> "${Fmt.money(pending)} STILL PENDING"
                    !enabled -> "NOTHING TO PAY RIGHT NOW"
                    stmtFrac < 0 || frac >= stmtFrac - 0.001f -> "NO INTEREST CHARGES"
                    else -> "INTEREST CHARGES MAY APPLY"
                }
                canvas.nativeCanvas.drawTextOnPath(caption, bottom, 0f, paint.textSize * 0.9f, paint)
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            val textColor = if (enabled) Wallet.Text else Wallet.Secondary
            Text("$", color = textColor, fontSize = 28.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
            Text(String.format(java.util.Locale.US, "%,.2f", amount), color = textColor, fontSize = min(56f, 380f / (amount.toLong().toString().length + 3)).sp, fontWeight = FontWeight.Medium)
        }
    }
}
