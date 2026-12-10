package de.regatta

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.regatta.backup.BackupData
import de.regatta.backup.BackupException
import de.regatta.backup.AutoBackupStore
import de.regatta.backup.BackupStore
import de.regatta.backup.isValidMailAddress
import de.regatta.backup.formatBackupTime
import de.regatta.backup.summary
import de.regatta.export.LogoStore
import de.regatta.export.PdfOrientation
import kotlinx.coroutines.launch

/** Einstellungen: Vereinslogo für den PDF-Kopf und Datensicherung. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }          // erhöht = Logo neu laden
    val logo = remember(version) { LogoStore.load(ctx) }
    var message by remember { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            message = if (LogoStore.save(ctx, uri)) "Logo übernommen." else "Das Bild konnte nicht gelesen werden."
            version++
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Vereinslogo", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Erscheint oben links auf jedem PDF-Export (Regatta und Meisterschaft). " +
                            "Am besten ein quadratisches Bild, PNG mit transparentem Hintergrund. " +
                            "Solange kein Logo gewählt ist, steht dort das App-Symbol.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Box(
                        Modifier.size(120.dp).border(1.dp, MaterialTheme.colorScheme.outline),
                        contentAlignment = Alignment.Center
                    ) {
                        if (logo != null) {
                            Image(logo.asImageBitmap(), contentDescription = "Vereinslogo", Modifier.size(110.dp))
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AppIcon(72.dp)
                                Text("App-Symbol", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { pick.launch("image/*") }) {
                            Text(if (logo == null) "Logo auswählen" else "Anderes Logo")
                        }
                        if (logo != null) {
                            OutlinedButton(onClick = { LogoStore.delete(ctx); version++; message = "Logo entfernt." }) {
                                Text("Entfernen")
                            }
                        }
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            PdfFormatCard()
            SplashCard()
            UpdateCard()
            AutoBackupCard()
            MailBackupCard()
            BackupCard(onLogoChanged = { version++ })
            Text(
                "Die Regattaleitung trägst du je Regatta ein: auf der Startseite bei der Regatta ⋮ > \"Bearbeiten\".",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** Eine Sicherung, die nach Rückfrage eingelesen werden soll. */
private class PendingRestore(val data: BackupData, val undo: Boolean)

/**
 * Datensicherung: alles in eine Datei (teilen oder speichern) und wieder einlesen.
 * Vor dem Einlesen wird der bisherige Stand aufgehoben und kann wiederhergestellt werden.
 */
@Composable
private fun BackupCard(onLogoChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val last = remember(refresh) { BackupStore.lastBackupAt(ctx) }
    val undoSince = remember(refresh) { BackupStore.undoAvailableSince(ctx) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<PendingRestore?>(null) }

    fun work(block: suspend () -> String?) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            message = try {
                block()
            } catch (e: BackupException) {
                e.message
            } catch (e: Exception) {
                "Fehler: ${e.message}"
            }
            busy = false
            refresh++
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work { BackupStore.saveTo(ctx, uri) ?: "Sicherung gespeichert." }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { pending = PendingRestore(BackupStore.read(ctx, uri), undo = false); null }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Datensicherung", style = MaterialTheme.typography.titleMedium)
            Text(
                "Speichert alle Regatten, Meldungen, Läufe und Zeiten, Bootsklassen, Meisterschafts-" +
                    "Einstellungen (mit Gästen) und das Logo in einer Datei. Bewahre sie außerhalb des " +
                    "Handys auf, z. B. in Google Drive oder per Mail an dich selbst.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                if (last == null) "Noch keine Sicherung erstellt." else "Letzte Sicherung: ${formatBackupTime(last)}",
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { work { BackupStore.share(ctx) } }) { Text("Sicherung teilen") }
                OutlinedButton(enabled = !busy, onClick = { save.launch(BackupStore.suggestedName()) }) { Text("Als Datei speichern") }
            }
            HorizontalDivider()
            Text(
                "Einlesen ersetzt alle Daten auf diesem Handy durch die Sicherung (z. B. nach einem Handywechsel).",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("*/*")) }) { Text("Sicherung einlesen …") }
            if (undoSince != null) {
                TextButton(
                    enabled = !busy,
                    onClick = { work { pending = PendingRestore(BackupStore.readUndo(ctx), undo = true); null } }
                ) { Text("Stand vor dem letzten Einlesen wiederherstellen") }
            }
            if (busy) Text("Bitte warten …", style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }

    pending?.let { p ->
        val sum = p.data.summary()
        val created = if (sum.createdAt > 0L) formatBackupTime(sum.createdAt) else "unbekannt"
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (p.undo) "Vorherigen Stand wiederherstellen?" else "Sicherung einlesen?") },
            text = {
                Text(
                    (if (p.undo) "Stand vom $created\n" else "Sicherung vom $created (App v${sum.appVersion})\n") +
                        sum.text() + "\n\n" +
                        "Alle Daten auf diesem Handy werden dadurch ersetzt. Der jetzige Stand wird vorher " +
                        "aufgehoben und kann hier wiederhergestellt werden."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    work {
                        BackupStore.restore(ctx, p.data)
                        onLogoChanged()
                        (if (p.undo) "Vorheriger Stand wiederhergestellt: " else "Sicherung eingelesen: ") + sum.text()
                    }
                }) { Text("Ersetzen") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Abbrechen") } }
        )
    }
}

