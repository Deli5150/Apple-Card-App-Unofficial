package dev.cardwallet.applecard.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.data.Category
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** iOS-style dark palette used across the app. */
object Wallet {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF1C1C1E)
    val Surface2 = Color(0xFF2C2C2E)
    val Surface3 = Color(0xFF3A3A3C)
    val Separator = Color(0xFF38383A)
    val Text = Color.White
    val Secondary = Color(0xFF8E8E93)
    val Tertiary = Color(0xFF636366)
    val Blue = Color(0xFF0A84FF)
    val Green = Color(0xFF30D158)
    val Orange = Color(0xFFFF9F0A)
    val Red = Color(0xFFFF453A)
    val Yellow = Color(0xFFFFD60A)
    val Purple = Color(0xFFBF5AF2)
    val Pink = Color(0xFFFF6FB1)

    val LargeTitle = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Text, letterSpacing = 0.2.sp)
    val Title2 = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Text)
    val Headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Text)
    val Body = TextStyle(fontSize = 17.sp, color = Text)
    val Callout = TextStyle(fontSize = 16.sp, color = Text)
    val Subhead = TextStyle(fontSize = 15.sp, color = Text)
    val Footnote = TextStyle(fontSize = 13.sp, color = Secondary)
    val Caption = TextStyle(fontSize = 12.sp, color = Secondary)
}

val Category.color: Color get() = Color(argb)

@Composable
fun WalletTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Wallet.Blue, background = Wallet.Bg, surface = Wallet.Surface,
            onSurface = Wallet.Text, onBackground = Wallet.Text, surfaceVariant = Wallet.Surface2,
        ),
        content = content,
    )
}

object Fmt {
    private val currency = NumberFormat.getCurrencyInstance(Locale.US)
    fun money(v: Double): String = currency.format(v)
    fun signedCredit(v: Double): String = if (v < 0) "+" + money(-v) else money(v)
    fun compact(v: Double): String = when {
        v >= 1000 -> "$" + String.format(Locale.US, "%,.0f", v)
        else -> "$" + String.format(Locale.US, "%.0f", v)
    }

    private val shortDate = DateTimeFormatter.ofPattern("M/d/yy")
    private val longDate = DateTimeFormatter.ofPattern("MMMM d, yyyy")
    private val dateTime = DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a")

    fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    /** "1 hour ago", "Yesterday", "Wednesday", "9/12/26" — like Wallet. */
    fun relative(ms: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = (now - ms) / 60_000
        val d = localDate(ms)
        val today = LocalDate.now()
        val days = ChronoUnit.DAYS.between(d, today)
        return when {
            minutes in 0..59 && days == 0L -> if (minutes <= 1) "Just now" else "$minutes minutes ago"
            days == 0L -> (minutes / 60).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
            days == 1L -> "Yesterday"
            days in 2..6 -> d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
            else -> d.format(shortDate)
        }
    }

    fun long(d: LocalDate): String = d.format(longDate)
    fun dateTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateTime)
    fun month(m: Int): String = java.time.Month.of(m).name.lowercase().replaceFirstChar { it.uppercase() }
}
