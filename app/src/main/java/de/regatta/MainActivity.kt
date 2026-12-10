package de.regatta

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SuggestionChip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.sp
import de.regatta.backup.AutoBackupStore
import de.regatta.boats.PastBoat
import de.regatta.boats.crewSuggestions
import de.regatta.update.StartupNotices
import de.regatta.briefing.briefingDoneAt
import de.regatta.briefing.formatTime
import de.regatta.briefing.openCount
import de.regatta.boats.crewsForHelm
import de.regatta.boats.findMember
import de.regatta.boats.helmSuggestions
import de.regatta.boats.helmsWithoutInput
import de.regatta.boats.memberBoat
import de.regatta.boats.findClass
import de.regatta.boats.isKnownHelm
import de.regatta.boats.lastYardstick
import de.regatta.boats.matchingClasses
import de.regatta.boats.nameKey
import de.regatta.boats.typesForHelm
import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.Member
import de.regatta.eval.formatDateDe
import de.regatta.eval.groupByYear
import de.regatta.eval.seasonOf
import de.regatta.data.Regatta
import java.time.LocalDate
import java.util.UUID

const val APP_VERSION = "0.20"

class MainActivity : ComponentActivity() {
    /** Wird bei jedem Zurückkehren in die App erhöht (Prüfung der Mail-Erinnerung). */
    private val resumeTick = mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    override fun onStop() {
        super.onStop()
        // App verlassen: automatisch sichern, falls sich etwas geändert hat
        AutoBackupStore.trigger(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Statusleiste/Navigationsleiste passend zu Hell/Dunkel (Symbole immer lesbar)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val lastCrash = CrashLog.read(this)
        // Startbildschirm nur beim echten Öffnen, nicht nach Drehen o. Ä.
        val splashWanted = savedInstanceState == null && AppPrefs.showSplash(this)
        setContent {
            RegattaTheme {
                // Nach einem Absturz zuerst den Fehlerbericht zeigen (ohne Datenbankzugriff)
                var report by rememberSaveable { mutableStateOf(lastCrash) }
                var splash by rememberSaveable { mutableStateOf(splashWanted && lastCrash == null) }
                val r = report
                if (r != null) {
                    CrashScreen(r) { report = null }
                } else {
                    // Die App lädt schon im Hintergrund, der Startbildschirm liegt darüber
                    Box(Modifier.fillMaxSize()) {
                        RegattaApp()
                        if (splash) SplashScreen { splash = false }
                        else StartupNotices { BackupReminder(resumeTick.intValue) }
                    }
                }
            }
        }
    }
}

@Composable
fun RegattaApp(vm: RegattaViewModel = viewModel()) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showRaces by rememberSaveable { mutableStateOf(false) }
    var showStandings by rememberSaveable { mutableStateOf(false) }
    var raceId by rememberSaveable { mutableStateOf<String?>(null) }
    var showChampionship by rememberSaveable { mutableStateOf(false) }
    var showBoatClasses by rememberSaveable { mutableStateOf(false) }
    var showMembers by rememberSaveable { mutableStateOf(false) }
    var showBriefingTemplate by rememberSaveable { mutableStateOf(false) }
    var showBriefing by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showReceive by remember { mutableStateOf(false) }
    var showSendRegatta by remember { mutableStateOf<String?>(null) }
    val regattas by vm.regattas.collectAsState(initial = emptyList())
    val selected = regattas.firstOrNull { it.id == selectedId }
    val currentRaceId = raceId

    BackHandler(enabled = selected != null || showChampionship || showBoatClasses || showMembers || showBriefingTemplate || showSettings) {
        when {
            selected == null -> {
                showChampionship = false; showBoatClasses = false; showMembers = false
                showBriefingTemplate = false; showSettings = false
            }
            showBriefing -> showBriefing = false
            raceId != null -> raceId = null
            showRaces -> showRaces = false
            showStandings -> showStandings = false
            else -> selectedId = null
        }
    }

