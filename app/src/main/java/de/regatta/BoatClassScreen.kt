package de.regatta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.regatta.boats.nameKey
import de.regatta.data.BoatClass
import kotlinx.coroutines.launch
import java.time.LocalDate

internal fun ysText(d: Double): String =
    if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

private data class PendingClassChange(val old: BoatClass?, val name: String, val yardstick: Double, val affected: Int)

/** Konfiguration: Bootsklassen mit Yardstick-Zahl, je Jahr eine eigene Liste. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoatClassScreen(vm: RegattaViewModel, onBack: () -> Unit) {
    val current = LocalDate.now().year
    var year by rememberSaveable { mutableStateOf(current) }
    var showSend by remember { mutableStateOf(false) }
    val sendCtx = androidx.compose.ui.platform.LocalContext.current
    val storedYears by vm.boatClassYears.collectAsState(initial = emptyList())
    val years = remember(storedYears, current) { (storedYears + current + (current + 1)).distinct().sorted() }
    val classes by remember(year) { vm.boatClasses(year) }.collectAsState(initial = emptyList())
    LaunchedEffect(year) { vm.ensureBoatClasses(year) }

    var editing by remember { mutableStateOf<BoatClass?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<BoatClass?>(null) }
    var pending by remember { mutableStateOf<PendingClassChange?>(null) }
    val scope = rememberCoroutineScope()

    fun requestSave(old: BoatClass?, name: String, ys: Double) {
        scope.launch {
            val n = vm.affectedBoats(year, old?.name, name, ys)
            if (n > 0) {
                pending = PendingClassChange(old, name, ys, n)
            } else {
                vm.saveBoatClass(year, old, name, ys)
            }
        }
        editing = null
        showAdd = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bootsklassen & Yardstick") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                actions = { TextButton(onClick = { showSend = true }) { Text("Weitergeben") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Bootsklasse") }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                val prev = years.lastOrNull { it < year }
                val next = years.firstOrNull { it > year }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    OutlinedButton(onClick = { prev?.let { year = it } }, enabled = prev != null) { Text("◀") }
                    Text(
                        "Jahr $year",
                        Modifier.padding(horizontal = 20.dp),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(onClick = { next?.let { year = it } }, enabled = next != null) { Text("▶") }
                }
            }
            item {
                Text(
                    "Gilt für Regatten mit Datum in $year und wird beim Melden vorgeschlagen. " +
                        "Eine Änderung stellt auch die Meldungen der Regatten $year um; " +
                        "andere Jahre bleiben unverändert. Ein neues Jahr übernimmt die Liste des Vorjahres.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            items(classes, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth().clickable { editing = c }) {
                    Row(
                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(ysText(c.yardstick), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { toDelete = c }) { Text("Löschen") }
                    }
                }
            }
        }
    }

    if (showAdd) {
        BoatClassDialog(null, classes, onDismiss = { showAdd = false }) { n, ys -> requestSave(null, n, ys) }
    }
    editing?.let { c ->
        BoatClassDialog(c, classes, onDismiss = { editing = null }) { n, ys -> requestSave(c, n, ys) }
    }
    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Meldungen umstellen?") },
            text = {
                Text(
                    "${p.affected} Meldung(en) in Regatten $year werden auf \"${p.name}\" mit " +
                        "Yardstick ${ysText(p.yardstick)} umgestellt. Die Wertungen dieser Regatten " +
                        "ändern sich entsprechend. Andere Jahre bleiben unverändert."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.saveBoatClass(year, p.old, p.name, p.yardstick); pending = null }) {
                    Text("Übernehmen")
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Abbrechen") } }
        )
    }
    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Bootsklasse löschen?") },
            text = { Text("\"${c.name}\" wird aus der Liste $year entfernt. Bestehende Meldungen bleiben unverändert.") },
            confirmButton = { TextButton(onClick = { vm.deleteBoatClass(c); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
    if (showSend) {
        val y = year
        SendTransferFlow(load = { de.regatta.backup.TransferStore.classes(sendCtx, y) }, onClose = { showSend = false })
    }
}

@Composable
private fun BoatClassDialog(
    initial: BoatClass?,
    classes: List<BoatClass>,
    onDismiss: () -> Unit,
    onConfirm: (String, Double) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var ys by remember { mutableStateOf(initial?.let { ysText(it.yardstick) } ?: "") }
    val ysValue = ys.replace(',', '.').toDoubleOrNull()
    val duplicate = classes.any { it.id != initial?.id && nameKey(it.name) == nameKey(name) }
    val valid = name.isNotBlank() && !duplicate && ysValue != null && ysValue > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Neue Bootsklasse" else "Bootsklasse bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Bootsklasse") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("Gibt es schon in dieser Liste") }) else null
                )
                OutlinedTextField(
                    ys, { ys = it },
                    label = { Text("Yardstick-Zahl") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(name.trim(), ysValue!!) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
