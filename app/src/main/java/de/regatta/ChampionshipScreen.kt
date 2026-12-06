package de.regatta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.regatta.eval.Championship
import de.regatta.eval.ChampionshipRow
import de.regatta.eval.RegattaInput
import de.regatta.eval.computeChampionship
import de.regatta.eval.helmKey
import de.regatta.eval.parseGuestKeys
import de.regatta.eval.seasonOf
import de.regatta.export.championshipReport
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.discardCount
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChampionshipScreen(vm: RegattaViewModel, onBack: () -> Unit) {
    val regattas by vm.regattas.collectAsState(initial = emptyList())
    val boats by vm.allBoats.collectAsState(initial = emptyList())
    val races by vm.allRaces.collectAsState(initial = emptyList())
    val results by vm.allResults.collectAsState(initial = emptyList())

    val years = remember(regattas) { regattas.mapNotNull { seasonOf(it) }.distinct().sorted() }
    var chosenYear by rememberSaveable { mutableStateOf<Int?>(null) }
    val year = chosenYear ?: years.lastOrNull() ?: LocalDate.now().year

    val settings by remember(year) { vm.championshipSettings(year) }.collectAsState(initial = null)
    val rule = DiscardRule(
        enabled = settings?.discardEnabled ?: false,
        minRaces = settings?.discardMinRegattas ?: 4,
        count = settings?.discardCount ?: 1
    )
    val guestKeys = remember(settings) { parseGuestKeys(settings?.guestKeys ?: "") }

    val champ = remember(year, regattas, boats, races, results, rule, guestKeys) {
        val boatsBy = boats.groupBy { it.regattaId }
        val racesBy = races.groupBy { it.regattaId }
        val raceIds = racesBy.mapValues { (_, l) -> l.map { it.id }.toSet() }
        val inputs = regattas.filter { seasonOf(it) == year }.map { r ->
            val ids = raceIds[r.id].orEmpty()
            RegattaInput(r, boatsBy[r.id].orEmpty(), racesBy[r.id].orEmpty(), results.filter { it.raceId in ids })
        }
        computeChampionship(year, inputs, rule, guestKeys)
    }
    val n = champ.counted.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vereinsmeisterschaft") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                actions = {
                    ExportMenu(enabled = champ.rows.isNotEmpty(), disabledHint = "Noch keine Regatta gewertet.") {
                        championshipReport(champ, rule)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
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
                    OutlinedButton(onClick = { chosenYear = prev }, enabled = prev != null) { Text("◀") }
                    Text(
                        "Saison $year",
                        Modifier.padding(horizontal = 20.dp),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(onClick = { chosenYear = next }, enabled = next != null) { Text("▶") }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = rule.enabled,
                                onCheckedChange = { v -> vm.updateChampionshipSettings(year) { it.copy(discardEnabled = v) } }
                            )
                            Text("Streicher (schlechteste Regatta streichen)")
                        }
                        if (rule.enabled) {
                            Stepper("Streichen ab Anzahl Regatten", rule.minRaces, 2, 30) { v ->
                                vm.updateChampionshipSettings(year) { it.copy(discardMinRegattas = v) }
                            }
                            Stepper("Anzahl Streicher", rule.count, 1, 5) { v ->
                                vm.updateChampionshipSettings(year) { it.copy(discardCount = v) }
                            }
                            Text(
                                "Bei $n gewerteten Regatten werden aktuell ${discardCount(n, rule)} gestrichen.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
            item { RegattaSelectionCard(vm, champ) }
            item { GuestCard(vm, champ) }
            item {
                val info = buildString {
                    if (n == 0) {
                        append("Noch keine Regatta gewertet. Es zählen Regatten mit Haken und mindestens einem abgeschlossenen Lauf.")
                    } else {
                        append("$n Regatten gewertet, ${champ.rows.size} Teilnehmer. ")
                        append("Nicht gesegelt = DNC = ${fmtPts(champ.dncPoints)} Punkte.")
                        if (champ.guests.isNotEmpty()) {
                            append(" ${champ.guests.size} Gäste nicht gewertet, die Mitglieder rücken nach.")
                        }
                        if (rule.enabled && discardCount(n, rule) > 0) append(" [ ] = Streicher.")
                    }
                    if (champ.includesDemo) append("\nAchtung: Enthält Regatten mit Demo-Lauf.")
                }
                Text(info, style = MaterialTheme.typography.bodyMedium)
            }
            items(champ.rows, key = { helmKey(it.helmName) }) { row -> ChampionshipCard(row, n) }
        }
    }
}

@Composable
private fun RegattaSelectionCard(vm: RegattaViewModel, champ: Championship) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                "Regatten der Saison",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleSmall
            )
            if (champ.regattas.isEmpty()) {
                Text(
                    "Keine Regatta mit Datum in ${champ.year}.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            var nr = 0
            champ.regattas.forEach { cr ->
                val label = if (cr.counted) "R${++nr}: " else ""
                val sub = when {
                    !cr.regatta.inChampionship -> "zählt nicht zur Meisterschaft"
                    cr.scoredRaces == 0 -> "noch kein abgeschlossener Lauf - zählt noch nicht"
                    else -> "${cr.scoredRaces} Läufe gewertet" + if (cr.includesDemo) " (mit Demo-Lauf)" else ""
                }
                Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = cr.regatta.inChampionship,
                        onCheckedChange = { vm.setInChampionship(cr.regatta, it) }
                    )
                    Column(Modifier.weight(1f)) {
                        Text("$label${cr.regatta.name}", style = MaterialTheme.typography.bodyLarge)
                        Text("${cr.regatta.date} - $sub", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Steuerleute der Saison: Haken weg = Gast (zählt nicht zur Meisterschaft, nur in dieser Saison). */
@Composable
private fun GuestCard(vm: RegattaViewModel, champ: Championship) {
    var open by rememberSaveable { mutableStateOf(false) }
    val guests = champ.guests
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Teilnehmer und Gäste", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (guests.isEmpty()) "Keine Gäste. Antippen, um Gäste abzuwählen."
                        else "Gäste: " + guests.joinToString(", ") { it.name },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(if (open) "▲" else "▼", fontSize = 18.sp)
            }
            if (open) {
                Text(
                    "Haken weg = Gast: zählt nicht zur Meisterschaft und nicht als Teilnehmer. " +
                        "Die Regattawertung bleibt, für die Meisterschaft rücken die Mitglieder nach. " +
                        "Gilt nur für die Saison ${champ.year}.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                if (champ.helms.isEmpty()) {
                    Text(
                        "Noch keine gewertete Regatta in ${champ.year}.",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                champ.helms.forEach { h ->
                    Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = !h.guest,
                            onCheckedChange = { member -> vm.setGuest(champ.year, h.key, !member) }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(h.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (h.guest) "Gast - nicht gewertet"
                                else "${h.regattas} " + (if (h.regattas == 1) "Regatta" else "Regatten"),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChampionshipCard(row: ChampionshipRow, counted: Int) {
    val line = row.points.indices.joinToString("   ") { i ->
        val pl = row.placings[i]
        val label = if (pl == null) "${fmtPts(row.points[i])} DNC" else "${pl}."
        val text = "R${i + 1}: $label"
        if (i in row.discarded) "[$text]" else text
    }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${row.rank}.", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
            Column(Modifier.weight(1f)) {
                Text(row.helmName, style = MaterialTheme.typography.titleMedium)
                Text("${row.sailed} von $counted Regatten gesegelt", style = MaterialTheme.typography.bodySmall)
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            Text(fmtPts(row.total), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}
