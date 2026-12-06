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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.data.Category
import kotlin.math.cos
import kotlin.math.sin

/** Apple-logo silhouette (bitten apple with leaf), drawn in a 100×110 box. */
private const val APPLE_LOGO =
    "M50,30 C44,24 31,22 22,30 C9,42 11,70 22,87 C28,97 36,105 44,103 C48,102 52,102 56,103 " +
        "C64,105 72,97 78,87 C81,82 84,76 86,71 C77,67 72,59 72,50 C72,42 76,36 83,32 " +
        "C77,24 66,22 58,26 C55,28 52,29 50,30 Z " +
        "M50,24 C50,14 57,6 67,4 C67,14 60,22 50,24 Z"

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
    val logo = remember { PathParser().parsePathString(APPLE_LOGO).toPath() }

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

            // Logo, top-left, engraved into the card like the physical/Wallet card: an almost clear
            // fill so the card colour shows through, a light bevelled rim and a faint shadow edge.
            // Proportions measured from the Wallet card: ~16.5% of the card's height, width ≈ 0.79×
            // height, top-left at ~5.5% across / 4.5% down. The drawn shape spans x 9–86, y 4–105.
            val logoH = size.height * 0.165f
            val s = logoH / 101f
            val sx = s * 1.04f
            val px = 1f / s // one screen pixel in logo units
            translate(size.width * 0.055f - 9f * sx, size.height * 0.045f - 4f * s) {
                scale(sx, s, pivot = Offset.Zero) {
                    val rim = if (paidOff) Color(0xFFC4C4CA) else Color.White
                    // soft drop edge (below/right) — reads as the engraving's depth
                    translate(0.8f * px, 1.2f * px) {
                        drawPath(logo, Color.Black.copy(alpha = if (paidOff) 0.10f else 0.14f), style = Stroke(width = 1.6f * px))
                    }
                    // faint tint inside the engraving
                    drawPath(logo, rim.copy(alpha = if (paidOff) 0.10f else 0.16f))
                    // bright rim
                    drawPath(logo, rim.copy(alpha = if (paidOff) 0.9f else 0.78f), style = Stroke(width = 1.4f * px))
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