    RegattaTheme {
        Surface(Modifier.fillMaxSize()) {
            if (selected == null && showSettings) {
                SettingsScreen(onBack = { showSettings = false })
            } else if (selected == null && showBriefingTemplate) {
                BriefingTemplateScreen(vm = vm, onBack = { showBriefingTemplate = false })
            } else if (selected == null && showMembers) {
                MemberScreen(vm = vm, onBack = { showMembers = false })
            } else if (selected == null && showBoatClasses) {
                BoatClassScreen(vm = vm, onBack = { showBoatClasses = false })
            } else if (selected == null && showChampionship) {
                ChampionshipScreen(vm = vm, onBack = { showChampionship = false })
            } else if (selected == null) {
                RegattaListScreen(
                    regattas = regattas,
                    onOpen = {
                        selectedId = it.id; showRaces = false; showStandings = false; showBriefing = false; raceId = null
                    },
                    onChampionship = { showChampionship = true },
                    onBoatClasses = { showBoatClasses = true },
                    onMembers = { showMembers = true },
                    onBriefingTemplate = { showBriefingTemplate = true },
                    onSettings = { showSettings = true },
                    onReceive = { showReceive = true },
                    onAdd = { name, date, officer -> vm.addRegatta(name, date, officer) },
                    onEdit = { r, name, date, officer ->
                        vm.updateRegatta(r.copy(name = name, date = date, raceOfficer = officer))
                    },
                    onDelete = { vm.deleteRegatta(it.id) }
                )
            } else if (showBriefing) {
                BriefingScreen(vm = vm, regatta = selected, onBack = { showBriefing = false })
            } else if (currentRaceId != null) {
                RaceScreen(vm = vm, raceId = currentRaceId, onBack = { raceId = null }, onBriefing = { showBriefing = true })
            } else if (showStandings) {
                StandingsScreen(vm = vm, regatta = selected, onBack = { showStandings = false })
            } else if (showRaces) {
                RaceListScreen(
                    vm = vm,
                    regatta = selected,
                    onBack = { showRaces = false },
                    onOpen = { raceId = it.id }
                )
            } else {
                val boats by remember(selected.id) { vm.boats(selected.id) }
                    .collectAsState(initial = emptyList())
                val year = seasonOf(selected) ?: LocalDate.now().year
                LaunchedEffect(year) { vm.ensureBoatClasses(year) }
                val classes by remember(year) { vm.boatClasses(year) }.collectAsState(initial = emptyList())
                val history by vm.history.collectAsState(initial = emptyList())
                val members by vm.members.collectAsState(initial = emptyList())
                val briefing by remember(selected.id) { vm.briefing(selected.id) }.collectAsState(initial = emptyList())
                val briefingRows by remember(selected.id) { vm.briefingRows(selected.id) }.collectAsState(initial = 0)
                val doneAt = briefingDoneAt(briefing)
                val briefingStatus = when {
                    briefingRows == 0 -> "Noch nicht begonnen"
                    doneAt != null -> "Abgeschlossen um ${formatTime(doneAt)} Uhr"
                    else -> "${briefing.size - openCount(briefing)} von ${briefing.size} abgehakt"
                }
                val ctx = LocalContext.current
                BoatListScreen(
                    regatta = selected,
                    boats = boats,
                    classes = classes,
                    history = history,
                    members = members,
                    onBack = { selectedId = null },
                    onRaces = { showRaces = true },
                    onStandings = { showStandings = true },
                    briefingStatus = if (AppPrefs.briefingEnabled(ctx)) briefingStatus else null,
                    onBriefing = { showBriefing = true },
                    onSave = { vm.saveBoat(it) },
                    onDelete = { vm.deleteBoat(it.id) },
                    onStaggered = { vm.setStaggered(selected, it) },
                    onShare = { showSendRegatta = selected.id },
                    onEarlier = { b, e -> vm.setBoatEarlier(b, e) }
                )
            }

            // Weitergabe (v0.20): Regatta weitergeben, Empfangen
            val appCtx = LocalContext.current
            showSendRegatta?.let { id ->
                SendTransferFlow(
                    load = { de.regatta.backup.TransferStore.regatta(appCtx, id) },
                    onClose = { showSendRegatta = null }
                )
            }
            if (showReceive) {
                ReceiveTransferFlow(
                    onClose = { showReceive = false },
                    onDone = { msg ->
                        showReceive = false
                        android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_LONG).show()
                    }
                )
            }
        }
    }
}

