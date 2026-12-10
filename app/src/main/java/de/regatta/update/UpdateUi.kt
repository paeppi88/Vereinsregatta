package de.regatta.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.regatta.APP_VERSION
import de.regatta.AppPrefs
import de.regatta.backup.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private const val LATEST_API = "https://api.github.com/repos/paeppi88/vereinsregatta/releases/latest"
const val APK_DOWNLOAD = "https://github.com/paeppi88/vereinsregatta/releases/latest/download/Vereinsregatta.apk"

/** Changelog aus der App (assets/CHANGELOG.md). */
fun loadChangelog(ctx: Context): List<ChangelogEntry> =
    runCatching { ctx.assets.open("CHANGELOG.md").bufferedReader().use { parseChangelog(it.readText()) } }
        .getOrDefault(emptyList())

/** Fragt GitHub nach der neuesten Version. null = kein Netz, Fehler oder keine Antwort. */
suspend fun fetchLatestRelease(): LatestRelease? = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL(LATEST_API).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 5000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Vereinsregatta-App/$APP_VERSION")
            if (c.responseCode != 200) return@runCatching null
            latestFromGitHub(Json.parse(c.inputStream.bufferedReader().use { it.readText() }))
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}

fun openDownload(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK_DOWNLOAD)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Nach dem Startbildschirm: zuerst "Was ist neu" (einmal nach jedem Update), danach der Hinweis
 * auf eine neue Version (Prüfung höchstens einmal am Tag), danach [then] (z. B. Sicherungs-Erinnerung).
 */
@Composable
fun StartupNotices(then: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var changelog by remember {
        mutableStateOf(changelogToShow(loadChangelog(ctx), AppPrefs.lastSeenVersion(ctx), APP_VERSION))
    }
    LaunchedEffect(Unit) {
        // Kein Eintrag für diese Version: trotzdem als gesehen merken
        if (changelog.isEmpty() && AppPrefs.lastSeenVersion(ctx) != APP_VERSION) AppPrefs.setLastSeenVersion(ctx, APP_VERSION)
    }
    if (changelog.isNotEmpty()) {
        ChangelogDialog("Neu in Version $APP_VERSION", changelog) {
            AppPrefs.setLastSeenVersion(ctx, APP_VERSION)
            changelog = emptyList()
        }
        return
    }

    var update by remember { mutableStateOf<LatestRelease?>(null) }
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (!AppPrefs.updateCheck(ctx) || !updateCheckDue(AppPrefs.lastUpdateCheck(ctx), now)) return@LaunchedEffect
        val latest = fetchLatestRelease() ?: return@LaunchedEffect
        AppPrefs.setLastUpdateCheck(ctx, now)
        if (isNewer(latest.version, APP_VERSION)) update = latest
    }
    update?.let { u ->
        UpdateDialog(u, onDownload = { update = null; openDownload(ctx) }, onLater = { update = null })
    }
    then()
}

@Composable
fun ChangelogDialog(title: String, entries: List<ChangelogEntry>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                entries.forEach { e ->
                    if (entries.size > 1) Text("Version ${e.version}", style = MaterialTheme.typography.titleSmall)
                    e.items.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } }
    )
}

@Composable
fun UpdateDialog(u: LatestRelease, onDownload: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Version ${u.version} verfügbar") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Installiert ist Version $APP_VERSION.", style = MaterialTheme.typography.bodyMedium)
                if (u.notes.isNotBlank()) {
                    Text(u.notes.lines().joinToString("\n") { l -> if (l.startsWith("- ")) "•  " + l.drop(2) else l },
                        style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "Nach dem Herunterladen die Datei öffnen und \"Installieren\" tippen. " +
                        "Deine Daten bleiben erhalten.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = { TextButton(onClick = onDownload) { Text("Herunterladen") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Später") } }
    )
}
