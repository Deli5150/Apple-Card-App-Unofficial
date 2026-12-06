package dev.cardwallet.applecard.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.update.AppVersion
import dev.cardwallet.applecard.update.ReleaseInfo
import dev.cardwallet.applecard.update.UpdateState
import dev.cardwallet.applecard.update.Updater
import kotlinx.coroutines.launch

/** Home-screen banner shown when a newer release is on GitHub. */
@Composable
fun UpdateBanner() {
    val state by Updater.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    val release = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Installing -> s.release
        else -> null
    } ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wallet.Surface).clickable { open = true }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.SystemUpdate, null, tint = Wallet.Blue, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Update Available", style = Wallet.Headline)
            Text("Version ${release.version.label} is ready to install.", style = Wallet.Footnote)
        }
        Text("View", color = Wallet.Blue, fontSize = 16.sp)
    }
    if (open) UpdateDialog(onDismiss = { open = false })
}

/** "App Updates" group for Account Details. */
@Composable
fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    var betas by remember { mutableStateOf(Updater.includeBetas(ctx)) }
    var open by remember { mutableStateOf(false) }

    SectionHeader("App Updates")
    GroupCard {
        ListRow("Version", trailing = { Text(AppVersion.current.label, style = Wallet.Body.copy(color = Wallet.Secondary)) }, showChevron = false)
        val status = when (val s = state) {
            UpdateState.Idle -> null
            UpdateState.Checking -> "Checking…"
            is UpdateState.UpToDate -> "You're up to date"
            is UpdateState.Available -> "Version ${s.release.version.label} available"
            is UpdateState.Downloading -> "Downloading… ${(s.progress * 100).toInt()}%"
            is UpdateState.Installing -> "Installing…"
            is UpdateState.Failed -> s.message
        }
        ListRow(
            if (state is UpdateState.Available) "Install Update" else "Check for Updates", status,
            titleColor = Wallet.Blue, showChevron = state is UpdateState.Available,
            onClick = {
                if (state is UpdateState.Available || state is UpdateState.Failed && (state as UpdateState.Failed).release != null) open = true
                else scope.launch { Updater.check(ctx) }
            },
        )
        ListRow("Receive Beta Updates", "Get new features early from beta releases", showChevron = false, divider = false,
            trailing = {
                Switch(betas, { betas = it; Updater.setIncludeBetas(ctx, it); scope.launch { Updater.check(ctx, quiet = true) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = Wallet.Green))
            })
    }
    if (open) UpdateDialog(onDismiss = { open = false })
}

@Composable
fun UpdateDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    val release: ReleaseInfo = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Installing -> s.release
        is UpdateState.Failed -> s.release
        else -> null
    } ?: run { onDismiss(); return }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wallet.Surface2,
        title = { Text("Version ${release.version.label}", color = Wallet.Text) },
        text = {
            Column {
                Text("You have ${AppVersion.current.label}." + if (release.apkSize > 0) " Download size ${"%.1f".format(release.apkSize / 1_048_576.0)} MB." else "",
                    style = Wallet.Footnote)
                if (release.notes.isNotBlank()) Text(
                    release.notes.replace(Regex("[#*`]"), "").trim(), color = Wallet.Text, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 10.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                )
                when (val s = state) {
                    is UpdateState.Downloading -> LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth().padding(top = 14.dp), color = Wallet.Blue)
                    is UpdateState.Installing -> Text("Confirm the update in the system prompt.", style = Wallet.Footnote, modifier = Modifier.padding(top = 14.dp))
                    is UpdateState.Failed -> Text(s.message, color = Wallet.Red, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
                    else -> {}
                }
            }
        },
        confirmButton = {
            val busy = state is UpdateState.Downloading || state is UpdateState.Installing
            TextButton(enabled = !busy, onClick = {
                if (!Updater.canInstall(ctx)) Updater.openInstallPermissionSettings(ctx)
                else scope.launch { Updater.downloadAndInstall(ctx, release) }
            }) { Text(if (!Updater.canInstall(ctx)) "Allow Installs" else if (state is UpdateState.Failed) "Try Again" else "Install") }
        },
        dismissButton = {
            Row {
                TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl))) }) { Text("Release Page") }
                TextButton(onDismiss) { Text("Later") }
            }
        },
    )
}