// ---------- Regatta-Liste ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegattaListScreen(
    regattas: List<Regatta>,
    onOpen: (Regatta) -> Unit,
    onChampionship: () -> Unit,
    onBoatClasses: () -> Unit,
    onMembers: () -> Unit,
    onBriefingTemplate: () -> Unit,
    onSettings: () -> Unit,
    onReceive: () -> Unit = {},
    onAdd: (String, String, String) -> Unit,
    onEdit: (Regatta, String, String, String) -> Unit,
    onDelete: (Regatta) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Regatta?>(null) }
    // Frühere Wettfahrtsleitungen als Vorschlag (neueste Regatta zuerst)
    val pastOfficers = remember(regattas) {
        regattas.sortedByDescending { it.date }.map { it.raceOfficer.trim() }
            .filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }
    var toDelete by remember { mutableStateOf<Regatta?>(null) }
    // eingeklappte Jahre, durch Komma getrennt
    var collapsed by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(32.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "Vereinsregatta",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "v$APP_VERSION",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    TextButton(onClick = onChampionship) { Text("Meisterschaft") }
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("☰", fontSize = 24.sp) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Empfangen (QR-Code / Datei)") },
                                onClick = { menuOpen = false; onReceive() }
                            )
                            DropdownMenuItem(
                                text = { Text("Mitglieder") },
                                onClick = { menuOpen = false; onMembers() }
                            )
                            DropdownMenuItem(
                                text = { Text("Besprechung (Vorlage)") },
                                onClick = { menuOpen = false; onBriefingTemplate() }
                            )
                            DropdownMenuItem(
                                text = { Text("Bootsklassen & Yardstick") },
                                onClick = { menuOpen = false; onBoatClasses() }
                            )
                            DropdownMenuItem(
                                text = { Text("Vereinsmeisterschaft") },
                                onClick = { menuOpen = false; onChampionship() }
                            )
                            DropdownMenuItem(
                                text = { Text("Einstellungen & Datensicherung") },
                                onClick = { menuOpen = false; onSettings() }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Neue Regatta") }
        }
    ) { padding ->
        if (regattas.isEmpty()) {
            Text(
                "Noch keine Regatta. Tippe unten auf \"+ Neue Regatta\".",
                modifier = Modifier.padding(padding).padding(16.dp)
            )
        } else {
            val groups = remember(regattas) { groupByYear(regattas) }
            LazyColumn(
                Modifier.padding(padding),
                // unten Platz lassen, damit der Knopf "+ Neue Regatta" nichts verdeckt
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groups.forEach { g ->
                    val yearKey = g.year?.toString() ?: "ohne"
                    val open = yearKey !in collapsed.split(",")
                    item(key = "year-$yearKey") {
                        YearHeader(
                            label = g.year?.toString() ?: "Ohne Datum",
                            count = g.regattas.size,
                            open = open,
                            onToggle = {
                                val set = collapsed.split(",").filter { it.isNotEmpty() }.toMutableSet()
                                if (open) set.add(yearKey) else set.remove(yearKey)
                                collapsed = set.joinToString(",")
                            }
                        )
                    }
                    if (open) {
                        items(g.regattas, key = { it.id }) { r ->
                            RegattaCard(r, onOpen = { onOpen(r) }, onEdit = { editing = r }, onDelete = { toDelete = r })
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        RegattaDialog(
            initial = null,
            pastOfficers = pastOfficers,
            onDismiss = { showAdd = false },
            onConfirm = { name, date, officer -> onAdd(name, date, officer); showAdd = false }
        )
    }
    editing?.let { r ->
        RegattaDialog(
            initial = r,
            pastOfficers = pastOfficers,
            onDismiss = { editing = null },
            onConfirm = { name, date, officer -> onEdit(r, name, date, officer); editing = null }
        )
    }

    toDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Regatta löschen?") },
            text = { Text("\"${r.name}\" wird aus der Liste entfernt.") },
            confirmButton = { TextButton(onClick = { onDelete(r); toDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
}

/** Jahres-Überschrift auf der Startseite, antippen klappt das Jahr ein/aus. */
@Composable
private fun YearHeader(label: String, count: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clickable { onToggle() }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "$count ${if (count == 1) "Regatta" else "Regatten"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(if (open) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Eine Regatta auf der Startseite: Name, Datum, Regattaleitung; Bearbeiten/Löschen im ⋮-Menü. */
@Composable
private fun RegattaCard(r: Regatta, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clickable { onOpen() },
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    formatDateDe(r.date),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (r.raceOfficer.isNotBlank()) {
                    Text(
                        "Regattaleitung: ${r.raceOfficer}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 22.sp) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Bearbeiten") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Löschen") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
fun RegattaDialog(
    initial: Regatta?,
    pastOfficers: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (name: String, date: String, officer: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var date by remember { mutableStateOf(initial?.date ?: LocalDate.now().toString()) }
    var officer by remember { mutableStateOf(initial?.raceOfficer ?: "") }
    val dateValid = runCatching { LocalDate.parse(date.trim()) }.isSuccess

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Neue Regatta" else "Regatta bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    date, { date = it },
                    label = { Text("Datum (JJJJ-MM-TT)") },
                    singleLine = true,
                    isError = !dateValid
                )
                OutlinedTextField(
                    officer, { officer = it },
                    label = { Text("Regattaleitung") },
                    singleLine = true
                )
                val key = officer.trim().lowercase()
                val sugg = pastOfficers.filter { it.lowercase() != key && (key.isEmpty() || it.lowercase().contains(key)) }
                ChipRow(if (key.isEmpty()) "Bisher:" else null, sugg.take(8).map { it to it }) { officer = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && dateValid,
                onClick = { onConfirm(name.trim(), date.trim(), officer.trim().replace(Regex("\\s+"), " ")) }
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

// ---------- Meldeliste ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoatListScreen(
    regatta: Regatta,
    boats: List<Boat>,
    classes: List<BoatClass>,
    history: List<PastBoat>,
    members: List<Member>,
    onBack: () -> Unit,
    onRaces: () -> Unit,
    onStandings: () -> Unit,
    briefingStatus: String?,
    onBriefing: () -> Unit,
    onSave: (Boat) -> Unit,
    onDelete: (Boat) -> Unit,
    onStaggered: (Boolean) -> Unit = {},
    onShare: () -> Unit = {},
    onEarlier: (Boat, Int) -> Unit = { _, _ -> }
) {
    var editing by remember { mutableStateOf<Boat?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Boat?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val staggered = regatta.staggeredStart
    // Vorschau der Einteilung (gilt für Läufe, die noch nicht gestartet sind)
    val plan = de.regatta.timer.Stagger.plan(staggered, false, boats.associate { it.id to it.startEarlier }, "", 1)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("${regatta.name} (${boats.size} Boote)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                actions = {
                    TextButton(onClick = onRaces) { Text("Läufe") }
                    TextButton(onClick = onStandings) { Text("Wertung") }
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("☰", fontSize = 22.sp) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text((if (staggered) "✓ " else "") + "Versetzter Start (Startgruppen)") },
                                onClick = { menuOpen = false; onStaggered(!staggered) }
                            )
                            DropdownMenuItem(
                                text = { Text("Regatta weitergeben (QR-Code / Datei)") },
                                onClick = { menuOpen = false; onShare() }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ Boot melden") }
        }
    ) { padding ->
            LazyColumn(
                Modifier.padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (briefingStatus != null) item {
                    Card(
                        Modifier.fillMaxWidth().clickable { onBriefing() },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Steuerleutebesprechung", style = MaterialTheme.typography.titleMedium)
                                Text(briefingStatus, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text("›", style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
                if (staggered) item {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Versetzter Start", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Bei jedem Boot festlegen, ob es früher startet. Der Start einer Gruppe ist " +
                                    "das 5-Minuten-Signal der nächsten. Gilt für alle Läufe, im Lauf über ☰ änderbar.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (boats.isNotEmpty()) {
                                Text(startGroupSummary(boats, plan), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                if (boats.isEmpty()) {
                    item { Text("Noch keine Boote gemeldet.", Modifier.padding(top = 8.dp)) }
                }
                items(boats, key = { it.id }) { b ->
                    Card(Modifier.fillMaxWidth().clickable { editing = b }) {
                        Row(
                            Modifier.padding(16.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.helmName, style = MaterialTheme.typography.titleMedium)
                                if (b.crewName.isNotBlank()) {
                                    Text("Vorschoter: ${b.crewName}", style = MaterialTheme.typography.bodyMedium)
                                }
                                Text(
                                    "${b.boatType} · YS ${formatYs(b.yardstick)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                val listed = findClass(classes, b.boatType)
                                if (listed != null && listed.yardstick != b.yardstick) {
                                    Text(
                                        "Achtung: Liste ${listed.year} sagt YS ${formatYs(listed.yardstick)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                if (staggered) {
                                    EarlierPicker(
                                        current = b.startEarlier,
                                        maxOption = minOf(de.regatta.timer.Stagger.MAX_EARLIER, plan.count),
                                        onPick = { onEarlier(b, it) }
                                    )
                                }
                            }
                            TextButton(onClick = { toDelete = b }) { Text("Löschen") }
                        }
                    }
                }
            }
    }

    if (showAdd) {
        BoatDialog(
            initial = null,
            classes = classes,
            history = history,
            members = members,
            registeredHelms = boats.map { nameKey(it.helmName) }.toSet(),
            onDismiss = { showAdd = false },
            onConfirm = { helm, crew, type, ys ->
                onSave(Boat(UUID.randomUUID().toString(), regatta.id, helm, crew, type, ys))
                showAdd = false
            }
        )
    }
    editing?.let { b ->
        BoatDialog(
            initial = b,
            classes = classes,
            history = history,
            members = members,
            registeredHelms = boats.filter { it.id != b.id }.map { nameKey(it.helmName) }.toSet(),
            onDismiss = { editing = null },
            onConfirm = { helm, crew, type, ys ->
                onSave(b.copy(helmName = helm, crewName = crew, boatType = type, yardstick = ys))
                editing = null
            }
        )
    }
    toDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Boot entfernen?") },
            text = { Text("${b.helmName} (${b.boatType}) wird aus der Meldeliste entfernt.") },
            confirmButton = { TextButton(onClick = { onDelete(b); toDelete = null }) { Text("Entfernen") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } }
        )
    }
}

/**
 * Meldung erfassen. Vorschläge (alles überschreibbar):
 * - Bootsklasse wählen -> Yardstick aus der Liste des Regattajahres, dazu wer sie schon gesegelt ist
 * - Steuermann tippen -> passende Namen (Mitglieder zuerst); bekannter Steuermann -> seine Boote und Vorschoter
 * - Mitglied wählen -> seine Bootsklasse mit dem Yardstick aus der Liste des Regattajahres
 * Die Meldung speichert Klasse und Yardstick selbst; die Mitgliederliste ändert nie eine Meldung.
 */
@Composable
fun BoatDialog(
    initial: Boat?,
    classes: List<BoatClass>,
    history: List<PastBoat>,
    members: List<Member>,
    registeredHelms: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (helm: String, crew: String, type: String, yardstick: Double) -> Unit
) {
    var helm by remember { mutableStateOf(initial?.helmName ?: "") }
    var crew by remember { mutableStateOf(initial?.crewName ?: "") }
    var type by remember { mutableStateOf(initial?.boatType ?: "") }
    var ys by remember { mutableStateOf(initial?.let { formatYs(it.yardstick) } ?: "") }
    // Zuletzt automatisch eingetragene Yardstick-Zahl; von Hand geändert = nicht mehr überschreiben
    var autoYs by remember { mutableStateOf<String?>(null) }

    val ysValue = ys.replace(',', '.').toDoubleOrNull()
    val valid = helm.isNotBlank() && type.isNotBlank() && ysValue != null && ysValue > 0
    val listed = findClass(classes, type)
    val member = findMember(members, helm)
    val helmKnown = isKnownHelm(history, helm) || member != null

    fun yardstickFor(t: String): Double? = findClass(classes, t)?.yardstick ?: lastYardstick(history, t)

    /** Bootstyp setzen; force = per Vorschlag gewählt (Yardstick immer übernehmen). */
    fun setType(t: String, force: Boolean) {
        type = t
        val v = yardstickFor(t) ?: return
        if (force || ys.isBlank() || ys == autoYs) {
            ys = formatYs(v)
            autoYs = ys
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Boot melden" else "Meldung bearbeiten") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // --- Bootsklasse ---
                OutlinedTextField(
                    type, { setType(it, force = false) },
                    label = { Text("Bootsklasse") },
                    singleLine = true,
                    supportingText = if (type.isNotBlank() && listed == null) {
                        { Text("Nicht in der Bootsliste - Yardstick bitte prüfen") }
                    } else null
                )
                if (listed == null) {
                    ChipRow(null, matchingClasses(classes, type).take(20).map { "${it.name} ${formatYs(it.yardstick)}" to it.name }) {
                        setType(it, force = true)
                    }
                }
                if (helmKnown) {
                    val own = (listOfNotNull(memberBoat(members, helm)) + typesForHelm(history, helm))
                        .distinctBy { nameKey(it) }.filter { nameKey(it) != nameKey(type) }
                    ChipRow("Boote von ${helm.trim()}:", own.take(6).map { it to it }) { setType(it, force = true) }
                }

                // --- Yardstick ---
                OutlinedTextField(
                    ys, { ys = it },
                    label = { Text("Yardstick-Zahl") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = if (listed != null && ysValue != null && ysValue != listed.yardstick) {
                        { Text("Abweichend von der Liste ${listed.year}: ${formatYs(listed.yardstick)}") }
                    } else null
                )

                // --- Steuermann ---
                OutlinedTextField(
                    helm, { helm = it },
                    label = { Text("Steuermann/-frau") },
                    singleLine = true,
                    supportingText = if (nameKey(helm) in registeredHelms) {
                        { Text("Ist in dieser Regatta schon gemeldet") }
                    } else null
                )
                val helmChips = when {
                    helm.isBlank() -> helmsWithoutInput(members, history, type, registeredHelms)
                    !helmKnown -> helmSuggestions(members, history, helm, registeredHelms)
                    else -> emptyList()
                }
                ChipRow(
                    when {
                        helm.isBlank() && type.isNotBlank() -> "Auf ${type.trim()}:"
                        helm.isBlank() -> "Mitglieder mit Boot:"
                        else -> null
                    },
                    helmChips.take(10).map { it to it }
                ) { name ->
                    helm = name
                    if (type.isBlank()) {
                        (memberBoat(members, name) ?: typesForHelm(history, name).firstOrNull())
                            ?.let { setType(it, force = true) }
                    }
                }

                // --- Vorschoter ---
                OutlinedTextField(crew, { crew = it }, label = { Text("Vorschoter (optional)") }, singleLine = true)
                if (crew.isBlank() && helmKnown) {
                    ChipRow("Bisherige Vorschoter:", crewsForHelm(history, helm, type).take(6).map { it to it }) { crew = it }
                } else if (crew.isNotBlank()) {
                    ChipRow(null, crewSuggestions(members, history, crew, helm).take(10).map { it to it }) { crew = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(helm.trim(), crew.trim(), type.trim(), ysValue!!) }
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

/** Waagerecht wischbare Reihe von Vorschlägen (Anzeige to Wert). Leer = nichts anzeigen. */
@Composable
private fun ChipRow(label: String?, items: List<Pair<String, String>>, onPick: (String) -> Unit) {
    if (items.isEmpty()) return
    Column {
        if (label != null) Text(label, style = MaterialTheme.typography.bodySmall)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items.forEach { (text, value) ->
                SuggestionChip(onClick = { onPick(value) }, label = { Text(text) })
            }
        }
    }
}

private fun formatYs(d: Double): String =
    if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
