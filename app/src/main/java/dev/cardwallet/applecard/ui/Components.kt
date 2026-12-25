package dev.cardwallet.applecard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.data.Bucket
import dev.cardwallet.applecard.data.Category
import dev.cardwallet.applecard.data.PayMethod
import dev.cardwallet.applecard.data.Transaction
import dev.cardwallet.applecard.data.TxType

val GroupShape = RoundedCornerShape(22.dp)

@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(GroupShape).background(Wallet.Surface), content = content)
}

@Composable
fun CircleButton(icon: ImageVector, desc: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Wallet.Surface2.copy(alpha = 0.92f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Wallet.Text, modifier = Modifier.size(22.dp)) }
}

@Composable
fun PillGroup(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.height(44.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Wallet.Surface2.copy(alpha = 0.92f)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

@Composable
fun PillIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp, 40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = Wallet.Text, modifier = Modifier.size(22.dp))
    }
}

/**
 * Full-screen page: scrolling content under a floating top bar (close/back + optional trailing
 * controls) with a soft fade so content slides beneath it — like Wallet's card screens.
 */
@Composable
fun WalletPage(
    onBack: () -> Unit,
    closeIcon: Boolean = false,
    title: String? = null,
    showTitleWhenScrolled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    trailing: @Composable RowScope.() -> Unit = {},
    centerTop: (@Composable () -> Unit)? = null,
    /** Replaces the back/close button (the home screen shows its update button there instead). */
    leading: (@Composable () -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Wallet.Bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = WindowInsets.statusBars.asPaddingTop() + 60.dp,
                bottom = WindowInsets.navigationBars.asPaddingBottom() + 110.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        val scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40
        Box(
            Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingTop() + 72.dp)
                .background(Brush.verticalGradient(listOf(Wallet.Bg, Wallet.Bg.copy(alpha = if (scrolled) 0.85f else 0f), Color.Transparent)))
        )
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) leading()
            else CircleButton(if (closeIcon) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, if (closeIcon) "Close" else "Back", onClick = onBack)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                when {
                    centerTop != null -> centerTop()
                    title != null && (scrolled || !showTitleWhenScrolled) -> Text(title, style = Wallet.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
            if (centerTop != null || title != null) Spacer(Modifier.width(0.dp))
        }
        overlay()
    }
}

@Composable
fun WindowInsets.asPaddingTop(): Dp = with(androidx.compose.ui.platform.LocalDensity.current) { getTop(this).toDp() }

@Composable
fun WindowInsets.asPaddingBottom(): Dp = with(androidx.compose.ui.platform.LocalDensity.current) { getBottom(this).toDp() }

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Wallet.Title2, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Wallet.Blue, fontSize = 17.sp, modifier = Modifier.clickable(onClick = onAction))
        trailing?.invoke()
    }
}

@Composable
fun Chevron() = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Wallet.Tertiary, modifier = Modifier.size(22.dp))

@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    subtitle2: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    divider: Boolean = true,
    titleColor: Color = Wallet.Text,
    onClick: (() -> Unit)? = null,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { leading(); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = Wallet.Headline.copy(color = titleColor), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = Wallet.Subhead.copy(color = Wallet.Secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle2 != null) Text(subtitle2, style = Wallet.Subhead.copy(color = Wallet.Secondary), maxLines = 1)
            }
            if (trailing != null) trailing()
            if (showChevron) Chevron()
        }
        if (divider) HorizontalDivider(Modifier.padding(start = if (leading != null) 66.dp else 14.dp), thickness = 0.5.dp, color = Wallet.Separator)
    }
}

/**
 * Merchant tile, Wallet-style: the merchant's logo when one is found, otherwise the category's
 * icon on its colour (payments get the card's gradient). [imageUrl] overrides the lookup, e.g. an
 * installment's product picture from Apple's own data.
 */
