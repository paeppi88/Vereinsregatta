package de.regatta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.regatta.briefing.briefingDoneAt
import de.regatta.briefing.formatTime
import de.regatta.briefing.openCount
import de.regatta.data.BriefingItem
import de.regatta.data.BriefingTemplateItem
import de.regatta.data.Regatta

/** Vereinsvorlage der Steuerleutebesprechung (☰ > Besprechung) mit den beiden Einstellungen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingTemplateScreen(vm: RegattaViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.ensureBriefingTemplate() }
    val items by vm.briefingTemplate.collectAsState(initial = emptyList())
    var enabled by remember { mutableStateOf(AppPrefs.briefingEnabled(ctx)) }
    var inPdf by remember { mutableStateOf(AppPrefs.briefingInPdfSetting(ctx)) }
    var remind by remember { mutableStateOf(AppPrefs.remindBriefingSetting(ctx)) }
    var editing by remember { mutableStateOf<BriefingTemplateItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<BriefingTemplateItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Besprechung (Vorlage)") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Punkt") }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Jede Regatta bekommt beim ersten Öffnen der Besprechung eine Kopie dieser Liste. " +
                                "Spätere Änderungen hier ändern keine Regatta mehr.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        SwitchRow("Steuerleutebesprechung verwenden", enabled) {
                            enabled = it; AppPrefs.setBriefingEnabled(ctx, it)
                        }
                        if (enabled) {
                            SwitchRow("Besprechung im Ergebnis-PDF und in Excel ausgeben", inPdf) {
                                inPdf = it; AppPrefs.setBriefingInPdf(ctx, it)
                            }
                            SwitchRow("Vor dem ersten Start an offene Punkte erinnern", remind) {
                                remind = it; AppPrefs.setRemindBriefing(ctx, it)
                            }
                        } else {
                            Text(
                                "Ausgeschaltet: keine Karte in der Meldeliste, keine Erinnerung vor dem Start, " +
                                    "nichts im Export. Vorlage und abgehakte Besprechungen bleiben gespeichert.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            items(items, key = { it.id }) { t ->
                val i = items.indexOf(t)
                Card(Modifier.fillMaxWidth().clickable { editing = t }) {
                    Row(
                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium)
                            if (t.withValue) {
                                Text(
                                    "mit Wert",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (t.hint.isNotBlank()) {
                                Text(
                                    t.hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        TextButton(onClick = { vm.moveTemplate(t, -1) }, enabled = i > 0) { Text("▲") }
                        TextButton(onClick = { vm.moveTemplate(t, 1) }, enabled = i < items.size - 1) { Text("▼") }
                    }
                }
            }
        }
    }

    if (showAdd) {
        BriefingPointDialog(
            heading = "Neuer Punkt",
            title0 = "", hint0 = "", withValue0 = false,
            onDelete = null,
            onDismiss = { showAdd = false }
        ) { title, hint, withValue -> vm.saveTemplateItem(null, title, hint, withValue); showAdd = false }
    }
    editing?.let { t ->
        BriefingPointDialog(
            heading = "Punkt bearbeiten",
            title0 = t.title, hint0 = t.hint, withValue0 = t.withValue,
            onDelete = { editing = null; toDelete = t },
            onDismiss = { editing = null }
        ) { title, hint, withValue -> vm.saveTemplateItem(t, title, hint, withValue); editing = null }
    }
    toDelete?.let { t ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Punkt löschen?") },
            text = { Text("\"${t.title}\" wird aus der Vorlage entfernt. Bestehende Regatten behalten ihn.") },
            confirmButton = { TextButton(onClick = { vm.deleteTemplateItem(t); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
}

/** Besprechung einer Regatta: abhaken, Werte eintragen, Hinweise aufklappen, eigene Punkte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingScreen(vm: RegattaViewModel, regatta: Regatta, onBack: () -> Unit) {
    LaunchedEffect(regatta.id) { vm.ensureBriefing(regatta.id) }
    val items by remember(regatta.id) { vm.briefing(regatta.id) }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<BriefingItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<BriefingItem?>(null) }
    val open = openCount(items)
    val doneAt = briefingDoneAt(items)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Besprechung", maxLines = 1)
                        Text(
                            regatta.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Punkt") }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    when {
                        items.isEmpty() -> "Keine Punkte. Mit \"+ Punkt\" ergänzen."
                        doneAt != null -> "Alles besprochen, abgeschlossen um ${formatTime(doneAt)} Uhr."
                        else -> "${items.size - open} von ${items.size} Punkten abgehakt."
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (doneAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
            items(items, key = { it.id }) { item ->
                BriefingItemCard(
                    item = item,
                    onToggle = { vm.toggleBriefing(item) },
                    onValue = { vm.setBriefingValue(item, it) },
                    onEdit = { editing = item }
                )
            }
        }
    }

    if (showAdd) {
        BriefingPointDialog(
            heading = "Punkt nur für diese Regatta",
            title0 = "", hint0 = "", withValue0 = false,
            onDelete = null,
            onDismiss = { showAdd = false }
        ) { title, hint, withValue -> vm.saveBriefingItem(regatta.id, null, title, hint, withValue); showAdd = false }
    }
    editing?.let { b ->
        BriefingPointDialog(
            heading = "Punkt bearbeiten",
            title0 = b.title, hint0 = b.hint, withValue0 = b.withValue,
            onDelete = { editing = null; toDelete = b },
            onDismiss = { editing = null }
        ) { title, hint, withValue -> vm.saveBriefingItem(regatta.id, b, title, hint, withValue); editing = null }
    }
    toDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Punkt löschen?") },
            text = { Text("\"${b.title}\" wird nur aus der Besprechung dieser Regatta entfernt.") },
            confirmButton = { TextButton(onClick = { vm.deleteBriefingItem(b); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun BriefingItemCard(
    item: BriefingItem,
    onToggle: () -> Unit,
    onValue: (String) -> Unit,
    onEdit: () -> Unit
) {
    var showHint by remember(item.id) { mutableStateOf(false) }
    // Eigener Zustand für das Textfeld, damit der Cursor beim Speichern nicht springt
    var text by remember(item.id) { mutableStateOf(item.value) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = item.checked, onCheckedChange = { onToggle() })
                Text(
                    item.title,
                    Modifier.weight(1f).clickable { onToggle() },
                    style = MaterialTheme.typography.titleMedium
                )
                if (item.hint.isNotBlank()) {
                    TextButton(onClick = { showHint = !showHint }) { Text(if (showHint) "Hinweis ▲" else "Hinweis") }
                }
                TextButton(onClick = onEdit) { Text("…") }
            }
            if (showHint) {
                Text(
                    item.hint,
                    Modifier.padding(start = 48.dp, end = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.withValue) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; onValue(it) },
                    label = { Text("Festgelegt (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Punkt anlegen oder bearbeiten (Vorlage und Regatta). onDelete = null: kein Löschen-Knopf. */
@Composable
private fun BriefingPointDialog(
    heading: String,
    title0: String,
    hint0: String,
    withValue0: Boolean,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onConfirm: (title: String, hint: String, withValue: Boolean) -> Unit
) {
    var title by remember { mutableStateOf(title0) }
    var hint by remember { mutableStateOf(hint0) }
    var withValue by remember { mutableStateOf(withValue0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Punkt") }, singleLine = true)
                OutlinedTextField(hint, { hint = it }, label = { Text("Hinweis für Anfänger (optional)") }, minLines = 2)
                SwitchRow("Wert eintragen (z. B. Rundenzahl)", withValue) { withValue = it }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Punkt löschen", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onConfirm(title, hint, withValue) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
