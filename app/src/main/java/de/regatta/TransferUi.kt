package de.regatta

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.ResultPoint
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import de.regatta.backup.BackupException
import de.regatta.backup.ImportPlan
import de.regatta.backup.QrCollector
import de.regatta.backup.Transfer
import de.regatta.backup.TransferStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------- QR-Code zeichnen ----------

/** QR-Code als Bild (1 Pixel je Modul; beim Anzeigen ohne Weichzeichnen vergrößert). */
fun qrImage(text: String): ImageBitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 2)
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    val w = m.width
    val h = m.height
    val px = IntArray(w * h) { if (m[it % w, it / w]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

// ---------- Weitergeben ----------

/**
 * Weitergeben: lädt die Daten, dann Auswahl "QR-Code" oder "WhatsApp / Mail".
 * Zu groß für QR-Codes: nur der Datei-Weg.
 */
@Composable
fun SendTransferFlow(load: suspend () -> Transfer, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var transfer by remember { mutableStateOf<Transfer?>(null) }
    var parts by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching {
            val t = load()
            parts = TransferStore.qrParts(t)
            transfer = t
        }.onFailure { error = it.message ?: "Fehler" }
    }

    val t = transfer
    val p = parts
    if (showQr && t != null && p != null) {
        QrShowDialog(t.kind.label + ": " + t.title, p, onClose = { showQr = false })
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (t != null) "${t.kind.label} weitergeben" else "Weitergeben") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    t == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp)); Text("Wird vorbereitet …")
                    }
                    else -> {
                        Text(t.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Das andere Handy übernimmt die Daten unter ☰ > Empfangen. Es wird nichts ersetzt: " +
                                "Neues kommt dazu, bei Gleichem gilt der neuere Stand.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (p != null) {
                            Button(onClick = { showQr = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (p.size == 1) "QR-Code zeigen" else "QR-Codes zeigen (${p.size} Stück)")
                            }
                        } else {
                            Text(
                                "Für QR-Codes ist das zu viel. Bitte als Datei schicken.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        OutlinedButton(
                            onClick = { scope.launch { TransferStore.share(ctx, t)?.let { error = it } } },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Als Datei (WhatsApp, Mail …)") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Schließen") } }
    )
}

/** Zeigt die QR-Codes groß, mehrere automatisch im Wechsel (Antippen hält an). */
@Composable
fun QrShowDialog(title: String, parts: List<String>, onClose: () -> Unit) {
    val images = remember(parts) { parts.map { qrImage(it) } }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(parts.size, paused) {
        while (parts.size > 1 && !paused) {
            delay(1200)
            index = (index + 1) % parts.size
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(title, color = Color.Black, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    "Am anderen Handy: ☰ > Empfangen und die Kamera auf den Code halten." +
                        if (parts.size > 1) " Die Codes wechseln von selbst, die Reihenfolge ist egal." else "",
                    color = Color.DarkGray, fontSize = 14.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.weight(1f))
                Image(
                    images[index], contentDescription = "QR-Code ${index + 1}",
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clickable { paused = !paused },
                    filterQuality = FilterQuality.None
                )
                Spacer(Modifier.height(12.dp))
                if (parts.size > 1) {
                    Text(
                        "Code ${index + 1} von ${parts.size}" + if (paused) " (angehalten)" else "",
                        color = Color.Black, fontSize = 20.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = { paused = true; index = (index + parts.size - 1) % parts.size }) { Text("◀") }
                        TextButton(onClick = { paused = !paused }) { Text(if (paused) "Weiter" else "Anhalten") }
                        TextButton(onClick = { paused = true; index = (index + 1) % parts.size }) { Text("▶") }
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Fertig") }
            }
        }
    }
}

// ---------- Empfangen ----------

/**
 * Empfangen: QR-Codes scannen (Teile in beliebiger Reihenfolge) oder eine Datei wählen.
 * Danach Rückfrage mit Zusammenfassung, dann übernehmen.
 */
