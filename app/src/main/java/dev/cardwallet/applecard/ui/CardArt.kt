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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.data.Category
import kotlin.math.cos
import kotlin.math.sin

/** Wallet's default glow before there's any spending to colour it with. */
private val DefaultGlow = listOf(Category.SHOPPING to 1.0, Category.FOOD to 0.8, Category.ENTERTAINMENT to 0.45, Category.SERVICES to 0.3)

/**
 * The card face. While there's a balance it glows with the colours of this cycle's spending
 * categories (Wallet-style); once the card is paid off it settles to plain titanium white.
 */
@Composable
fun CardArt(categoryWeights: Map<Category, Double>, lastFour: String?, paidOff: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val t by rememberInfiniteTransition(label = "sheen").animateFloat(
        0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    val weights: List<Pair<Category, Double>> = when {
        paidOff -> emptyList()
        else -> categoryWeights.filterValues { it > 0 }.toList().sortedByDescending { it.second }.take(4).ifEmpty { DefaultGlow }
    }
    val total = weights.sumOf { it.second }.coerceAtLeast(1.0)

    Box(modifier.fillMaxWidth().aspectRatio(1.586f).shadow(18.dp, shape).clip(shape)) {
        Canvas(Modifier.fillMaxSize()) {
            // titanium base
            drawRect(Brush.linearGradient(listOf(Color(0xFFF7F7F9), Color(0xFFE4E4EA), Color(0xFFF2F2F5)), Offset.Zero, Offset(size.width, size.height)))
            // one soft glow per category, each orbiting slowly
            weights.forEachIndexed { i, (cat, w) ->
                val share = (w / total).toFloat()
                val angle = (t * 2 * Math.PI + i * 2.1).toFloat()
                val cx = size.width * (0.35f + 0.25f * cos(angle) + i * 0.12f)
                val cy = size.height * (0.45f + 0.22f * sin(angle * 0.8f))
                val r = size.width * (0.35f + 0.55f * share)
                drawCircle(Brush.radialGradient(listOf(cat.color.copy(alpha = 0.95f), cat.color.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
            }
            // glassy highlight and a gentle edge shading
            drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent, Color.White.copy(alpha = 0.18f)),
                Offset(size.width * (t - 0.3f), 0f), Offset(size.width * (t + 0.5f), size.height)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.06f))))

            // App logo, top-left, engraved into the card: the launcher icon's tilted card (52×33, r 4.5,
            // turned -14°), with an almost clear fill, a light bevelled rim and a faint shadow edge.
            val markH = size.height * 0.15f
            val s = markH / 44.6f // the tilted card's bounding box is ~58.4 × 44.6 icon units
            val px = 1f / s // one screen pixel in icon units
            translate(size.width * 0.055f, size.height * 0.05f) {
                scale(s, s, pivot = Offset.Zero) {
                    rotate(-14f, pivot = Offset(29.2f, 22.3f)) {
                        val tl = Offset(29.2f - 26f, 22.3f - 16.5f)
                        val sz = Size(52f, 33f)
                        val r = CornerRadius(4.5f)
                        val rim = if (paidOff) Color(0xFFC4C4CA) else Color.White
                        // soft drop edge (below/right) — reads as the engraving's depth
                        drawRoundRect(Color.Black.copy(alpha = if (paidOff) 0.10f else 0.14f), tl + Offset(0.8f * px, 1.2f * px), sz, r,
                            style = Stroke(width = 1.6f * px))
                        // faint tint inside the engraving
                        drawRoundRect(rim.copy(alpha = if (paidOff) 0.10f else 0.16f), tl, sz, r)
                        // bright rim
                        drawRoundRect(rim.copy(alpha = if (paidOff) 0.9f else 0.78f), tl, sz, r, style = Stroke(width = 1.4f * px))
                    }
                }
            }
        }
        if (lastFour != null) Text(
            "•• $lastFour", color = if (paidOff) Color(0xFF8E8E93) else Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}
