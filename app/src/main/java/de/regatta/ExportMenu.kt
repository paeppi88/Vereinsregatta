package de.regatta

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import de.regatta.export.ExportFormat
import de.regatta.export.Report
import de.regatta.export.exportAndShare
import kotlinx.coroutines.launch

/**
 * "Export"-Knopf für die Titelleiste: PDF oder Excel erzeugen und teilen.
 * report wird erst beim Antippen gebaut (aktueller Stand).
 */
@Composable
fun ExportMenu(enabled: Boolean, disabledHint: String, report: () -> Report) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun run(format: ExportFormat) {
        open = false
        if (busy) return
        busy = true
        scope.launch {
            val error = runCatching { exportAndShare(ctx, report(), format) }.getOrElse { "Export fehlgeschlagen: ${it.message}" }
            busy = false
            if (error != null) Toast.makeText(ctx, error, Toast.LENGTH_LONG).show()
        }
    }

    Box {
        TextButton(onClick = {
            if (enabled) open = true else Toast.makeText(ctx, disabledHint, Toast.LENGTH_SHORT).show()
        }) { Text(if (busy) "Export …" else "Export") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("PDF teilen / speichern") }, onClick = { run(ExportFormat.PDF) })
            DropdownMenuItem(text = { Text("Excel teilen / speichern") }, onClick = { run(ExportFormat.XLSX) })
        }
    }
}
