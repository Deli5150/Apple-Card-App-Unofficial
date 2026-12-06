package dev.cardwallet.applecard.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.data.Category
import kotlin.math.cos
import kotlin.math.sin

/**
 * The card face: a titanium-white card whose glow is painted from this month's spending
 * categories (so it changes colour as you spend), with a slow drifting sheen.
 */
@Composable
fun CardArt(categoryWeights: Map<Category, Double>, lastFour: String?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val t by rememberInfiniteTransition(label = "sheen").animateFloat(
        0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    // No spending yet → plain titanium card; the glow only appears once there's activity to paint it with.
    val weights = categoryWeights.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(4)
    val total = weights.sumOf { it.value }.coerceAtLeast(1.0)

    Box(modifier.fillMaxWidth().aspectRatio(1.586f).shadow(18.dp, shape).clip(shape)) {
        Canvas(Modifier.fillMaxSize()) {
            // titanium base
            drawRect(Brush.linearGradient(listOf(Color(0xFFF7F7F9), Color(0xFFE4E4EA), Color(0xFFF2F2F5)), Offset.Zero, Offset(size.width, size.height)))
            // one soft glow per category, each orbiting slowly
            weights.forEachIndexed { i, e ->
                val share = (e.value / total).toFloat()
                val angle = (t * 2 * Math.PI + i * 2.1).toFloat()
                val cx = size.width * (0.35f + 0.25f * cos(angle) + i * 0.12f)
                val cy = size.height * (0.45f + 0.22f * sin(angle * 0.8f))
                val r = size.width * (0.35f + 0.55f * share)
                drawCircle(Brush.radialGradient(listOf(e.key.color.copy(alpha = 0.95f), e.key.color.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
            }
            // glassy highlight and a gentle edge shading
            drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent, Color.White.copy(alpha = 0.18f)),
                Offset(size.width * (t - 0.3f), 0f), Offset(size.width * (t + 0.5f), size.height)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.06f))))
        }
        Text(
            "Card", color = if (weights.isEmpty()) Color(0xFF8E8E93) else Color.White.copy(alpha = 0.92f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
        )
        if (lastFour != null) Text(
            "•• $lastFour", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}
