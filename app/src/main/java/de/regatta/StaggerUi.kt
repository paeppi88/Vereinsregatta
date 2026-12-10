package de.regatta

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.regatta.data.Boat
import de.regatta.timer.Stagger

/**
 * Knopf mit der Startgruppe einer Meldung ("Hauptstart", "5 min früher" ...); Antippen öffnet die Auswahl.
 * maxOption = höchster wählbarer Wert, allowed = ob ein Wert gerade gewählt werden darf.
 */
@Composable
fun EarlierPicker(
    current: Int,
    maxOption: Int,
    onPick: (Int) -> Unit,
    allowed: (Int) -> Boolean = { true },
    label: (Int) -> String = { Stagger.earlierLabel(it) }
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(label(current) + " ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (0..maxOption).forEach { e ->
                DropdownMenuItem(
                    text = { Text((if (e == current) "✓ " else "") + label(e)) },
                    enabled = allowed(e),
                    onClick = { open = false; if (e != current) onPick(e) }
                )
            }
        }
    }
}

/**
 * Startgruppen eines Laufs. Vor dem Start frei (bis eine Gruppe mehr als bisher),
 * nach dem Start nur innerhalb der Starts, die gegeben wurden.
 */
@Composable
fun RaceStartGroupsDialog(
    boats: List<Boat>,
    plan: Stagger.Plan,
    started: Boolean,
    allowed: (Boat, Int) -> Boolean,
    onPick: (Boat, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val maxOption = if (started) plan.count - 1 else minOf(Stagger.MAX_EARLIER, plan.count)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Startgruppen dieses Laufs") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    if (started) "Der Lauf ist gestartet. Eine schon genommene Zeit wird auf den neuen Start umgerechnet."
                    else "Gilt nur für diesen Lauf. Die Festlegung in der Meldeliste bleibt für die anderen Läufe.",
                    style = MaterialTheme.typography.bodySmall
                )
                boats.forEach { b ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.helmName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${b.boatType} · ${Stagger.startName(plan.indexOf(b.id))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        EarlierPicker(
                            current = plan.earlierOf(b.id),
                            maxOption = maxOption,
                            onPick = { onPick(b, it) },
                            allowed = { allowed(b, it) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fertig") } }
    )
}

/** Kurze Übersicht, z. B. "1. Start: 2 Boote (Kreuzer, Folkeboot) · 2. Start: 9 Boote". */
fun startGroupSummary(boats: List<Boat>, plan: Stagger.Plan): String =
    (0 until plan.count).joinToString("\n") { i ->
        val inGroup = boats.filter { plan.indexOf(it.id) == i }
        val types = inGroup.map { it.boatType }.distinct().take(3).joinToString(", ")
        "${Stagger.startName(i)}: ${inGroup.size} " + (if (inGroup.size == 1) "Boot" else "Boote") +
            if (types.isNotEmpty() && i < plan.count - 1) " ($types)" else ""
    }
