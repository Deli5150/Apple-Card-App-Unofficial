package dev.cardwallet.applecard.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.R
import dev.cardwallet.applecard.update.AppVersion
import dev.cardwallet.applecard.update.ReleaseInfo
import dev.cardwallet.applecard.update.UpdateState
import dev.cardwallet.applecard.update.Updater
import kotlinx.coroutines.launch

// The "Update available" sheet — the same design as the other apps (OnTrack, Apollo Delta, Watchlist,
// Delta Notes, StreamHub): app icon, NEW RELEASE pill, current → new version, Release Notes, a big
// Update button, then "Later" (asks again in a day) and "Skip this version" (never offers it again).

private val Accent = Wallet.Blue
private val AccentHi = Color(0xFF64B0FF)
private val AccentSoft = Color(0xFF0A84FF).copy(alpha = 0.18f)
private val CardHi = Color(0xFF1C1C1E)

/** Mounted once at the app root: opens the sheet by itself when a new version is found. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheetHost() {
    val ctx = LocalContext.current
    val state by Updater.state.collectAsState()
    val open by Updater.sheetOpen.collectAsState()
    val welcome by Welcome.showing.collectAsState()

    val available = (state as? UpdateState.Available)?.release
    LaunchedEffect(available?.version) {
        if (available != null && Updater.shouldOffer(ctx, available.version)) Updater.sheetOpen.value = true
    }

    val release = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Installing -> s.release
        is UpdateState.Failed -> s.release
        else -> null
    }
    if (!open || release == null || welcome == true) return // after the welcome sheet

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val busy = state is UpdateState.Downloading || state is UpdateState.Installing
    ModalBottomSheet(
        onDismissRequest = { if (!busy) Updater.later(ctx, release.version) },
        sheetState = sheetState,
        containerColor = Wallet.Bg,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 10.dp).size(40.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)))
        },
        contentWindowInsets = { WindowInsets(0) },
    ) {
        UpdatePromptContent(release, state, busy)
    }
}

@Composable
private fun UpdatePromptContent(release: ReleaseInfo, state: UpdateState, busy: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconImage(Modifier.padding(top = 8.dp).size(76.dp))

        Box(Modifier.padding(top = 14.dp).clip(RoundedCornerShape(8.dp)).background(AccentSoft).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text("NEW RELEASE", color = AccentHi, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        }
        Text("Update available", color = Wallet.Text, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 10.dp))
        Text(
            "See what’s new and get the latest version of Apple Card.", color = Wallet.Secondary, fontSize = 16.sp,
            lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Wallet.Tertiary)) { append("${AppVersion.current} → ") }
                withStyle(SpanStyle(color = AccentHi, fontWeight = FontWeight.Bold)) { append(release.version.toString()) }
            },
            fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp),
        )
        Row(
            Modifier.padding(top = 16.dp).clip(RoundedCornerShape(8.dp)).clickable { notes = !notes }.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Release Notes", color = Wallet.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Icon(if (notes) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = Wallet.Text, modifier = Modifier.padding(start = 2.dp).size(20.dp))
        }
        AnimatedVisibility(notes) {
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).background(CardHi)) {
                Text(
                    release.notes.ifBlank { "No notes for this release." }.replace(Regex("(?m)^#+\\s*"), "").replace("**", ""),
                    color = Wallet.Text, fontSize = 15.sp, lineHeight = 21.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
                )
            }
        }

        val error = message ?: (state as? UpdateState.Failed)?.message
        if (error != null) Text(error, color = Wallet.Red, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))

        // Update
        Row(
            Modifier.padding(top = 22.dp).fillMaxWidth().height(54.dp).clip(RoundedCornerShape(27.dp))
                .background(if (busy) Accent.copy(alpha = 0.75f) else Accent)
                .clickable(enabled = !busy) {
                    message = null
                    if (!Updater.canInstall(ctx)) {
                        message = "Allow Apple Card to install updates, then tap Update again."
                        Updater.openInstallPermissionSettings(ctx)
                    } else scope.launch { Updater.downloadAndInstall(ctx, release) }
                },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                when (state) {
                    is UpdateState.Downloading -> "Downloading ${(state.progress * 100).toInt()}%"
                    is UpdateState.Installing -> "Installing…"
                    else -> "Update"
                },
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            )
        }
        Row(Modifier.padding(top = 6.dp).fillMaxWidth()) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = !busy) { Updater.later(ctx, release.version) }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center) {
                Text("Later", color = Wallet.Secondary, fontSize = 16.sp)
            }
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = !busy) { Updater.skip(ctx, release.version) }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center) {
                Text("Skip this version", color = Wallet.Tertiary, fontSize = 16.sp)
            }
        }
    }
}

/** The launcher icon (its two adaptive layers), cropped the way a launcher shows it. */
@Composable
fun AppIconImage(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
        // Adaptive layers are 108 units with a 72-unit visible middle → scale 1.5 to fill the frame.
        val layer = Modifier.fillMaxSize().graphicsLayer(scaleX = 1.5f, scaleY = 1.5f)
        Image(painterResource(R.drawable.ic_launcher_background), null, layer)
        Image(painterResource(R.drawable.ic_launcher_foreground), null, layer)
    }
}

/** "App Updates" group for Account Details. */
@Composable
fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    var betas by remember { mutableStateOf(Updater.includeBetas(ctx)) }

    SectionHeader("App Updates")
    GroupCard {
        ListRow("Version", leading = { AppIconImage(Modifier.size(36.dp)) },
            trailing = { Text(AppVersion.current.label, style = Wallet.Body.copy(color = Wallet.Secondary)) }, showChevron = false)
        val status = when (val s = state) {
            UpdateState.Idle -> null
            UpdateState.Checking -> "Checking…"
            is UpdateState.UpToDate -> "You're up to date"
            is UpdateState.Available -> "Version ${s.release.version.label} available"
            is UpdateState.Downloading -> "Downloading… ${(s.progress * 100).toInt()}%"
            is UpdateState.Installing -> "Installing…"
            is UpdateState.Failed -> s.message
        }
        val hasRelease = state is UpdateState.Available || state is UpdateState.Downloading ||
            state is UpdateState.Installing || (state as? UpdateState.Failed)?.release != null
        ListRow(
            if (hasRelease) "View Update" else "Check for Updates", status,
            titleColor = Wallet.Blue, showChevron = hasRelease,
            onClick = {
                if (hasRelease) Updater.sheetOpen.value = true
                else scope.launch { Updater.check(ctx); if (Updater.state.value is UpdateState.Available) Updater.sheetOpen.value = true }
            },
        )
        ListRow("Receive Beta Updates", "Get new features early from beta releases", showChevron = false, divider = false,
            trailing = {
                Switch(betas, { betas = it; Updater.setIncludeBetas(ctx, it); scope.launch { Updater.check(ctx, quiet = true) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = Wallet.Green))
            })
    }
}

