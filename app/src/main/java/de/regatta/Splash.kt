package de.regatta

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.regatta.export.PdfOrientation
import kotlinx.coroutines.delay

/** Einfache App-Einstellungen (nicht Teil der Datenbank). */
object AppPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun showSplash(ctx: Context): Boolean = prefs(ctx).getBoolean("showSplash", true)

    fun setShowSplash(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("showSplash", value).apply()
    }

    /** PDF-Ausrichtung: automatisch, immer hoch oder immer quer. */
    fun pdfOrientation(ctx: Context): PdfOrientation = PdfOrientation.parse(prefs(ctx).getString("pdfOrientation", null))

    fun setPdfOrientation(ctx: Context, value: PdfOrientation) {
        prefs(ctx).edit().putString("pdfOrientation", value.name).apply()
    }

    /**
     * Hauptschalter Steuerleutebesprechung (Standard: an). Aus = keine Karte in der Meldeliste,
     * keine Erinnerung vor dem Start, nichts im Export. Gespeicherte Daten bleiben erhalten.
     */
    fun briefingEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("briefingEnabled", true)

    fun setBriefingEnabled(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("briefingEnabled", value).apply()
    }

    /** Wirksam: Besprechung im Ergebnis-PDF/Excel (nur wenn der Hauptschalter an ist). */
    fun briefingInPdf(ctx: Context): Boolean = briefingEnabled(ctx) && briefingInPdfSetting(ctx)

    /** Gespeicherte Einstellung "im PDF ausgeben" (Standard: ja), unabhängig vom Hauptschalter. */
    fun briefingInPdfSetting(ctx: Context): Boolean = prefs(ctx).getBoolean("briefingInPdf", true)

    fun setBriefingInPdf(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("briefingInPdf", value).apply()
    }

    /** Beim Start (höchstens einmal am Tag) nach einer neuen Version suchen (Standard: ja). */
    fun updateCheck(ctx: Context): Boolean = prefs(ctx).getBoolean("updateCheck", true)

    fun setUpdateCheck(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("updateCheck", value).apply()
    }

    fun lastUpdateCheck(ctx: Context): Long = prefs(ctx).getLong("lastUpdateCheck", 0L)

    fun setLastUpdateCheck(ctx: Context, value: Long) {
        prefs(ctx).edit().putLong("lastUpdateCheck", value).apply()
    }

    /** Version, deren Changelog zuletzt gezeigt wurde (null = noch nie). */
    fun lastSeenVersion(ctx: Context): String? = prefs(ctx).getString("lastSeenVersion", null)

    fun setLastSeenVersion(ctx: Context, value: String) {
        prefs(ctx).edit().putString("lastSeenVersion", value).apply()
    }

    /** Wirksam: vor dem ersten Start erinnern (nur wenn der Hauptschalter an ist). */
    fun remindBriefing(ctx: Context): Boolean = briefingEnabled(ctx) && remindBriefingSetting(ctx)

    /** Gespeicherte Einstellung "Erinnerung vor dem Start" (Standard: ja). */
    fun remindBriefingSetting(ctx: Context): Boolean = prefs(ctx).getBoolean("remindBriefing", true)

    fun setRemindBriefing(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("remindBriefing", value).apply()
    }
}

/** App-Symbol wie auf dem Startbildschirm des Handys (Vorder- und Hintergrund, abgerundet). */
@Composable
fun AppIcon(size: Dp, modifier: Modifier = Modifier) {
    // Adaptive Icon: sichtbar ist nur der innere Bereich (72 von 108), darum größer zeichnen
    val full = size * 1.5f
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painterResource(R.mipmap.ic_launcher_background), contentDescription = null,
            modifier = Modifier.requiredSize(full), contentScale = ContentScale.Crop
        )
        Image(
            painterResource(R.mipmap.ic_launcher_foreground), contentDescription = "Vereinsregatta",
            modifier = Modifier.requiredSize(full), contentScale = ContentScale.Crop
        )
    }
}

/** Startbildschirm: App-Symbol für ca. 1,5 Sekunden, Antippen überspringt. */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(400), label = "splash")
    LaunchedEffect(Unit) {
        visible = true
        delay(1600)
        onDone()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.alpha(alpha),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AppIcon(160.dp)
            Spacer(Modifier.height(24.dp))
            Text(
                "Vereinsregatta",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "v$APP_VERSION",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
