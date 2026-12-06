package dev.cardwallet.applecard.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.cardwallet.applecard.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A version like 0.1.0-beta.1 or 1.2.0. A final release sorts after any beta of the same number. */
data class AppVersion(val major: Int, val minor: Int, val patch: Int, val beta: Int?) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int = compareValuesBy(this, other,
        { it.major }, { it.minor }, { it.patch }, { it.beta ?: Int.MAX_VALUE })

    override fun toString() = "$major.$minor.$patch" + (beta?.let { "-beta.$it" } ?: "")
    val label get() = if (beta != null) "$major.$minor.$patch Beta $beta" else "$major.$minor.$patch"

    companion object {
        private val re = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-beta\.?(\d+))?""", RegexOption.IGNORE_CASE)
        fun parse(s: String): AppVersion? = re.matchEntire(s.trim())?.destructured?.let { (a, b, c, d) ->
            AppVersion(a.toInt(), b.toInt(), c.toInt(), d.toIntOrNull())
        }
        val current: AppVersion get() = parse(BuildConfig.VERSION_NAME) ?: AppVersion(0, 0, 0, 0)
    }
}

data class ReleaseInfo(
    val version: AppVersion,
    val tag: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    /** Lower-case hex SHA-256 published by GitHub for the asset, if available. */
    val sha256: String?,
    val pageUrl: String,
    val prerelease: Boolean,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class Installing(val release: ReleaseInfo) : UpdateState
    data class Failed(val message: String, val release: ReleaseInfo? = null) : UpdateState
}

/**
 * In-app updater backed by GitHub Releases of the public repo. Updates are only installed if the
 * download matches GitHub's checksum AND is signed with the same key as the running app (Android
 * enforces the latter too). Installation goes through the system installer, which asks you to confirm.
 */
object Updater {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private const val PREFS = "updater"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_BETAS = "include_betas"
    private const val AUTO_INTERVAL_MS = 15 * 60 * 1000L

    /** The update sheet is showing (opened automatically for a new version, or from Account Details). */
    val sheetOpen = MutableStateFlow(false)

    private const val KEY_SKIPPED = "skipped_version"
    private const val KEY_LATER_VERSION = "later_version"
    private const val KEY_LATER_UNTIL = "later_until"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** "Later": don't offer this version again for a day. */
    fun later(ctx: Context, v: AppVersion) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_LATER_VERSION, v.toString())
            .putLong(KEY_LATER_UNTIL, System.currentTimeMillis() + DAY_MS).apply()
        sheetOpen.value = false
    }

    /** "Skip this version": never offer this version again (a newer one is still offered). */
    fun skip(ctx: Context, v: AppVersion) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_SKIPPED, v.toString()).apply()
        sheetOpen.value = false
    }

    /** Whether a found version should pop the sheet open by itself. */
    fun shouldOffer(ctx: Context, v: AppVersion): Boolean {
        val p = ctx.getSharedPreferences(PREFS, 0)
        if (p.getString(KEY_SKIPPED, null) == v.toString()) return false
        if (p.getString(KEY_LATER_VERSION, null) == v.toString() && System.currentTimeMillis() < p.getLong(KEY_LATER_UNTIL, 0)) return false
        return true
    }

    fun includeBetas(ctx: Context) = ctx.getSharedPreferences(PREFS, 0).getBoolean(KEY_BETAS, true)
    fun setIncludeBetas(ctx: Context, v: Boolean) = ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_BETAS, v).apply()

    /**
     * Quiet check whenever the app comes to the foreground: always on a fresh launch (nothing is known
     * yet in this process), otherwise at most every 15 minutes.
     */
    suspend fun autoCheck(ctx: Context) {
        val last = ctx.getSharedPreferences(PREFS, 0).getLong(KEY_LAST_CHECK, 0)
        val known = _state.value !is UpdateState.Idle
        if (known && System.currentTimeMillis() - last < AUTO_INTERVAL_MS) return
        check(ctx, quiet = true)
    }

    suspend fun check(ctx: Context, quiet: Boolean = false) {
        val before = _state.value
        if (before is UpdateState.Downloading || before is UpdateState.Installing || before is UpdateState.Checking) return
        // A quiet check keeps showing a found update while it looks again (the home Update button stays put).
        if (!(quiet && before is UpdateState.Available)) _state.value = UpdateState.Checking
        val result = runCatching { withContext(Dispatchers.IO) { fetchLatest(includeBetas(ctx)) } }
        // Only a successful check counts: a failed one (offline, no signal yet) is retried next time.
        if (result.isSuccess) ctx.getSharedPreferences(PREFS, 0).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        _state.value = result.fold(
            onSuccess = { r -> if (r != null && r.version > AppVersion.current) UpdateState.Available(r) else UpdateState.UpToDate(System.currentTimeMillis()) },
            onFailure = { if (quiet) (before as? UpdateState.Available ?: UpdateState.Idle) else UpdateState.Failed("Couldn't check for updates (${it.message ?: "network error"})") },
        )
    }

    private fun fetchLatest(includeBetas: Boolean): ReleaseInfo? {
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=100").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "card-wallet-android-updater")
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            return (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { !it.optBoolean("draft") && (includeBetas || !it.optBoolean("prerelease")) }
                .mapNotNull { r ->
                    val v = AppVersion.parse(r.optString("tag_name")) ?: return@mapNotNull null
                    val assets = r.optJSONArray("assets") ?: return@mapNotNull null
                    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", true) } ?: return@mapNotNull null
                    ReleaseInfo(
                        version = v, tag = r.optString("tag_name"), notes = r.optString("body"),
                        apkUrl = apk.getString("browser_download_url"), apkSize = apk.optLong("size"),
                        sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
                        pageUrl = r.optString("html_url"), prerelease = r.optBoolean("prerelease"),
                    )
                }
                .maxByOrNull { it.version }
        } finally { conn.disconnect() }
    }

    /** Android requires the user to allow installs from this app once. */
    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun downloadAndInstall(ctx: Context, release: ReleaseInfo) {
        val app = ctx.applicationContext
        _state.value = UpdateState.Downloading(release, 0f)
        val file = runCatching { withContext(Dispatchers.IO) { download(app, release) } }.getOrElse {
            _state.value = UpdateState.Failed("Download failed: ${it.message}", release); return
        }
        val problem = withContext(Dispatchers.IO) { verify(app, file, release) }
        if (problem != null) {
            file.delete(); _state.value = UpdateState.Failed(problem, release); return
        }
        _state.value = UpdateState.Installing(release)
        runCatching { withContext(Dispatchers.IO) { install(app, file) } }.onFailure {
            _state.value = UpdateState.Failed("Couldn't start the installer: ${it.message}", release)
        }
    }

    private fun download(ctx: Context, r: ReleaseInfo): File {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "update-${r.version}.apk")
        var url = URL(r.apkUrl)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) { // GitHub redirects release downloads to its CDN
            conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "card-wallet-android-updater")
            conn.connectTimeout = 15_000; conn.readTimeout = 30_000
            val code = conn.responseCode
            if (code in 300..399 && redirects++ < 5) {
                val next = URL(url, conn.getHeaderField("Location"))
                if (next.protocol != "https") error("insecure redirect")
                conn.disconnect(); url = next; continue
            }
            if (code != 200) error("HTTP $code")
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
        conn.inputStream.use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastEmit = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    output.write(buf, 0, n); done += n
                    if (total > 0 && done - lastEmit > 256 * 1024) {
                        lastEmit = done
                        _state.value = UpdateState.Downloading(r, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        conn.disconnect()
        return out
    }

    /** Returns a human-readable problem, or null when the file is safe to install. */
    private fun verify(ctx: Context, file: File, r: ReleaseInfo): String? {
        if (r.sha256 != null) {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (hex != r.sha256) return "The download was corrupted (checksum mismatch). Try again."
        }
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.path, flags) ?: return "The downloaded file isn't a valid app."
        if (archive.packageName != ctx.packageName) return "The update is for a different app."
        val mine = pm.getPackageInfo(ctx.packageName, flags)
        if (signatures(archive) != signatures(mine)) {
            return "This update is signed with a different key than the installed app. Uninstall this copy and install the release from GitHub once; future updates will then work."
        }
        return null
    }

    private fun signatures(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let {
            if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
        } else @Suppress("DEPRECATION") p.signatures
        return sigs.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("base.apk", 0, file.length()).use { out -> input.copyTo(out); session.fsync(out) }
            }
            val intent = Intent(ctx, InstallResultReceiver::class.java)
            val pi = PendingIntent.getBroadcast(ctx, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            session.commit(pi.intentSender)
        }
    }

    internal fun onInstallResult(status: Int, message: String?) {
        val r = (_state.value as? UpdateState.Installing)?.release
        _state.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> UpdateState.Idle // the app restarts into the new version
            PackageInstaller.STATUS_FAILURE_ABORTED -> r?.let { UpdateState.Available(it) } ?: UpdateState.Idle
            else -> UpdateState.Failed("Install failed${message?.let { ": $it" } ?: ""}", r)
        }
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // System confirmation dialog ("Do you want to update this app?")
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_INTENT)
            confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        Updater.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
