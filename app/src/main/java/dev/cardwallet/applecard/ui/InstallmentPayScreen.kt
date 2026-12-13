package dev.cardwallet.applecard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Pay extra toward one Monthly Installments plan.
 *
 * Apple applies a payment to the card balance first; anything above it goes to installments.
 * So the payment sent is (what's payable on the card now) + (the extra chosen here).
 */
@Composable
fun InstallmentPayScreen(vm: AppViewModel, id: String) {
    val a = rememberAnalytics(vm)
    val p = a.data.installments.firstOrNull { it.id == id }
    val cardFirst = a.payableBalance
    val paidSoFar = p?.let { it.paidToDate ?: it.remaining?.let { r -> it.total - r } ?: it.schedule.sumOf { s -> s.paid } } ?: 0.0
    val remaining = p?.let { it.remaining ?: (it.total - paidSoFar) } ?: 0.0
    // This month's installment is already part of the card balance, so it isn't counted twice.
    val maxExtra = round(max(0.0, remaining - (p?.dueNow ?: 0.0)) * 100) / 100
    val monthly = p?.monthly?.takeIf { it > 0 }
    var extra by remember { mutableDoubleStateOf(min(monthly ?: maxExtra, maxExtra)) }
    var other by remember { mutableStateOf(false) }
    val total = round((cardFirst + extra) * 100) / 100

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
            Text("Pay More", style = Wallet.Title2)
            if (p == null || !p.active || maxExtra <= 0.0) {
                Text(
                    if (p == null) "This installment plan wasn't found." else "There's nothing extra left to pay on ${p.name}.",
                    style = Wallet.Body.copy(color = Wallet.Secondary),
                )
                return@Column
            }
            Text("Pay ahead on ${p.name}. ${Fmt.money(maxExtra)} left after this month's installment.", style = Wallet.Body.copy(color = Wallet.Secondary))
            Spacer(Modifier.height(28.dp))

            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MerchantIcon(p.merchant ?: p.name, dev.cardwallet.applecard.data.Category.SHOPPING, size = 64.dp, imageUrl = p.imageUrl)
                Spacer(Modifier.height(14.dp))
                Text(Fmt.money(extra), color = Wallet.Text, fontSize = 52.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                Text("extra toward this installment", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            }
            Spacer(Modifier.height(22.dp))

            // Quick picks
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun chip(label: String, value: Double?, modifier: Modifier, onClick: () -> Unit = { value?.let { extra = it } }) {
                    val selected = value != null && kotlin.math.abs(extra - value) < 0.005
                    Box(
                        modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) Color.White else Wallet.Surface2)
                            .clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = if (selected) Color.Black else Wallet.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
                if (monthly != null && monthly < maxExtra - 0.005) chip("1 Month\n${Fmt.money(monthly)}", monthly, Modifier.weight(1f))
                chip("Pay Off\n${Fmt.money(maxExtra)}", maxExtra, Modifier.weight(1f))
                chip("Other\nAmount", null, Modifier.weight(1f)) { other = true }
            }
            Spacer(Modifier.height(24.dp))

            GroupCard {
                @Composable
                fun row(label: String, value: String, bold: Boolean = false) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(label, style = if (bold) Wallet.Headline else Wallet.Body, modifier = Modifier.weight(1f))
                        Text(value, style = if (bold) Wallet.Headline else Wallet.Body.copy(color = Wallet.Secondary), textAlign = TextAlign.End)
                    }
                }
                row("Card balance (paid first)", Fmt.money(cardFirst))
                HorizontalDivider(color = Wallet.Separator, thickness = 0.5.dp, modifier = Modifier.padding(start = 16.dp))
                row("Extra toward ${p.name}", Fmt.money(extra))
                HorizontalDivider(color = Wallet.Separator, thickness = 0.5.dp, modifier = Modifier.padding(start = 16.dp))
                row("Total payment", Fmt.money(total), bold = true)
            }
            Spacer(Modifier.height(10.dp))
            FootnoteText(
                if (cardFirst > 0.005) "Apple applies payments to your card balance first, so it's included here. Anything above it goes toward your installments."
                else "Your card balance is already paid, so this whole payment goes toward your installments."
            )
            if (a.data.installments.count { it.active } > 1) {
                Spacer(Modifier.height(6.dp))
                FootnoteText("With more than one active installment, Apple decides how the extra is split between them.")
            }
            Spacer(Modifier.height(140.dp))
        }

        if (p != null && p.active && maxExtra > 0.0) {
            PrimaryButton(
                "Pay ${Fmt.money(total)}",
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 32.dp, vertical = 20.dp).fillMaxWidth(),
                enabled = extra > 0.0,
            ) { vm.go(Screen.Payment(total)) }
        }
    }

    if (other) {
        var text by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", extra)) }
        AlertDialog(
            onDismissRequest = { other = false },
            containerColor = Wallet.Surface2,
            title = { Text("Extra Amount", color = Wallet.Text) },
            text = {
                Column {
                    OutlinedTextField(text, { text = it.filter { c -> c.isDigit() || c == '.' } }, prefix = { Text("$") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    Text("Up to ${Fmt.money(maxExtra)}", style = Wallet.Footnote)
                }
            },
            confirmButton = {
                TextButton({
                    text.toDoubleOrNull()?.let { extra = round(it.coerceIn(0.0, maxExtra) * 100) / 100 }
                    other = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton({ other = false }) { Text("Cancel") } },
        )
    }
}