/** Startbildschirm mit App-Symbol beim Öffnen an/aus. */
@Composable
private fun SplashCard() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(AppPrefs.showSplash(ctx)) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("Startbildschirm", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Beim Öffnen der App kurz das App-Symbol zeigen (Antippen überspringt).",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Switch(checked = on, onCheckedChange = { on = it; AppPrefs.setShowSplash(ctx, it) })
        }
    }
}

/** Update-Prüfung bei GitHub, "Jetzt prüfen" und das Changelog. */
@Composable
private fun UpdateCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(AppPrefs.updateCheck(ctx)) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<de.regatta.update.LatestRelease?>(null) }
    var showChangelog by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Updates", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Installiert: Version $APP_VERSION. Beim Start höchstens einmal am Tag bei GitHub " +
                            "nach einer neuen Version suchen (braucht Internet, sonst passiert nichts).",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = on, onCheckedChange = { on = it; AppPrefs.setUpdateCheck(ctx, it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !checking, onClick = {
                    checking = true; status = null
                    scope.launch {
                        val latest = de.regatta.update.fetchLatestRelease()
                        checking = false
                        status = when {
                            latest == null -> "Keine Verbindung zu GitHub."
                            de.regatta.update.isNewer(latest.version, APP_VERSION) -> { found = latest; null }
                            else -> "Du hast die neueste Version."
                        }
                        if (latest != null) AppPrefs.setLastUpdateCheck(ctx, System.currentTimeMillis())
                    }
                }) { Text(if (checking) "Suche …" else "Jetzt prüfen") }
                OutlinedButton(onClick = { showChangelog = true }) { Text("Was ist neu?") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    found?.let { u ->
        de.regatta.update.UpdateDialog(
            u,
            onDownload = { found = null; de.regatta.update.openDownload(ctx) },
            onLater = { found = null }
        )
    }
    if (showChangelog) {
        de.regatta.update.ChangelogDialog(
            "Änderungen",
            de.regatta.update.loadChangelog(ctx).take(10)
        ) { showChangelog = false }
    }
}

/** Automatische Sicherung in einen Ordner auf dem Handy. */
@Composable
private fun AutoBackupCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val folder = remember(refresh) { AutoBackupStore.folderName(ctx) }
    val last = remember(refresh) { AutoBackupStore.lastAutoAt(ctx) }
    val error = remember(refresh) { AutoBackupStore.lastAutoError(ctx) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun backupNow() {
        if (busy) return
        busy = true
        scope.launch {
            message = runCatching { AutoBackupStore.runAuto(ctx, force = true) }.getOrElse { "Fehler: ${it.message}" }
            busy = false
            refresh++
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            message = runCatching { AutoBackupStore.setFolder(ctx, uri); null }
                .getOrElse { "Der Ordner kann nicht verwendet werden (${it.message})." }
            refresh++
            if (message == null) backupNow()
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Automatische Sicherung", style = MaterialTheme.typography.titleMedium)
            Text(
                "Legt automatisch eine Sicherung im gewählten Ordner ab, wenn sich etwas geändert hat: " +
                    "nach jedem abgeschlossenen Lauf und beim Verlassen der App. Die letzten 10 bleiben, " +
                    "ältere werden gelöscht. Tipp: einen Ordner wählen, der mit einer Cloud abgeglichen wird.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                if (folder == null) "Aus (kein Ordner gewählt)." else "Ordner: $folder",
                style = MaterialTheme.typography.bodyMedium
            )
            if (folder != null) {
                Text(
                    if (last == null) "Noch keine automatische Sicherung." else "Zuletzt: ${formatBackupTime(last)}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { pick.launch(null) }) {
                    Text(if (folder == null) "Ordner wählen" else "Anderer Ordner")
                }
                if (folder != null) {
                    OutlinedButton(enabled = !busy, onClick = { backupNow() }) { Text("Jetzt sichern") }
                }
            }
            if (folder != null) {
                TextButton(onClick = { AutoBackupStore.setFolder(ctx, null); message = "Automatische Sicherung ausgeschaltet."; refresh++ }) {
                    Text("Ausschalten")
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Sicherung per E-Mail: feste Empfängeradresse und Erinnerung am Regattatag um 20 Uhr. */
@Composable
private fun MailBackupCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var address by remember { mutableStateOf(AutoBackupStore.mailTo(ctx)) }
    var reminder by remember { mutableStateOf(AutoBackupStore.reminderOn(ctx)) }
    val lastMail = remember(refresh) { AutoBackupStore.lastMailAt(ctx) }
    var notifyOk by remember { mutableStateOf(AutoBackupStore.notificationsAllowed(ctx)) }
    var message by remember { mutableStateOf<String?>(null) }
    val valid = isValidMailAddress(address)

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifyOk = granted
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sicherung per E-Mail", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = address,
                onValueChange = {
                    address = it
                    if (isValidMailAddress(it)) AutoBackupStore.setMailTo(ctx, it)
                },
                label = { Text("Empfänger (fest, jederzeit änderbar)") },
                placeholder = { Text("name@beispiel.de") },
                singleLine = true,
                isError = !valid,
                supportingText = {
                    Text(if (valid) "Leer lassen = Empfänger jedes Mal im Mailprogramm wählen." else "Bitte eine gültige Adresse eingeben.")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Erinnerung am Regattatag", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Um 20 Uhr am Tag einer Regatta (oder beim nächsten Öffnen) fragen, ob die Sicherung " +
                            "mit dem Ergebnis-PDF des Tages per E-Mail raus soll. Nur wenn sich seit der letzten " +
                            "Mail etwas geändert hat.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = reminder, onCheckedChange = {
                    reminder = it
                    AutoBackupStore.setReminderOn(ctx, it)
                    if (it && !notifyOk && android.os.Build.VERSION.SDK_INT >= 33) {
                        askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                })
            }
            if (reminder && !notifyOk && android.os.Build.VERSION.SDK_INT >= 33) {
                Text(
                    "Benachrichtigungen sind aus: Die Erinnerung kommt dann nur beim Öffnen der App.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(onClick = { askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Benachrichtigungen erlauben")
                }
            }
            Text(
                if (lastMail == null) "Noch keine Sicherung per E-Mail." else "Zuletzt per E-Mail: ${formatBackupTime(lastMail)}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Die Mail enthält die Sicherung, an einem Regattatag zusätzlich das Ergebnis-PDF der Regatta.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(enabled = valid, onClick = {
                scope.launch {
                    message = runCatching { AutoBackupStore.sendMail(ctx) }.getOrElse { "Fehler: ${it.message}" }
                    refresh++
                }
            }) { Text("Jetzt per E-Mail senden") }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Ausrichtung der PDF-Exporte. */
@Composable
private fun PdfFormatCard() {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(AppPrefs.pdfOrientation(ctx)) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text("PDF-Format", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            Text(
                "Automatisch: Hochformat, Querformat erst bei mehr als 6 Läufen (Meisterschaft: 8 Regatten). " +
                    "Querformat gibt Namen und Vorschotern mehr Platz, Hochformat passt besser zum Aushang.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall
            )
            PdfOrientation.entries.forEach { o ->
                Row(
                    Modifier.fillMaxWidth().clickable { current = o; AppPrefs.setPdfOrientation(ctx, o) }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = current == o, onClick = { current = o; AppPrefs.setPdfOrientation(ctx, o) })
                    Text(o.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
