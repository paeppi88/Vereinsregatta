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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.fillMaxWidth
import android.app.DownloadManager
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.launch
import java.io.File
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

/** Download im Browser (Notlösung, wenn das Herunterladen in der App nicht klappt). */
fun openDownload(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK_DOWNLOAD)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Lädt die APK der Version selbst herunter (nicht über den Download-Manager des Handys, der bei
 * manchen Geräten auf "Pause" hängen bleibt). onProgress bekommt 0..100 oder -1 (Größe unbekannt).
 * Ergebnis: die Datei oder eine Fehlermeldung.
 */
suspend fun downloadApk(ctx: Context, version: String, onProgress: (Int) -> Unit): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }   // alte Downloads weg
            val target = File(dir, "Vereinsregatta-$version.apk")
            val part = File(dir, "download.part")
            var url = URL("https://github.com/paeppi88/vereinsregatta/releases/download/v$version/Vereinsregatta.apk")
            // Weiterleitungen (github.com -> Dateiserver) selbst verfolgen
            fun open(u: URL): HttpURLConnection = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Vereinsregatta-App/$APP_VERSION")
            }
            var c = open(url)
            var hops = 0
            while (c.responseCode in 300..399 && hops < 5) {
                val loc = c.getHeaderField("Location") ?: error("Weiterleitung ohne Ziel")
                c.disconnect()
                url = URL(url, loc)
                hops++
                c = open(url)
            }
            if (c.responseCode != 200) {
                val code = c.responseCode
                c.disconnect()
                error("GitHub antwortet mit $code")
            }
            try {
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = -2
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else -1
                            if (pct != last) { last = pct; withContext(Dispatchers.Main) { onProgress(pct) } }
                        }
                        if (total > 0 && done != total) error("Download unvollständig")
                        if (done < 100_000) error("Download zu klein")
                    }
                }
            } finally {
                c.disconnect()
            }
            if (!part.renameTo(target)) error("Datei konnte nicht gespeichert werden")
            target
        }
    }

/**
 * Legt die heruntergeladene APK in den öffentlichen Ordner "Download" (ab Android 10, ohne
 * Berechtigung). Installiert wird von dort mit der Dateien-App. Bewusst KEINE Berechtigung
 * REQUEST_INSTALL_PACKAGES: damit stuft Google Play Protect die App als schädlich ein (v0.19.1).
 * Ergebnis: Dateiname im Ordner Download.
 */
suspend fun saveToDownloads(ctx: Context, file: File): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Dieses Android ist zu alt für den Download in der App" }
        val resolver = ctx.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val name = file.name
        // eigene ältere Kopie gleichen Namens entfernen (sonst entsteht "(1)")
        runCatching { resolver.delete(collection, "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(name)) }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("Datei konnte nicht angelegt werden")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Datei konnte nicht geschrieben werden")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        file.delete()
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: name
    }
}

/** Öffnet die Downloads (Dateien-App), damit man die APK antippen kann. */
fun openDownloads(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
        UpdateDialog(u, onClose = { update = null })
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

private sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(val percent: Int) : DownloadState
    data class Ready(val fileName: String) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * Hinweis auf eine neue Version. "Herunterladen" lädt in der App (mit Fortschritt) und legt die
 * Datei in den Ordner Download; von dort installiert man sie mit einem Tippen.
 * Bei Fehlern bleibt der Weg über den Browser.
 */
@Composable
fun UpdateDialog(u: LatestRelease, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<DownloadState>(DownloadState.Idle) }

    fun start() {
        state = DownloadState.Running(0)
        scope.launch {
            downloadApk(ctx, u.version) { state = DownloadState.Running(it) }
                .mapCatching { saveToDownloads(ctx, it).getOrThrow() }
                .onSuccess { state = DownloadState.Ready(it); openDownloads(ctx) }
                .onFailure { state = DownloadState.Failed(it.message ?: "Unbekannter Fehler") }
        }
    }

    val running = state is DownloadState.Running
    AlertDialog(
        onDismissRequest = { if (!running) onClose() },
        title = { Text("Version ${u.version} verfügbar") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Installiert ist Version $APP_VERSION.", style = MaterialTheme.typography.bodyMedium)
                when (val s = state) {
                    DownloadState.Idle -> {
                        if (u.notes.isNotBlank()) {
                            Text(u.notes.lines().joinToString("\n") { l -> if (l.startsWith("- ")) "•  " + l.drop(2) else l },
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("Deine Daten bleiben beim Update erhalten.", style = MaterialTheme.typography.bodySmall)
                    }
                    is DownloadState.Running -> {
                        Text(if (s.percent >= 0) "Wird heruntergeladen … ${s.percent} %" else "Wird heruntergeladen …")
                        if (s.percent >= 0) LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    is DownloadState.Ready -> {
                        Text(
                            "Heruntergeladen: \"${s.fileName}\" im Ordner Download.\n\n" +
                                "Die Datei antippen und \"Installieren\" (bzw. \"Aktualisieren\") wählen. " +
                                "Falls die Downloads nicht aufgehen: Dateien-App öffnen > Downloads.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    is DownloadState.Failed -> {
                        Text("Das hat nicht geklappt: ${s.message}", color = MaterialTheme.colorScheme.error)
                        Text(
                            "Du kannst es nochmal versuchen oder die Datei im Browser laden.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                DownloadState.Idle -> TextButton(onClick = { start() }) { Text("Herunterladen") }
                is DownloadState.Running -> {}
                is DownloadState.Ready -> TextButton(onClick = { openDownloads(ctx) }) { Text("Downloads öffnen") }
                is DownloadState.Failed -> TextButton(onClick = { start() }) { Text("Nochmal") }
            }
        },
        dismissButton = {
            when (state) {
                is DownloadState.Running -> {}
                is DownloadState.Failed -> TextButton(onClick = { openDownload(ctx); onClose() }) { Text("Im Browser") }
                is DownloadState.Ready -> TextButton(onClick = onClose) { Text("Schließen") }
                else -> TextButton(onClick = onClose) { Text("Später") }
            }
        }
    )
}