@Composable
fun ReceiveTransferFlow(onClose: () -> Unit, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    fun prepare(load: suspend () -> Transfer) {
        busy = true; error = null
        scope.launch {
            runCatching {
                val t = load()
                title = "${t.kind.label}: ${t.title}"
                plan = TransferStore.plan(ctx, t)
            }.onFailure { error = (it as? BackupException)?.message ?: "Fehler: ${it.message}" }
            busy = false
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) prepare { TransferStore.readFile(ctx, uri) }
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanning = true else error = "Ohne Kamera geht nur der Weg über eine Datei."
    }

    val p = plan
    when {
        p != null -> ImportDialog(title, p, onCancel = onClose, onApply = { withChanges ->
            busy = true
            scope.launch {
                runCatching { TransferStore.apply(ctx, p, withChanges) }
                    .onSuccess { onDone("$title übernommen.") }
                    .onFailure { error = "Übernehmen fehlgeschlagen: ${it.message}"; plan = null; busy = false }
            }
        }, busy = busy)
        scanning -> QrScanDialog(
            onClose = { scanning = false },
            onComplete = { bytes -> scanning = false; prepare { TransferStore.fromQr(bytes) } }
        )
        else -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Empfangen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Regatta, Mitgliederliste oder Bootsliste von einem anderen Handy übernehmen. " +
                            "Es wird nichts ersetzt: Neues kommt dazu, bei Gleichem gilt der neuere Stand.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(
                        enabled = !busy,
                        onClick = {
                            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
                            else askCamera.launch(Manifest.permission.CAMERA)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("QR-Code scannen") }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { pickFile.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Aus Datei übernehmen") }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("Schließen") } }
        )
    }
}

@Composable
private fun ImportDialog(title: String, p: ImportPlan, onCancel: () -> Unit, onApply: (Boolean) -> Unit, busy: Boolean) {
    var withChanges by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text("Übernehmen?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(p.text)
                if (p.optionalChanges > 0) {
                    Row(Modifier.clickable { withChanges = !withChanges }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = withChanges, onCheckedChange = { withChanges = it })
                        Text(
                            if (p is ImportPlan.ClassPlan) "Abweichende Yardstick-Zahlen auch übernehmen (Meldungen bleiben unverändert)"
                            else "Abweichende Bootsklassen auch übernehmen"
                        )
                    }
                }
                if (!p.nothingToDo) {
                    Text(
                        "Rückgängig geht danach unter ☰ > Einstellungen & Datensicherung.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (!p.nothingToDo || (p.optionalChanges > 0 && withChanges)) {
                TextButton(enabled = !busy, onClick = { onApply(withChanges) }) { Text("Übernehmen") }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onCancel) { Text(if (p.nothingToDo) "Schließen" else "Abbrechen") } }
    )
}

/** Kamera-Ansicht: sammelt QR-Teile, bis die Weitergabe vollständig ist. */
@Composable
private fun QrScanDialog(onClose: () -> Unit, onComplete: (ByteArray) -> Unit) {
    val collector = remember { QrCollector() }
    var status by remember { mutableStateOf<QrCollector.State>(QrCollector.Waiting) }
    var done by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    var barcodeView by remember { mutableStateOf<BarcodeView?>(null) }

    DisposableEffect(lifecycle, barcodeView) {
        val v = barcodeView
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> v?.resume()
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> v?.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); v?.pause() }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = { c ->
                            BarcodeView(c).apply {
                                decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
                                decodeContinuous(object : BarcodeCallback {
                                    override fun barcodeResult(result: BarcodeResult) {
                                        if (done) return
                                        val s = collector.add(result.text ?: return)
                                        status = s
                                        if (s is QrCollector.Complete) {
                                            done = true
                                            pause()
                                            onComplete(s.bytes)
                                        }
                                    }

                                    override fun possibleResultPoints(resultPoints: MutableList<ResultPoint>?) = Unit
                                })
                                resume()
                                barcodeView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(
                    Modifier.fillMaxWidth().background(Color.Black).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (val s = status) {
                        QrCollector.Waiting -> Text("Kamera auf den QR-Code des anderen Handys halten.", color = Color.White, textAlign = TextAlign.Center)
                        is QrCollector.Progress -> {
                            Text("${s.have} von ${s.total} Codes erhalten", color = Color.White, fontSize = 22.sp)
                            LinearProgressIndicator(progress = { s.have.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                            Text("Einfach draufhalten, die Codes wechseln von selbst.", color = Color.LightGray, fontSize = 14.sp)
                        }
                        is QrCollector.Complete -> Text("Vollständig.", color = Color.White, fontSize = 22.sp)
                        is QrCollector.Invalid -> Text(s.message, color = Color(0xFFFFCC80), textAlign = TextAlign.Center)
                    }
                    OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Abbrechen", color = Color.White) }
                }
            }
        }
    }
}
