package de.regatta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.unit.dp
import de.regatta.boats.findClass
import de.regatta.boats.matchingClasses
import de.regatta.boats.membersFromHistory
import de.regatta.boats.nameKey
import de.regatta.boats.sortMembers
import de.regatta.data.BoatClass
import de.regatta.data.Member
import java.time.LocalDate
import java.util.UUID

/** Mitgliederliste (☰ > Mitglieder): Name und Bootsklasse, sortiert nach Nachname. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberScreen(vm: RegattaViewModel, onBack: () -> Unit) {
    val year = LocalDate.now().year
    LaunchedEffect(year) { vm.ensureBoatClasses(year) }
    val classes by remember(year) { vm.boatClasses(year) }.collectAsState(initial = emptyList())
    val stored by vm.members.collectAsState(initial = emptyList())
    val members = remember(stored) { sortMembers(stored) }
    val history by vm.history.collectAsState(initial = emptyList())

    var editing by remember { mutableStateOf<Member?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Member?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var showSend by remember { mutableStateOf(false) }
    val sendCtx = androidx.compose.ui.platform.LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mitglieder (${members.size})") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                actions = {
                    TextButton(onClick = { showSend = true }) { Text("Weitergeben") }
                    TextButton(onClick = { showImport = true }) { Text("Aus Meldungen") }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Mitglied") }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    "Die Liste liefert Vorschläge beim Melden: Steuermann antippen setzt die Bootsklasse und " +
                        "den Yardstick aus der Liste des Regattajahres. Jede Meldung speichert Klasse und " +
                        "Yardstick selbst. Wechselt ein Mitglied das Boot, bleiben frühere Meldungen und " +
                        "Wertungen unverändert.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (members.isEmpty()) {
                item {
                    Text(
                        "Noch keine Mitglieder. Mit \"+ Mitglied\" anlegen oder oben mit \"Aus Meldungen\" " +
                            "aus früheren Regatten übernehmen.",
                        Modifier.padding(top = 8.dp)
                    )
                }
            }
            items(members, key = { it.id }) { m ->
                Card(Modifier.fillMaxWidth().clickable { editing = m }) {
                    Row(
                        Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                m.boatType.ifBlank { "ohne eigenes Boot" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { toDelete = m }) { Text("Löschen") }
                    }
                }
            }
        }
    }

    if (showAdd) {
        MemberDialog(null, members, classes, year, onDismiss = { showAdd = false }) { n, t ->
            vm.saveMember(null, n, t); showAdd = false
        }
    }
    editing?.let { m ->
        MemberDialog(m, members, classes, year, onDismiss = { editing = null }) { n, t ->
            vm.saveMember(m, n, t); editing = null
        }
    }
    toDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Mitglied löschen?") },
            text = { Text("${m.name} wird aus der Mitgliederliste entfernt. Meldungen und Wertungen bleiben unverändert.") },
            confirmButton = { TextButton(onClick = { vm.deleteMember(m); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
    if (showImport) {
        val proposal = remember(history, stored) {
            membersFromHistory(history, stored, System.currentTimeMillis()) { UUID.randomUUID().toString() }
        }
        var withCrews by remember { mutableStateOf(false) }
        val nothing = proposal.helms.isEmpty() && proposal.crews.isEmpty()
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Aus Meldungen übernehmen") },
            text = {
                if (nothing) {
                    Text("Alle Steuerleute und Vorschoter aus früheren Meldungen stehen schon in der Liste.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${proposal.helms.size} Steuerleute mit ihrer zuletzt gesegelten Bootsklasse " +
                                "werden übernommen. Gäste danach einfach wieder löschen."
                        )
                        if (proposal.crews.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = withCrews, onCheckedChange = { withCrews = it })
                                Text("Auch ${proposal.crews.size} Vorschoter (ohne Boot)")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (nothing) {
                    TextButton(onClick = { showImport = false }) { Text("OK") }
                } else {
                    TextButton(onClick = {
                        vm.importMembers(proposal.helms + if (withCrews) proposal.crews else emptyList())
                        showImport = false
                    }) { Text("Übernehmen") }
                }
            },
            dismissButton = if (nothing) null else ({ TextButton(onClick = { showImport = false }) { Text("Abbrechen") } })
        )
    }
    if (showSend) {
        SendTransferFlow(load = { de.regatta.backup.TransferStore.members(sendCtx) }, onClose = { showSend = false })
    }
}

@Composable
private fun MemberDialog(
    initial: Member?,
    members: List<Member>,
    classes: List<BoatClass>,
    year: Int,
    onDismiss: () -> Unit,
    onConfirm: (name: String, boatType: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.boatType ?: "") }
    val duplicate = members.any { it.id != initial?.id && nameKey(it.name) == nameKey(name) }
    val listed = findClass(classes, type)
    val valid = name.isNotBlank() && !duplicate

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Neues Mitglied" else "Mitglied bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("Steht schon in der Liste") }) else null
                )
                OutlinedTextField(
                    type, { type = it },
                    label = { Text("Bootsklasse (optional)") },
                    singleLine = true,
                    supportingText = if (type.isNotBlank() && listed == null) {
                        { Text("Nicht in der Bootsliste $year") }
                    } else if (initial != null && nameKey(type) != nameKey(initial.boatType)) {
                        { Text("Gilt für neue Meldungen. Frühere bleiben, wie sie sind.") }
                    } else null
                )
                if (listed == null) {
                    val chips = matchingClasses(classes, type).take(20)
                    if (chips.isNotEmpty()) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            chips.forEach { c -> SuggestionChip(onClick = { type = c.name }, label = { Text(c.name) }) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(name.trim(), type.trim()) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