@Composable
fun MerchantIcon(name: String, category: Category, type: TxType = TxType.PURCHASE, size: Dp = 40.dp, imageUrl: String? = null) {
    val shape = RoundedCornerShape(size * 0.24f)
    val isPayment = type == TxType.PAYMENT || type == TxType.DAILY_CASH
    val logo = if (isPayment) null
        else imageUrl?.let { rememberRemoteImage(it) } ?: rememberMerchantLogo(dev.cardwallet.applecard.data.MerchantLogos.domainFor(name, type))
    if (logo != null) {
        Box(Modifier.size(size).clip(shape).background(Color.White), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(logo, name, Modifier.fillMaxSize().padding(size * 0.12f),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        }
        return
    }
    val glyph = if (isPayment) null else categoryIcon(category)
    val brush = when {
        isPayment -> Brush.linearGradient(listOf(Wallet.Yellow, Wallet.Orange, Wallet.Pink, Wallet.Purple))
        glyph != null -> Brush.linearGradient(listOf(category.color, androidx.compose.ui.graphics.lerp(category.color, Color.Black, 0.18f)))
        else -> {
            val h = (name.lowercase().hashCode() and 0x7fffffff) % 360
            Brush.linearGradient(listOf(Color.hsv(h.toFloat(), 0.45f, 0.62f), Color.hsv(h.toFloat(), 0.55f, 0.42f)))
        }
    }
    Box(Modifier.size(size).clip(shape).background(brush), contentAlignment = Alignment.Center) {
        when {
            isPayment -> Text("$", color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp)
            glyph != null -> androidx.compose.material3.Icon(glyph, null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
            else -> Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•", color = Color.White,
                fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp)
        }
    }
}

@Composable
fun CashPill(percent: Int) {
    Box(Modifier.padding(top = 3.dp).clip(RoundedCornerShape(5.dp)).background(Wallet.Surface3).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text("$percent%", fontSize = 11.sp, color = Wallet.Secondary, fontWeight = FontWeight.Medium)
    }
}

fun Transaction.subtitleLine(): String {
    val parts = mutableListOf<String>()
    if (pending) parts += "Pending"
    when {
        type == TxType.PAYMENT -> parts += description.takeIf { it != merchant } ?: "Payment"
        type == TxType.REFUND -> parts += "Refund"
        type == TxType.INTEREST -> parts += "Interest"
        method != PayMethod.UNKNOWN -> parts += method.label
        else -> {}
    }
    return parts.joinToString(" - ")
}

@Composable
fun TxRow(t: Transaction, divider: Boolean = true, onClick: () -> Unit) {
    ListRow(
        title = t.merchant,
        subtitle = t.subtitleLine().ifEmpty { null },
        subtitle2 = Fmt.relative(t.epochMillis),
        leading = { MerchantIcon(t.merchant, t.category, t.type) },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.signedCredit(t.amount), style = Wallet.Body)
                t.cashPercent?.takeIf { t.isSpend }?.let { CashPill(it) }
            }
        },
        divider = divider,
        onClick = onClick,
    )
}

@Composable
fun SearchFab(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(52.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(Wallet.Surface2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Default.Search, "Search", tint = Wallet.Text, modifier = Modifier.size(26.dp)) }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, dark: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(50.dp).clip(CircleShape)
            .background(if (dark) Wallet.Surface2 else if (enabled) Color.White else Color.White.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (dark) Wallet.Text else Color.Black, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** Stacked, category-coloured bars (Wallet "Activity" style). */
@Composable
fun SpendBars(
    buckets: List<Bucket>,
    modifier: Modifier = Modifier,
    highlightIndex: Int? = null,
    barWidthFraction: Float = 0.55f,
    maxValue: Double? = null,
) {
    val max = (maxValue ?: buckets.maxOfOrNull { it.total } ?: 0.0).coerceAtLeast(1.0)
    Canvas(modifier) {
        val n = buckets.size.coerceAtLeast(1)
        val slot = size.width / n
        val bw = slot * barWidthFraction
        buckets.forEachIndexed { i, b ->
            val x = i * slot + (slot - bw) / 2
            val h = (b.total / max * size.height).toFloat()
            val alpha = if (highlightIndex == null || highlightIndex == i) 1f else 0.45f
            if (b.total <= 0) {
                drawRoundRect(Wallet.Surface3, Offset(x, size.height - 3f), Size(bw, 3f), CornerRadius(bw / 2))
                return@forEachIndexed
            }
            // Gradient through the categories present, bottom→top, like Wallet's bars.
            val cats = b.byCategory.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(3)
            val colors = cats.map { it.key.color.copy(alpha = alpha) }.let { if (it.size == 1) it + it else it }
            drawRoundRect(
                brush = Brush.verticalGradient(colors.reversed(), startY = size.height - h, endY = size.height),
                topLeft = Offset(x, size.height - h), size = Size(bw, h), cornerRadius = CornerRadius(bw / 2.2f),
            )
        }
    }
}

@Composable
fun FootnoteText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Wallet.Caption, modifier = modifier.padding(horizontal = 12.dp))
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wallet.Surface2).padding(12.dp)) {
        Text(text, style = Wallet.Footnote.copy(color = Wallet.Text.copy(alpha = 0.8f)))
    }
}
