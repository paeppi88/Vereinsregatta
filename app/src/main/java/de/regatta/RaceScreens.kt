package de.regatta

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import de.regatta.briefing.StartReminder
import de.regatta.briefing.startReminder
import de.regatta.data.Boat
import de.regatta.data.FinishStamp
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import de.regatta.scoring.RaceEntry
import de.regatta.scoring.Status
import de.regatta.scoring.correctedSeconds
import de.regatta.scoring.scoreRace
import de.regatta.timer.Phase
import de.regatta.timer.SequenceState
import de.regatta.timer.StartSequence
import de.regatta.timer.Stagger
import de.regatta.timer.TimeInput
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

// ---------- Liste der Läufe ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RaceListScreen(
    vm: RegattaViewModel,
    regatta: Regatta,
    onBack: () -> Unit,
    onOpen: (Race) -> Unit
) {
    val races by remember(regatta.id) { vm.races(regatta.id) }.collectAsState(initial = emptyList())
    var toDelete by remember { mutableStateOf<Race?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Läufe - ${regatta.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { vm.addRace(regatta.id) }) { Text("+ Neuer Lauf") }
        }
    ) { padding ->
        if (races.isEmpty()) {
            Text(
                "Noch kein Lauf. Tippe unten auf \"+ Neuer Lauf\".",
                modifier = Modifier.padding(padding).padding(16.dp)
            )
        } else {
            LazyColumn(
                Modifier.padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(races, key = { it.id }) { r ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(r) }) {
                        Row(
                            Modifier.padding(16.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Lauf ${r.number}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when {
                                        r.closedAt != null -> "Abgeschlossen" +
                                            (if (r.manual) " (nachgetragen)" else "") + (if (r.demo) " (Demo)" else "")
                                        r.manual -> "Wird nachgetragen"
                                        r.pressedAtElapsed != null -> "Gestartet" + (if (r.demo) " (Demo)" else "")
                                        else -> "Noch nicht gestartet" + (if (r.demo) " (Demo)" else "")
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            TextButton(onClick = { toDelete = r }) { Text("Löschen") }
                        }
                    }
                }
            }
        }
    }

    toDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Lauf löschen?") },
            text = { Text("Lauf ${r.number} wird aus der Liste entfernt.") },
            confirmButton = { TextButton(onClick = { vm.deleteRace(r.id); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
}

// ---------- Lauf-Bildschirm: Start-Timer und Zielankunft ----------

@Composable
fun RaceScreen(vm: RegattaViewModel, raceId: String, onBack: () -> Unit, onBriefing: () -> Unit = {}) {
    val race by remember(raceId) { vm.race(raceId) }.collectAsState(initial = null)

    // Display an lassen, solange dieser Bildschirm offen ist (die Zeit läuft auch bei Sperre weiter).
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    var nowElapsed by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Beim Nachtragen läuft keine Uhr, dann nicht ständig neu zeichnen
            if (race?.manual != true) nowElapsed = android.os.SystemClock.elapsedRealtime()
            delay(50)
        }
    }

    val r = race
    if (r == null) {
        Box(Modifier.fillMaxSize().statusBarsPadding()) { Text("Lade...", Modifier.padding(24.dp)) }
    } else {
        RaceContent(vm, r, nowElapsed, onBack, onBriefing)
    }
}

private fun phaseColor(p: Phase?): Color? = when (p) {
    null -> null
    Phase.PREPARATION -> Color(0xFF37474F)
    Phase.CLASS_FLAG_UP -> Color(0xFFE65100)
    Phase.P_FLAG_UP -> Color(0xFF1565C0)
    Phase.ONE_MINUTE -> Color(0xFFC62828)
    Phase.RUNNING -> Color(0xFF2E7D32)
}

private fun clkMs(ms: Long): String = StartSequence.formatClock(ms / 1000)

private fun phaseText(p: Phase, div: Int): String = when (p) {
    Phase.PREPARATION -> "Vorbereitung\nBei ${clkMs(300_000L / div)}: Klassenflagge hoch"
    Phase.CLASS_FLAG_UP -> "Klassenflagge oben\nBei ${clkMs(240_000L / div)}: P-Flagge hoch"
    Phase.P_FLAG_UP -> "Klassenflagge und P-Flagge oben\nBei ${clkMs(60_000L / div)}: P-Flagge runter"
    Phase.ONE_MINUTE -> "Nur Klassenflagge oben\nBei 0:00: Klassenflagge runter"
    Phase.RUNNING -> "Wettfahrt läuft"
}

