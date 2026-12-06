package dev.cardwallet.applecard.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import dev.cardwallet.applecard.data.Category
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Merchant logos, looked up by the merchant's website (e.g. dominos.com) and kept on the phone.
 * Only the domain is ever sent (no amounts, dates or anything about you); it can be turned off in
 * Account Details. Unknown merchants fall back to Wallet-style category tiles.
 */
object LogoLoader {
    /** Mirrors Account Details → Merchant Logos. */
    @Volatile var enabled: Boolean = true

    private val memory = LruCache<String, ImageBitmap>(200)
    private val missing = HashSet<String>()
    private val locks = HashMap<String, Mutex>()
    private const val MISS_TTL = 7L * 24 * 3600 * 1000

    private fun lock(key: String) = synchronized(locks) { locks.getOrPut(key) { Mutex() } }

    fun cached(key: String): ImageBitmap? = memory.get(key)

    /** [key] names the cache entry; [url] is where to fetch it (a merchant favicon or an Apple product image). */
    suspend fun load(ctx: Context, key: String, url: String): ImageBitmap? {
        memory.get(key)?.let { return it }
        if (key in missing) return null
        return lock(key).withLock {
            memory.get(key)?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "logos").apply { mkdirs() }
                val safe = key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
                val file = File(dir, "$safe.png")
                val miss = File(dir, "$safe.none")
                if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < MISS_TTL) { missing += key; return@withContext null }
                val bytes = if (file.exists()) file.readBytes() else runCatching { fetch(url) }.getOrNull()?.also { file.writeBytes(it) }
                val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                // Tiny images are generic placeholders (e.g. a 16px globe), not real logos.
                if (bmp == null || bmp.width < 32) {
                    file.delete(); runCatching { miss.writeText("") }; missing += key
                    null
                } else bmp.asImageBitmap().also { memory.put(key, it) }
            }
        }
    }

    private fun fetch(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
        return try {
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }.takeIf { it.size in 100..2_000_000 }
        } finally { c.disconnect() }
    }

    fun faviconUrl(domain: String) = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
}

/** The logo for a merchant domain, or null while loading / when there isn't one. */
@Composable
fun rememberMerchantLogo(domain: String?): ImageBitmap? {
    val ctx = LocalContext.current
    val enabled = LogoLoader.enabled
    val logo by produceState(initialValue = domain?.let { LogoLoader.cached("d:$it") }, domain, enabled) {
        value = if (domain == null || !enabled) null else LogoLoader.load(ctx, "d:$domain", LogoLoader.faviconUrl(domain))
    }
    return logo
}

/** An image from Apple's own data (installment product pictures). */
@Composable
fun rememberRemoteImage(url: String?): ImageBitmap? {
    val ctx = LocalContext.current
    val img by produceState(initialValue = url?.let { LogoLoader.cached("u:$it") }, url) {
        value = if (url.isNullOrBlank() || !url.startsWith("https://")) null else LogoLoader.load(ctx, "u:$url", url)
    }
    return img
}

/** Wallet-style glyph for a spending category. */
fun categoryIcon(c: Category): ImageVector? = when (c) {
    Category.SHOPPING -> Icons.Default.ShoppingBag
    Category.FOOD -> Icons.Default.Restaurant
    Category.ENTERTAINMENT -> Icons.Default.Star
    Category.SERVICES -> Icons.Default.Storefront
    Category.TRANSPORTATION -> Icons.Default.DirectionsCar
    Category.HEALTH -> Icons.Default.MonitorHeart
    Category.TRAVEL -> Icons.Default.Flight
    Category.OTHER -> null
}
