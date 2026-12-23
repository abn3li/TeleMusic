package com.abn3li.telemusic.ui.settings

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.settings.EqualizerBands
import com.abn3li.telemusic.data.settings.EqualizerPreset
import com.abn3li.telemusic.data.settings.EqualizerSettings
import com.abn3li.telemusic.ui.library.*
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.theme.ink
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Whether bit-perfect covers the output in use, read again when the mode, the output or a song's way out changes. */
@Composable
internal fun bitPerfectResting(): Boolean {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val output by app.audioOutput.equalizerOutput.collectAsState()
    val mode by app.settingsStore.audioOutput.collectAsState()
    val status by app.audioOutput.status.collectAsState()
    return remember(output, mode, status) { app.audioOutput.bitPerfectInUse() }
}

/** The ways into the equalizer and crossfade on Audio Quality, with what's now in use, and the Volume
 * Normalization switch. */
@Composable
internal fun SoundSettingsGroup(onOpenEqualizer: () -> Unit, onOpenCrossfade: () -> Unit) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val sounds by app.settingsStore.equalizers.collectAsState()
    val output by app.audioOutput.equalizerOutput.collectAsState()
    val crossfade by app.settingsStore.crossfade.collectAsState()
    val normalization by app.settingsStore.volumeNormalization.collectAsState()
    val resting = bitPerfectResting()
    val sound = sounds[output.key]
    GroupHeader("Sound")
    GroupCard {
        GroupRow(title = "Equalizer",
            icon = { GroupIcon(SmallIcons.Sliders, AppAccent) },
            onClick = onOpenEqualizer,
            trailing = { GroupValue(if (sound?.enabled == true && !resting) sound.label else "Off") })
        GroupDivider(start = 57.dp)
        GroupRow(title = "Crossfade",
            icon = { GroupIcon(SmallIcons.Crossfade, Color(0xFF5E5CE6)) },
            onClick = onOpenCrossfade,
            trailing = { GroupValue(if (crossfade.enabled && !resting) "${crossfade.seconds} s" else "Off") })
        GroupDivider(start = 57.dp)
        GroupRow(title = "Volume Normalization", desc = "Similar volume for every song",
            icon = { GroupIcon(SmallIcons.EvenVolume, Color(0xFFFF9F0A)) },
            trailing = { GroupSwitch(normalization && !resting, app.settingsStore::setVolumeNormalization, enabled = !resting) })
    }
}

/** The Equalizer page: ready-made sounds and ten columns of lights, drawn with one sweep of the finger. */
@Composable
internal fun EqualizerContent() {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val store = app.settingsStore
    val sounds by store.equalizers.collectAsState()
    val output by app.audioOutput.equalizerOutput.collectAsState()
    val resting = bitPerfectResting()
    val sound = sounds[output.key] ?: EqualizerSettings()
    val on = sound.enabled && !resting
    fun pick(preset: EqualizerPreset?) = store.updateEqualizer(output.key) { it.copy(preset = preset) }

    GroupCard {
        GroupRow(title = "Equalizer", desc = "For ${output.name}",
            trailing = { GroupSwitch(on, { enabled -> store.updateEqualizer(output.key) { it.copy(enabled = enabled) } }, enabled = !resting) })
    }
    Box {
        Column(Modifier.fillMaxWidth().alpha(if (on) 1f else 0.35f)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.5.dp).padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EqualizerPreset.entries.forEach { preset ->
                    FilterChip(preset.label, null, selected = sound.preset == preset) { pick(preset) }
                }
                if (sound.custom != null) FilterChip("Custom", null, selected = sound.preset == null) { pick(null) }
            }
            GroupCard {
                // Another output has its own sound: the columns start over with it.
                val outputKey = output.key
                key(outputKey) {
                    BandLights(sound.gains, onChange = { gains, done ->
                        store.updateEqualizer(outputKey, save = done) { it.copy(preset = null, custom = gains) }
                    })
                }
            }
            Spacer(Modifier.height(16.dp))
            GroupCard { GroupRow(title = "Reset", onClick = { pick(EqualizerPreset.FLAT) }) }
        }
        // While it's off nothing under the switch answers; the page still scrolls.
        if (!on) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
    }
    GroupFooter(if (resting) "Off while Bit-Perfect is on. It plays songs unchanged." else "Other outputs keep their own sound.")
}

private val Bands = EqualizerBands.frequencies.size
/** Lights above and below the middle one. */
private const val Reach = 8
private val LightGap = 12.25.dp

