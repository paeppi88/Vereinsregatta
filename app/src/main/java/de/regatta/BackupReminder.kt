package de.regatta

import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import de.regatta.backup.AutoBackupStore
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Rückfrage nach einem Regattatag (ab 20 Uhr, sonst beim nächsten Öffnen):
 * Sicherung und Ergebnis-PDF des Tages per E-Mail schicken? Wird bei jedem Zurückkehren in die
 * App geprüft (tick).
 */
@Composable
fun BackupReminder(tick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Regattatag, an den erinnert wird (null = keine Rückfrage)
    var day by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(tick) {
        if (AutoBackupStore.snoozedUntilRestart) return@LaunchedEffect
        day = runCatching { AutoBackupStore.pendingReminderDay(ctx) }.getOrNull()
    }

    val d = day ?: return
    val to = AutoBackupStore.mailTo(ctx)
    AlertDialog(
        onDismissRequest = { day = null; AutoBackupStore.snoozedUntilRestart = true },
        title = { Text("Sicherung per E-Mail") },
        text = {
            Text(
                "Der Regattatag ist vorbei. " +
                    (if (to.isBlank()) {
                        "Jetzt eine Sicherung per E-Mail schicken? Den Empfänger wählst du im Mailprogramm. " +
                            "Eine feste Adresse kannst du unter ☰ > Einstellungen & Datensicherung hinterlegen."
                    } else {
                        "Jetzt eine Sicherung an $to schicken?"
                    }) +
                    "\n\nDas Mailprogramm öffnet sich mit der Sicherung und dem Ergebnis-PDF des Tages " +
                    "im Anhang, du musst nur noch auf Senden tippen."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                day = null
                scope.launch {
                    val error = runCatching { AutoBackupStore.sendMail(ctx, d) }.getOrElse { "Fehler: ${it.message}" }
                    if (error != null) Toast.makeText(ctx, error, Toast.LENGTH_LONG).show()
                }
            }) { Text("Mail vorbereiten") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { day = null; AutoBackupStore.dismissReminder(ctx) }) { Text("Nicht nötig") }
                TextButton(onClick = { day = null; AutoBackupStore.snoozedUntilRestart = true }) { Text("Später") }
            }
        }
    )
}
