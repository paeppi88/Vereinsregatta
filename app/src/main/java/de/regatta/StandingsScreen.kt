package de.regatta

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.regatta.data.Regatta
import de.regatta.eval.StandingRow
import de.regatta.eval.computeStandings
import de.regatta.export.regattaReport
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.Status
import de.regatta.scoring.discardCount
import java.util.Locale

internal fun fmtPts(p: Double): String =
    if (p % 1.0 == 0.0) p.toInt().toString() else String.format(Locale.GERMAN, "%.1f", p)

private fun fmtYardstick(d: Double): String =
    if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StandingsScreen(vm: RegattaViewModel, regatta: Regatta, onBack: () -> Unit) {
    val boats by remember(regatta.id) { vm.boats(regatta.id) }.collectAsState(initial = emptyList())
    val races by remember(regatta.id) { vm.races(regatta.id) }.collectAsState(initial = emptyList())
    val results by remember(regatta.id) { vm.regattaResults(regatta.id) }.collectAsState(initial = emptyList())
    val briefing by remember(regatta.id) { vm.briefing(regatta.id) }.collectAsState(initial = emptyList())
    val ctx = androidx.compose.ui.platform.LocalContext.current

    val rule = DiscardRule(regatta.discardEnabled, regatta.discardMinRaces, regatta.discardCount)
    val standings = remember(boats, races, results, rule) { computeStandings(boats, races, results, rule) }
    val n = standings.raceNumbers.size
    val totalRaces = races.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wertung - ${regatta.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                actions = {
                    ExportMenu(enabled = n > 0, disabledHint = "Noch kein abgeschlossener Lauf.") {
                        regattaReport(regatta, boats, races, results, if (AppPrefs.briefingInPdf(ctx)) briefing else emptyList())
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
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = regatta.discardEnabled,
                                onCheckedChange = { vm.updateRegatta(regatta.copy(discardEnabled = it)) }
                            )
                            Text("Streicher (schlechtestes Ergebnis streichen)")
                        }
                        if (regatta.discardEnabled) {
                            Stepper("Streichen ab Anzahl Läufe", regatta.discardMinRaces, 2, 30) {
                                vm.updateRegatta(regatta.copy(discardMinRaces = it))
                            }
                            Stepper("Anzahl Streicher", regatta.discardCount, 1, 5) {
                                vm.updateRegatta(regatta.copy(discardCount = it))
                            }
                            Text(
                                "Bei $n gewerteten Läufen werden aktuell ${discardCount(n, rule)} gestrichen.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
            item {
                val info = buildString {
                    if (n == 0) {
                        append("Noch kein abgeschlossener Lauf. Nur abgeschlossene Läufe zählen zur Wertung.")
                    } else {
                        append("$n von $totalRaces Läufen gewertet (nur abgeschlossene).")
                        if (regatta.discardEnabled && discardCount(n, rule) > 0) append(" [ ] = Streicher.")
                    }
                    if (standings.includesDemo) append("\nAchtung: Enthält Demo-Lauf(e).")
                }
                Text(info, style = MaterialTheme.typography.bodyMedium)
            }
            items(standings.rows, key = { it.boat.id }) { row ->
                StandingCard(row, standings.raceNumbers)
            }
        }
    }
}

@Composable
internal fun Stepper(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = { onChange(value - 1) }, enabled = value > min) { Text("-") }
        Text("$value", Modifier.padding(horizontal = 14.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = { onChange(value + 1) }, enabled = value < max) { Text("+") }
    }
}

@Composable
private fun StandingCard(row: StandingRow, raceNumbers: List<Int>) {
    val line = row.points.indices.joinToString("   ") { i ->
        val p = fmtPts(row.points[i])
        val st = row.statuses[i]
        val label = if (st == Status.FINISHED) p else "$p $st"
        val text = "L${raceNumbers[i]}: $label"
        if (i in row.discarded) "[$text]" else text
    }
    val sub = buildString {
        if (row.boat.crewName.isNotBlank()) append("Vorschoter ${row.boat.crewName} - ")
        append("${row.boat.boatType} - YS ${fmtYardstick(row.boat.yardstick)}")
    }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${row.rank}.", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
            Column(Modifier.weight(1f)) {
                Text(row.boat.helmName, style = MaterialTheme.typography.titleMedium)
                Text(sub, style = MaterialTheme.typography.bodySmall)
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            Text(fmtPts(row.total), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}