@Composable
private fun BandLights(gains: List<Float>, onChange: (List<Float>, Boolean) -> Unit) {
    var shown by remember { mutableStateOf(gains) }
    var held by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val change by rememberUpdatedState(onChange)
    val chosen by rememberUpdatedState(gains)
    // A ready-made sound moves the lights to their new places; the finger's own changes are already there.
    LaunchedEffect(gains) {
        if (dragging || shown == gains) return@LaunchedEffect
        val from = shown
        animate(0f, 1f, animationSpec = tween(380, easing = FastOutSlowInEasing)) { part, _ ->
            if (!dragging) shown = List(Bands) { from[it] + (gains[it] - from[it]) * part }
        }
    }
    // Low sounds are always on the left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Text(frequencyName(EqualizerBands.frequencies[held]), color = ink.copy(alpha = 0.5f), fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(decibels(shown[held]), color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        }
        val centre = ink
        val accent = AppAccent
        Box(Modifier.fillMaxWidth().height(222.dp).padding(horizontal = 14.dp)) {
            Canvas(
                Modifier.fillMaxSize().graphicsLayer().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        dragging = true
                        // Touched while the lights are still on their way: they're where they were going.
                        shown = chosen
                        var lastBand = -1
                        var lastGain = 0f
                        fun paint(at: Offset) {
                            val band = (at.x / size.width * Bands).toInt().coerceIn(0, Bands - 1)
                            val raw = (size.height / 2f - at.y) / (LightGap.toPx() * Reach) * EqualizerBands.MAX_DB
                            // Half steps, and the middle is easy to land on.
                            val gain = if (abs(raw) < 0.5f) 0f else ((raw * 2).roundToInt() / 2f).coerceIn(-EqualizerBands.MAX_DB, EqualizerBands.MAX_DB)
                            val from = if (lastBand < 0) band else lastBand
                            // A fast sweep skips columns: the ones in between are filled in on the way.
                            val next = shown.toMutableList()
                            for (i in minOf(from, band)..maxOf(from, band)) {
                                next[i] = if (from == band) gain
                                else ((lastGain + (gain - lastGain) * (i - from) / (band - from)) * 2).roundToInt() / 2f
                            }
                            lastBand = band
                            lastGain = gain
                            held = band
                            if (next != shown) {
                                shown = next
                                change(next, false)
                            }
                        }
                        try {
                            paint(down.position)
                            while (true) {
                                val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!finger.pressed) { finger.consume(); break }
                                paint(finger.position)
                                finger.consume()
                            }
                        } finally {
                            dragging = false
                            change(shown, true)
                        }
                    }
                }
            ) {
                val values = shown
                val gap = LightGap.toPx()
                for (band in 0 until Bands) {
                    val x = (band + 0.5f) * size.width / Bands
                    val height = values[band] / EqualizerBands.MAX_DB * Reach
                    for (step in -Reach..Reach) {
                        val lit = when {
                            step == 0 -> 1f
                            step > 0 -> (height - step + 1).coerceIn(0f, 1f)
                            else -> (step + 1 - height).coerceIn(0f, 1f)
                        }
                        drawCircle(
                            color = if (step == 0) centre.copy(alpha = 0.85f) else lerp(centre.copy(alpha = 0.13f), accent, lit),
                            radius = (2f + 2.2f * lit).dp.toPx(),
                            center = Offset(x, size.height / 2 - step * gap)
                        )
                    }
                }
            }
            // The same columns for a screen reader, which sets them one at a time.
            Row(Modifier.fillMaxSize()) {
                repeat(Bands) { band ->
                    Box(Modifier.weight(1f).fillMaxHeight().semantics {
                        contentDescription = frequencyName(EqualizerBands.frequencies[band])
                        stateDescription = decibels(gains[band])
                        progressBarRangeInfo = ProgressBarRangeInfo(gains[band], -EqualizerBands.MAX_DB..EqualizerBands.MAX_DB, 47)
                        setProgress { value ->
                            change(gains.toMutableList().also {
                                it[band] = ((value * 2).roundToInt() / 2f).coerceIn(-EqualizerBands.MAX_DB, EqualizerBands.MAX_DB)
                            }, true)
                            true
                        }
                    })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 14.dp)) {
            EqualizerBands.frequencies.forEachIndexed { band, frequency ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (frequency >= 1000) "${frequency / 1000}k" else "$frequency", fontSize = 11.sp, maxLines = 1, softWrap = false,
                        color = ink.copy(alpha = if (band == held) 1f else 0.45f))
                }
            }
        }
    }
}

private fun frequencyName(frequency: Int) = if (frequency >= 1000) "${frequency / 1000} kHz" else "$frequency Hz"

private fun decibels(gain: Float): String {
    val shown = String.format(Locale.US, "%.1f", abs(gain))
    return (if (shown == "0.0") "" else if (gain > 0) "+" else "\u2212") + shown + " dB"
}