@Composable
private fun RaceContent(vm: RegattaViewModel, r: Race, nowElapsed: Long, onBack: () -> Unit, onBriefing: () -> Unit) {
    val pe = r.pressedAtElapsed
    val pw = r.pressedAtWall
    val since: Long? = if (pe != null && pw != null) {
        StartSequence.sinceMillis(pe, pw, nowElapsed, System.currentTimeMillis())
    } else null
    val prepMs = StartSequence.prepMs(r.prepSeconds, r.demo)
    val seq: SequenceState? = since?.let { StartSequence.state(it, prepMs, r.demo) }

    val boats by remember(r.regattaId) { vm.boats(r.regattaId) }.collectAsState(initial = emptyList())
    val results by remember(r.id) { vm.results(r.id) }.collectAsState(initial = emptyList())

    // Versetzter Start: Einteilung dieses Laufs (ab dem Start festgehalten)
    val regattas by vm.regattas.collectAsState(initial = emptyList())
    val staggeredOn = regattas.firstOrNull { it.id == r.regattaId }?.staggeredStart == true
    val plan = remember(boats, r, staggeredOn) {
        Stagger.plan(staggeredOn, pe != null, boats.associate { it.id to it.startEarlier }, r.startGroups, r.startCount)
    }
    var showGroups by remember { mutableStateOf(false) }
    val cue = since?.let { Stagger.cue(it, prepMs, r.demo, plan.count) }

    var dismissed by remember(pe) { mutableStateOf<String?>(null) }
    var showReset by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val div = if (r.demo) StartSequence.DEMO_DIVISOR else 1
    val prepLabel = StartSequence.formatClock((StartSequence.prepMs(r.prepSeconds, r.demo) + 999) / 1000)

    val manualOpen = r.manual && r.closedAt == null
    val bg = when {
        r.closedAt != null -> Color(0xFF263238)
        manualOpen -> Color(0xFF455A64)
        else -> phaseColor(seq?.phase) ?: MaterialTheme.colorScheme.background
    }
    val fg = if (seq == null && !manualOpen) MaterialTheme.colorScheme.onBackground else Color.White
    var showLeaveManual by remember { mutableStateOf(false) }

    // Erinnerung an die Steuerleutebesprechung vor dem ersten Start der Regatta.
    // Wird laufend berechnet, damit der Startknopf ohne Verzögerung reagiert.
    val ctx = LocalContext.current
    val regattaRaces by remember(r.regattaId) { vm.races(r.regattaId) }.collectAsState(initial = emptyList())
    val briefingItems by remember(r.regattaId) { vm.briefing(r.regattaId) }.collectAsState(initial = emptyList())
    val briefingRows by remember(r.regattaId) { vm.briefingRows(r.regattaId) }.collectAsState(initial = -1)
    val remindOn = remember { AppPrefs.remindBriefing(ctx) }
    val reminder = if (briefingRows < 0) null
    else startReminder(remindOn, regattaRaces, briefingItems, opened = briefingRows > 0)
    var askBriefing by remember { mutableStateOf<StartReminder?>(null) }

    Box(Modifier.fillMaxSize().background(bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onBack,
                    colors = ButtonDefaults.textButtonColors(contentColor = fg)
                ) { Text("Zurück") }
                Spacer(Modifier.weight(1f))
                Text("Lauf ${r.number}", color = fg, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                Box(Modifier.width(72.dp), contentAlignment = Alignment.CenterEnd) {
                    if (seq == null && r.closedAt == null) {
                        TextButton(
                            onClick = { menuOpen = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = fg)
                        ) { Text("☰", fontSize = 24.sp) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (r.manual) {
                                DropdownMenuItem(
                                    text = { Text("Nicht nachtragen, Startuhr verwenden") },
                                    onClick = {
                                        menuOpen = false
                                        if (results.isEmpty()) {
                                            vm.setManual(r, false)
                                        } else {
                                            showLeaveManual = true
                                        }
                                    }
                                )
                            } else {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            (if (r.demo) "✓ " else "") + "Demo-Countdown (5 min = 50 s)"
                                        )
                                    },
                                    onClick = { vm.setDemo(r, !r.demo); menuOpen = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Ergebnisse nachtragen (ohne Uhr)") },
                                    onClick = { vm.setManual(r, true); menuOpen = false }
                                )
                                if (staggeredOn) {
                                    DropdownMenuItem(
                                        text = { Text("Startgruppen für diesen Lauf") },
                                        onClick = { showGroups = true; menuOpen = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (r.closedAt != null) {
                ClosedBody(vm, r, boats, results, plan, onGroups = { showGroups = true })
            } else if (r.manual) {
                ManualBody(vm, r, boats, results)
            } else if (seq != null && seq.phase == Phase.RUNNING) {
                RunningBody(vm, r, seq, boats, results, plan, onReset = { showReset = true }, onGroups = { showGroups = true })
            } else {
                Spacer(Modifier.weight(1f))

                if (seq == null) {
                    Text("Bereit", color = fg, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    if (r.demo) {
                        Text("DEMO-MODUS: Countdown 6x schneller", color = fg, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(24.dp))
                    val prepText = prepLabel
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { vm.setPrepSeconds(r, StartSequence.adjustPrep(r.prepSeconds, -10)) },
                            enabled = !r.demo && r.prepSeconds > StartSequence.MIN_PREP_SECONDS,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = fg)
                        ) { Text("-10 s") }
                        Column(
                            Modifier.padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Uhr startet bei", color = fg, fontSize = 14.sp)
                            Text(
                                prepText,
                                color = fg,
                                fontSize = 36.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { vm.setPrepSeconds(r, StartSequence.adjustPrep(r.prepSeconds, 10)) },
                            enabled = !r.demo && r.prepSeconds < StartSequence.MAX_PREP_SECONDS,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = fg)
                        ) { Text("+10 s") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            onClick = { vm.setPrepSeconds(r, StartSequence.adjustPrep(r.prepSeconds, -60)) },
                            enabled = !r.demo && r.prepSeconds > StartSequence.MIN_PREP_SECONDS,
                            colors = ButtonDefaults.textButtonColors(contentColor = fg)
                        ) { Text("-1 min") }
                        TextButton(
                            onClick = { vm.setPrepSeconds(r, StartSequence.adjustPrep(r.prepSeconds, 60)) },
                            enabled = !r.demo && r.prepSeconds < StartSequence.MAX_PREP_SECONDS,
                            colors = ButtonDefaults.textButtonColors(contentColor = fg)
                        ) { Text("+1 min") }
                    }
                    Spacer(Modifier.height(24.dp))
                    val first = if (plan.staggered) " (${Stagger.startName(0)})" else ""
                    Text(
                        "$prepText  Uhr startet\n" +
                            "${clkMs(300_000L / div)}  Klassenflagge$first hoch, 1x hupen\n" +
                            "${clkMs(240_000L / div)}  P-Flagge hoch, 1x hupen\n" +
                            "${clkMs(60_000L / div)}  P-Flagge runter, 1x hupen\n" +
                            "0:00  Klassenflagge runter, Start$first, 1x hupen" +
                            Stagger.scheduleLines(plan.count, r.demo).joinToString("") { "\n$it" },
                        color = fg,
                        fontSize = if (plan.staggered) 14.sp else 17.sp,
                        lineHeight = if (plan.staggered) 20.sp else 26.sp
                    )
                    if (staggeredOn) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (plan.staggered) startGroupSummary(boats, plan)
                            else "Versetzter Start ist an, aber alle Boote starten gemeinsam.",
                            color = fg,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { showGroups = true }
                        )
                    }
                } else {
                    Text(if (r.demo) "bis zum Start (DEMO)" else "bis zum Start", color = fg, fontSize = 20.sp)
                    Text(
                        seq.text,
                        color = fg,
                        fontSize = 96.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        phaseText(seq.phase, div),
                        color = fg,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.weight(1f))

                if (seq == null) {
                    Button(
                        onClick = { if (reminder == null) vm.startRace(r, plan) else askBriefing = reminder },
                        modifier = Modifier.fillMaxWidth().height(80.dp)
                    ) { Text("START (Uhr ab $prepLabel)", fontSize = 22.sp) }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { vm.setManual(r, true) },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Ergebnisse nachtragen (ohne Uhr)") }
                } else {
                    OutlinedButton(
                        onClick = { showReset = true },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color.White)
                    ) { Text("Startsequenz abbrechen / neu starten") }
                }
            }
        }

        // Großer Hinweis bei jedem Signal (antippen blendet ihn früher aus)
        if (seq != null && cue != null && dismissed != cue.key && r.closedAt == null) {
            Box(
                Modifier.fillMaxSize().background(bg).clickable { dismissed = cue.key },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val isStart = cue.big == "START"
                    val several = cue.lines.size > 1
                    Text(
                        cue.big,
                        color = Color.White,
                        fontSize = if (isStart) 88.sp else 160.sp,
                        lineHeight = if (isStart) 100.sp else 176.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (cue.unit.isNotEmpty()) {
                        Text(
                            cue.unit,
                            color = Color.White,
                            fontSize = 32.sp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    cue.lines.forEach { line ->
                        Spacer(Modifier.height(if (several) 16.dp else 24.dp))
                        if (line.group != null && (several || cue.unit != line.group)) {
                            Text(
                                line.group,
                                color = Color.White,
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                        Text(
                            line.flag,
                            color = Color.White,
                            fontSize = 30.sp,
                            lineHeight = 38.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            line.move,
                            color = Color.White,
                            fontSize = if (several) 44.sp else 60.sp,
                            lineHeight = if (several) 52.sp else 70.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(cue.horn, color = Color.White, fontSize = 28.sp, lineHeight = 36.sp)
                    Spacer(Modifier.height(24.dp))
                    Text(
                        seq.text,
                        color = Color.White,
                        fontSize = 32.sp,
                        lineHeight = 40.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }

    if (showGroups) {
        val started = pe != null
        val byBoat = results.associateBy { it.boatId }
        RaceStartGroupsDialog(
            boats = boats,
            plan = plan,
            started = started,
            allowed = { b, e ->
                val res = byBoat[b.id]
                val t = res?.finishMillis
                !started || r.manual || res == null || res.status != Status.FINISHED.name || t == null ||
                    Stagger.moveSailed(
                        t, plan.offsetMs(b.id, r.demo),
                        Stagger.startIndex(e, plan.count) * Stagger.intervalMs(r.demo)
                    ) != null
            },
            onPick = { b, e -> vm.setRaceEarlier(r, plan, b.id, e, byBoat[b.id]) },
            onDismiss = { showGroups = false }
        )
    }

    askBriefing?.let { rem ->
        AlertDialog(
            onDismissRequest = { askBriefing = null },
            title = { Text("Steuerleutebesprechung") },
            text = {
                Text(
                    when (rem) {
                        StartReminder.NotOpened -> "Die Besprechung wurde für diese Regatta noch nicht abgehakt."
                        is StartReminder.Open ->
                            if (rem.count == 1) "1 Punkt der Besprechung ist noch offen."
                            else "${rem.count} Punkte der Besprechung sind noch offen."
                    } + "\n\nBei \"Trotzdem starten\" läuft die Uhr ab dem Tippen."
                )
            },
            confirmButton = {
                TextButton(onClick = { askBriefing = null; vm.startRace(r, plan) }) { Text("Trotzdem starten") }
            },
            dismissButton = {
                TextButton(onClick = { askBriefing = null; onBriefing() }) { Text("Zur Besprechung") }
            }
        )
    }

    if (showLeaveManual) {
        AlertDialog(
            onDismissRequest = { showLeaveManual = false },
            title = { Text("Nachtragen beenden?") },
            text = { Text("Die ${results.size} bereits eingetragenen Ergebnisse dieses Laufs werden gelöscht. Danach kannst du den Lauf mit der Startuhr starten.") },
            confirmButton = {
                TextButton(onClick = { vm.setManual(r, false); showLeaveManual = false }) { Text("Löschen und zur Uhr") }
            },
            dismissButton = { TextButton(onClick = { showLeaveManual = false }) { Text("Abbrechen") } }
        )
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("Lauf zurücksetzen?") },
            text = {
                Text(
                    if (results.isNotEmpty()) "Die Uhr wird zurückgesetzt und alle bereits genommenen Zeiten dieses Laufs werden gelöscht."
                    else "Die Uhr wird zurückgesetzt. Danach kannst du neu starten."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.resetRace(r); showReset = false }) { Text("Zurücksetzen") }
            },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text("Weiterlaufen lassen") } }
        )
    }
}

// ---------- Zielankunft ----------

private data class BoatRow(
    val boat: Boat,
    val result: RaceResult?,
    val status: Status?,        // null = noch kein Ergebnis
    val points: Double?,
    val correctedSec: Long?,
    val rawMillis: Long?,       // gesegelte Zeit ohne Korrektur
    val adjustMillis: Long,     // Zuschlag (+) oder Abzug (-)
    val note: String,
    val start: String = ""      // versetzter Start: "1. Start" usw., sonst leer
)

/**
 * Rechnet mit der getesteten Wertungslogik. Boote ohne gültiges Ergebnis sind "offen"
 * (status = null) und zählen hier vorläufig als DNC. Ein Zuschlag wird auf die gesegelte
 * Zeit gerechnet, danach folgt die Umrechnung nach Yardstick.
 */
private fun buildRows(boats: List<Boat>, results: List<RaceResult>, plan: Stagger.Plan? = null): List<BoatRow> {
    val byBoat = results.associateBy { it.boatId }
    val parsed = boats.map { b ->
        val res = byBoat[b.id]
        val st = res?.let { runCatching { Status.valueOf(it.status) }.getOrNull() }
        val valid = res != null && st != null && !(st == Status.FINISHED && res.finishMillis == null)
        Triple(b, if (valid) res else null, if (valid) st else null)
    }
    val entries = parsed.map { (b, res, st) ->
        if (res == null || st == null) RaceEntry(b.id, b.yardstick, Status.DNC)
        else RaceEntry(
            b.id, b.yardstick, st,
            res.finishMillis?.plus(res.adjustMillis)?.coerceAtLeast(0L)
        )
    }
    val points = scoreRace(entries)
    val rows = parsed.mapIndexed { i, (b, res, st) ->
        BoatRow(
            boat = b,
            result = res,
            status = st,
            points = points[b.id],
            correctedSec = if (st == Status.FINISHED) correctedSeconds(entries[i]) else null,
            rawMillis = res?.finishMillis,
            adjustMillis = res?.adjustMillis ?: 0L,
            note = res?.note ?: "",
            start = if (plan != null && plan.staggered) Stagger.startName(plan.indexOf(b.id)) else ""
        )
    }
    fun group(r: BoatRow) = when (r.status) {
        null -> 0
        Status.FINISHED -> 1
        else -> 2
    }
    return rows.sortedWith(
        compareBy<BoatRow>({ group(it) }, { it.points ?: 0.0 }, { it.boat.helmName })
    )
}

private fun fmtPoints(p: Double): String =
    if (p % 1.0 == 0.0) p.toInt().toString() else String.format(Locale.GERMAN, "%.1f", p)

private fun fmtYs(d: Double): String =
    if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

@Composable
private fun ColumnScope.RunningBody(
    vm: RegattaViewModel,
    r: Race,
    seq: SequenceState,
    boats: List<Boat>,
    results: List<RaceResult>,
    plan: Stagger.Plan,
    onReset: () -> Unit,
    onGroups: () -> Unit
) {
    val pe = r.pressedAtElapsed
    val pw = r.pressedAtWall

    val stamps by remember(r.id) { vm.stamps(r.id) }.collectAsState(initial = emptyList())

    var assigningStamp by remember { mutableStateOf<FinishStamp?>(null) }
    var discardingStamp by remember { mutableStateOf<FinishStamp?>(null) }
    var boatAction by remember { mutableStateOf<Boat?>(null) }
    var pendingStatus by remember { mutableStateOf<Pair<Boat, Status>?>(null) }
    var adjusting by remember { mutableStateOf<BoatRow?>(null) }
    var showClose by remember { mutableStateOf(false) }
    var promptDismissed by remember { mutableStateOf(false) }

    val rows = remember(boats, results, plan) { buildRows(boats, results, plan) }
    val openRows = rows.filter { it.status == null }
    val allDone = boats.isNotEmpty() && openRows.isEmpty() && stamps.isEmpty()
    LaunchedEffect(allDone) { if (!allDone) promptDismissed = false }

    Text(if (plan.staggered) "seit dem ${Stagger.startName(0)}" else "seit dem Start", color = Color.White, fontSize = 16.sp)
    Text(
        seq.text,
        color = Color.White,
        fontSize = 56.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold
    )
    // Versetzter Start: Countdown der nächsten Gruppe
    if (plan.staggered && pe != null && pw != null) {
        val sinceFirst = StartSequence.sinceMillis(pe, pw, android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis()) -
            StartSequence.prepMs(r.prepSeconds, r.demo)
        val next = Stagger.followUp(sinceFirst, plan.count, r.demo)
        if (next != null) {
            val div = if (r.demo) StartSequence.DEMO_DIVISOR else 1
            val name = Stagger.startName(next.index)
            Card(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = phaseColor(next.phase) ?: Color.DarkGray, contentColor = Color.White
                )
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("$name in", fontSize = 14.sp)
                        Text(
                            when (next.phase) {
                                Phase.CLASS_FLAG_UP -> "Klassenflagge oben · bei ${clkMs(240_000L / div)}: P-Flagge hoch"
                                Phase.P_FLAG_UP -> "P-Flagge oben · bei ${clkMs(60_000L / div)}: P-Flagge runter"
                                else -> "bei 0:00: Klassenflagge runter, Start"
                            },
                            fontSize = 13.sp
                        )
                    }
                    Text(next.text, fontSize = 36.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
        TextButton(onClick = onGroups, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text("Startgruppen (${plan.count} Starts)")
        }
    } else {
        Spacer(Modifier.height(8.dp))
    }

    // Zeitmarken ohne Boot
    if (stamps.isNotEmpty()) {
        Text("Zeiten ohne Boot - antippen zum Zuordnen", color = Color.White, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Column(
            Modifier.fillMaxWidth().heightIn(max = 170.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stamps.forEach { st -> StampCard(st) { assigningStamp = st } }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (boats.isEmpty()) {
        Text(
            "Keine Boote gemeldet. Bitte zuerst die Meldeliste ausfüllen.",
            color = Color.White,
            modifier = Modifier.weight(1f)
        )
    } else {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(rows, key = { it.boat.id }) { row ->
                BoatRowCard(
                    row = row,
                    onSelect = { boatAction = row.boat },
                    onUndo = { row.result?.let { vm.undoResult(it, plan.offsetMs(row.boat.id, r.demo)) } },
                    onAdjust = { adjusting = row }
                )
            }
        }
    }

    Spacer(Modifier.height(8.dp))

    Button(
        onClick = {
            // Die Zeit wird in dem Moment genommen, in dem du tippst.
            if (pe != null && pw != null) {
                val since = StartSequence.sinceMillis(
                    pe, pw, android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis()
                )
                vm.addStamp(r.id, (since - StartSequence.prepMs(r.prepSeconds, r.demo)).coerceAtLeast(0L))
            }
        },
        modifier = Modifier.fillMaxWidth().height(88.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1B5E20))
    ) { Text("ZEIT NEHMEN", fontSize = 26.sp, fontWeight = FontWeight.Bold) }

    Spacer(Modifier.height(6.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onReset,
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
        ) { Text("Zurücksetzen") }
        OutlinedButton(
            onClick = { showClose = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            border = BorderStroke(1.dp, Color.White)
        ) { Text("Lauf abschließen", fontWeight = FontWeight.Bold) }
    }

    // ----- Zeit einem Boot zuordnen -----
    assigningStamp?.let { st ->
        AlertDialog(
            onDismissRequest = { assigningStamp = null },
            title = { Text("Zeit ${StartSequence.formatClockTenths(st.finishMillis)}: welches Boot?") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (openRows.isEmpty()) {
                        Text("Alle Boote haben schon ein Ergebnis. Tippe bei dem Boot, das du ändern willst, auf \"Rückgängig\".")
                    }
                    // Beim versetzten Start nur Boote, deren Gruppe zu dieser Zeit schon gestartet war
                    val possible = openRows.filter {
                        Stagger.sailedMillis(st.finishMillis, plan.offsetMs(it.boat.id, r.demo)) != null
                    }
                    if (possible.size < openRows.size) {
                        Text(
                            "${openRows.size - possible.size} Boot(e) fehlen hier, weil ihr Start zu dieser Zeit noch nicht war.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    possible.forEach { row ->
                        val off = plan.offsetMs(row.boat.id, r.demo)
                        OutlinedButton(
                            onClick = { vm.assignStamp(st, row.boat.id, off); assigningStamp = null },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "${row.boat.helmName}  (${row.boat.boatType})" +
                                    if (plan.staggered) "\n${row.start} · gesegelt " +
                                        StartSequence.formatClock((st.finishMillis - off) / 1000) else ""
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { discardingStamp = st; assigningStamp = null }) { Text("Zeit verwerfen") }
            },
            dismissButton = { TextButton(onClick = { assigningStamp = null }) { Text("Abbrechen") } }
        )
    }

    discardingStamp?.let { st ->
        AlertDialog(
            onDismissRequest = { discardingStamp = null },
            title = { Text("Zeit verwerfen?") },
            text = { Text("Die Zeit ${StartSequence.formatClockTenths(st.finishMillis)} wird gelöscht.") },
            confirmButton = {
                TextButton(onClick = { vm.discardStamp(st.id); discardingStamp = null }) { Text("Verwerfen") }
            },
            dismissButton = { TextButton(onClick = { discardingStamp = null }) { Text("Abbrechen") } }
        )
    }

    // ----- Boot antippen: nur ohne Zeit werten (Zeiten werden über die gelbe Zeitkarte zugeordnet) -----
    boatAction?.let { boat ->
        AlertDialog(
            onDismissRequest = { boatAction = null },
            title = { Text(boat.helmName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Boot ohne Zeit werten:")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Status.DNF, Status.DNS, Status.DSQ, Status.RET).forEach { st ->
                            OutlinedButton(
                                onClick = { pendingStatus = boat to st; boatAction = null },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(0.dp)
                            ) { Text(st.name) }
                        }
                    }
                    if (stamps.isNotEmpty()) {
                        Text(
                            "Eine genommene Zeit ordnest du zu, indem du oben die gelbe Zeit antippst.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { boatAction = null }) { Text("Abbrechen") } }
        )
    }

    pendingStatus?.let { (boat, st) ->
        AlertDialog(
            onDismissRequest = { pendingStatus = null },
            title = { Text("${st.name} für ${boat.helmName}?") },
            text = { Text("Das Boot wird in diesem Lauf mit ${st.name} gewertet.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveResult(r.id, boat.id, st, null)
                    pendingStatus = null
                }) { Text("Bestätigen") }
            },
            dismissButton = { TextButton(onClick = { pendingStatus = null }) { Text("Abbrechen") } }
        )
    }

    adjusting?.let { row ->
        AdjustDialog(
            row = row,
            onDismiss = { adjusting = null },
            onSave = { adj, note ->
                row.result?.let { vm.adjustResult(it, adj, note) }
                adjusting = null
            }
        )
    }

    // ----- Lauf abschließen -----
    if (allDone && !promptDismissed && !showClose && assigningStamp == null && boatAction == null && pendingStatus == null) {
        AlertDialog(
            onDismissRequest = { promptDismissed = true },
            title = { Text("Alle Boote haben ein Ergebnis") },
            text = { Text("Lauf jetzt abschließen?") },
            confirmButton = {
                TextButton(onClick = { vm.closeRace(r, emptyList(), Status.DNF) }) { Text("Lauf abschließen") }
            },
            dismissButton = { TextButton(onClick = { promptDismissed = true }) { Text("Noch nicht") } }
        )
    }

    if (showClose) {
        CloseRaceDialog(vm, r, openRows, stamps.size) { showClose = false }
    }
}

/**
 * Rückfrage beim Abschließen eines Laufs. Zeiten ohne Boot müssen erst zugeordnet sein;
 * Boote ohne Ergebnis werden als DNF oder DNC gewertet.
 */
@Composable
private fun CloseRaceDialog(
    vm: RegattaViewModel,
    r: Race,
    openRows: List<BoatRow>,
    stampCount: Int,
    onDismiss: () -> Unit
) {
    if (stampCount > 0) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Zeiten ohne Boot") },
            text = {
                Text("$stampCount Zeit(en) sind noch keinem Boot zugeordnet. Bitte zuerst zuordnen oder verwerfen.")
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Zurück") } }
        )
    } else if (openRows.isEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Lauf abschließen?") },
            text = { Text("Die Wertung für diesen Lauf wird festgehalten.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.closeRace(r, emptyList(), Status.DNF)
                    onDismiss()
                }) { Text("Abschließen") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Boote ohne Ergebnis") },
            text = {
                Text(
                    "${openRows.size} Boot(e) haben noch kein Ergebnis:\n" +
                        openRows.joinToString("\n") { it.boat.helmName } +
                        "\n\nWie sollen sie gewertet werden?\n" +
                        "DNF: war am Start, kam nicht ins Ziel.\n" +
                        "DNC: war gar nicht am Start."
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        vm.closeRace(r, openRows.map { it.boat.id }, Status.DNF)
                        onDismiss()
                    }) { Text("Als DNF") }
                    TextButton(onClick = {
                        vm.closeRace(r, openRows.map { it.boat.id }, Status.DNC)
                        onDismiss()
                    }) { Text("Als DNC") }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Zurück") } }
        )
    }
}

// ---------- Nachtragen: Ergebnisse von Hand eintragen ----------

@Composable
private fun ColumnScope.ManualBody(vm: RegattaViewModel, r: Race, boats: List<Boat>, results: List<RaceResult>) {
    val rows = remember(boats, results) { buildRows(boats, results) }
    val openRows = rows.filter { it.status == null }
    var editing by remember { mutableStateOf<BoatRow?>(null) }
    var adjusting by remember { mutableStateOf<BoatRow?>(null) }
    var showClose by remember { mutableStateOf(false) }

    Text("Ergebnisse nachtragen", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Text(
        "Boot antippen und gesegelte Zeit eingeben, z. B. 43:12 oder 4312.",
        color = Color.White,
        fontSize = 14.sp,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(8.dp))

    if (boats.isEmpty()) {
        Text(
            "Keine Boote gemeldet. Bitte zuerst die Meldeliste ausfüllen.",
            color = Color.White,
            modifier = Modifier.weight(1f)
        )
    } else {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(rows, key = { it.boat.id }) { row ->
                BoatRowCard(
                    row = row,
                    onSelect = { editing = row },
                    onUndo = {},
                    onAdjust = { adjusting = row },
                    allowUndo = false,
                    alwaysSelectable = true
                )
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        "${rows.size - openRows.size} von ${rows.size} Booten eingetragen",
        color = Color.White,
        fontSize = 14.sp
    )
    Spacer(Modifier.height(6.dp))
    Button(
        onClick = { showClose = true },
        enabled = boats.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().height(64.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF263238))
    ) { Text("Lauf abschließen", fontSize = 20.sp, fontWeight = FontWeight.Bold) }

    editing?.let { row ->
        key(row.boat.id) {
            EntryDialog(
                row = row,
                onDismiss = { editing = null },
                onSave = { status, millis ->
                    vm.saveResult(r.id, row.boat.id, status, millis, keep = row.result)
                    // Bei einem neuen Eintrag gleich das nächste offene Boot anbieten
                    editing = if (row.status == null) openRows.firstOrNull { it.boat.id != row.boat.id } else null
                },
                onDelete = {
                    row.result?.let { vm.deleteResult(it) }
                    editing = null
                }
            )
        }
    }

    adjusting?.let { row ->
        AdjustDialog(
            row = row,
            onDismiss = { adjusting = null },
            onSave = { adj, note ->
                row.result?.let { vm.adjustResult(it, adj, note) }
                adjusting = null
            }
        )
    }

    if (showClose) {
        CloseRaceDialog(vm, r, openRows, 0) { showClose = false }
    }
}

/** Gesegelte Zeit oder Status (DNF, DNS, ...) für ein Boot eintragen. */
@Composable
private fun EntryDialog(
    row: BoatRow,
    onDismiss: () -> Unit,
    onSave: (Status, Long?) -> Unit,
    onDelete: () -> Unit
) {
    val boat = row.boat
    var text by remember {
        mutableStateOf(if (row.status == Status.FINISHED) row.rawMillis?.let { TimeInput.format(it) } ?: "" else "")
    }
    val millis = TimeInput.parse(text)
    val focus = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        title = { Text(boat.helmName) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tastatur gleich öffnen (erst wenn das Dialogfenster aufgebaut ist)
                LaunchedEffect(Unit) {
                    delay(150)
                    runCatching { focus.requestFocus() }
                }
                Text(
                    "${boat.boatType} - YS ${fmtYs(boat.yardstick)}" +
                        (if (boat.crewName.isNotBlank()) "  -  ${boat.crewName}" else "") +
                        (row.status?.let { "\nBisher: " + if (it == Status.FINISHED) TimeInput.format(row.rawMillis ?: 0L) else it.name } ?: ""),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Gesegelte Zeit") },
                    placeholder = { Text("43:12") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (millis != null) onSave(Status.FINISHED, millis) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                Text(
                    when {
                        text.isBlank() -> "Format: 43:12, 1:05:30 oder nur Ziffern (4312)"
                        millis == null -> "Ungültig. Format: 43:12, 1:05:30 oder 4312"
                        else -> "= ${TimeInput.format(millis)} gesegelt, berechnet " +
                            StartSequence.formatClock(correctedSeconds(RaceEntry(boat.id, boat.yardstick, Status.FINISHED, millis)))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (text.isNotBlank() && millis == null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (row.status == Status.FINISHED && row.adjustMillis != 0L) {
                    Text(
                        "Die Zeitkorrektur (${if (row.adjustMillis > 0) "+" else "-"}" +
                            "${StartSequence.formatClock(abs(row.adjustMillis) / 1000)}) bleibt erhalten.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text("Oder nicht im Ziel:", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(Status.DNF, Status.DNS, Status.DSQ, Status.RET, Status.DNC).forEach { st ->
                        val current = row.status == st
                        val mod = Modifier.weight(1f)
                        if (current) {
                            Button(onClick = { onSave(st, null) }, modifier = mod, contentPadding = PaddingValues(0.dp)) {
                                Text(st.name, fontSize = 13.sp)
                            }
                        } else {
                            OutlinedButton(onClick = { onSave(st, null) }, modifier = mod, contentPadding = PaddingValues(0.dp)) {
                                Text(st.name, fontSize = 13.sp)
                            }
                        }
                    }
                }
                Text(
                    "DNF/DNS/DSQ/RET: war im Startgebiet. DNC: war nicht am Start.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (row.result != null) {
                    TextButton(onClick = onDelete) { Text("Eintrag entfernen") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = millis != null, onClick = { onSave(Status.FINISHED, millis) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun StampCard(st: FinishStamp, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF59D), contentColor = Color.Black)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                StartSequence.formatClockTenths(st.finishMillis),
                fontSize = 26.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text("Boot zuordnen", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ColumnScope.ClosedBody(
    vm: RegattaViewModel,
    r: Race,
    boats: List<Boat>,
    results: List<RaceResult>,
    plan: Stagger.Plan,
    onGroups: () -> Unit
) {
    val rows = remember(boats, results, plan) { buildRows(boats, results, if (r.manual) null else plan) }
    var adjusting by remember { mutableStateOf<BoatRow?>(null) }

    Spacer(Modifier.height(8.dp))
    Text(
        "Lauf abgeschlossen",
        color = Color.White,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold
    )
    if (plan.staggered && !r.manual) {
        TextButton(onClick = onGroups, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text("Startgruppen (${plan.count} Starts)")
        }
    } else {
        Spacer(Modifier.height(12.dp))
    }
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(rows, key = { it.boat.id }) { row ->
            BoatRowCard(
                row = row,
                onSelect = {},
                onUndo = {},
                onAdjust = { adjusting = row },
                showPoints = true,
                allowUndo = false
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = { vm.reopenRace(r) },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        border = BorderStroke(1.dp, Color.White)
    ) { Text("Lauf wieder öffnen (zum Korrigieren)") }

    adjusting?.let { row ->
        AdjustDialog(
            row = row,
            onDismiss = { adjusting = null },
            onSave = { adj, note ->
                row.result?.let { vm.adjustResult(it, adj, note) }
                adjusting = null
            }
        )
    }
}

@Composable
private fun BoatRowCard(
    row: BoatRow,
    onSelect: () -> Unit,
    onUndo: () -> Unit,
    onAdjust: () -> Unit,
    showPoints: Boolean = false,
    allowUndo: Boolean = true,
    allowAdjust: Boolean = true,
    alwaysSelectable: Boolean = false
) {
    val open = row.status == null
    val finished = row.status == Status.FINISHED

    val detail = when {
        open -> "${row.boat.boatType} - YS ${fmtYs(row.boat.yardstick)}"
        finished -> {
            val raw = row.rawMillis ?: 0L
            val adj = row.adjustMillis
            val timeText = if (adj == 0L) {
                StartSequence.formatClock(raw / 1000)
            } else {
                StartSequence.formatClock(raw / 1000) +
                    (if (adj > 0) " + " else " - ") + StartSequence.formatClock(abs(adj) / 1000) +
                    " = " + StartSequence.formatClock((raw + adj).coerceAtLeast(0L) / 1000)
            }
            "Platz ${fmtPoints(row.points ?: 0.0)}  -  Zeit $timeText  -  berechnet " +
                StartSequence.formatClock(row.correctedSec ?: 0L)
        }
        showPoints -> "${row.status?.name}  -  ${fmtPoints(row.points ?: 0.0)} Punkte"
        else -> row.status?.name ?: ""
    }

    Card(
        modifier = Modifier.fillMaxWidth().let { if (open || alwaysSelectable) it.clickable { onSelect() } else it },
        colors = CardDefaults.cardColors(
            containerColor = if (open) Color.White else Color(0xFFE0E0E0),
            contentColor = Color.Black
        )
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth()) {
            Text(
                row.boat.helmName + if (row.start.isNotEmpty()) "  ·  ${row.start}" else "",
                style = MaterialTheme.typography.titleMedium
            )
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (finished && row.note.isNotBlank()) {
                Text("Grund: ${row.note}", style = MaterialTheme.typography.bodyMedium)
            }
            if (!open && ((allowAdjust && finished) || allowUndo)) {
                // Karte ist immer hell, darum feste dunkle Knopffarbe (auch im Nachtmodus lesbar)
                val btn = ButtonDefaults.textButtonColors(contentColor = Color(0xFF1B6BB3))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (allowAdjust && finished) {
                        TextButton(onClick = onAdjust, colors = btn) { Text("Zeit korrigieren") }
                    }
                    if (allowUndo) {
                        TextButton(onClick = onUndo, colors = btn) { Text("Rückgängig") }
                    }
                }
            }
        }
    }
}

/** Zuschlag (+) oder Abzug (-) in Minuten und Sekunden auf die gesegelte Zeit. */
@Composable
private fun AdjustDialog(row: BoatRow, onDismiss: () -> Unit, onSave: (Long, String) -> Unit) {
    val res = row.result
    val cur = res?.adjustMillis ?: 0L
    val curSec = abs(cur) / 1000

    var plus by remember { mutableStateOf(cur >= 0) }
    var minutes by remember { mutableStateOf(if (curSec == 0L) "" else (curSec / 60).toString()) }
    var seconds by remember { mutableStateOf(if (curSec == 0L) "" else (curSec % 60).toString()) }
    var note by remember { mutableStateOf(res?.note ?: "") }

    val m = if (minutes.isBlank()) 0L else minutes.toLongOrNull()
    val s = if (seconds.isBlank()) 0L else seconds.toLongOrNull()
    val valid = m != null && s != null && m >= 0 && s >= 0
    val adj = if (m != null && s != null) (if (plus) 1L else -1L) * (m * 60 + s) * 1000 else 0L

    val raw = res?.finishMillis ?: 0L
    val newTime = (raw + adj).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zeit korrigieren: ${row.boat.helmName}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Gesegelte Zeit: ${StartSequence.formatClock(raw / 1000)}\n" +
                        "Neue Zeit: ${StartSequence.formatClock(newTime / 1000)}",
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (plus) Button(onClick = { plus = true }) { Text("+ Zuschlag") }
                    else OutlinedButton(onClick = { plus = true }) { Text("+ Zuschlag") }
                    if (!plus) Button(onClick = { plus = false }) { Text("- Abzug") }
                    else OutlinedButton(onClick = { plus = false }) { Text("- Abzug") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        minutes, { minutes = it },
                        label = { Text("Minuten") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        seconds, { seconds = it },
                        label = { Text("Sekunden") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    note, { note = it },
                    label = { Text("Grund (optional)") },
                    singleLine = true
                )
                Text(
                    "Der Zuschlag wird auf die gesegelte Zeit gerechnet, danach wird nach Yardstick umgerechnet. Leere Felder entfernen die Korrektur.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(adj, note.trim()) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
