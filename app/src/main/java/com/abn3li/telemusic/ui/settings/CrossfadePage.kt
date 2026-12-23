package com.abn3li.telemusic.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.abn3li.telemusic.data.settings.CrossfadeSettings
import com.abn3li.telemusic.ui.library.*
import com.abn3li.telemusic.ui.theme.ink
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The Crossfade page: how long two songs overlap, drawn as they'd be heard. */
@Composable
internal fun CrossfadeContent() {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val store = app.settingsStore
    val settings by store.crossfade.collectAsState()
    val resting = bitPerfectResting()
    val on = settings.enabled && !resting
    // Follows the finger; saved once it settles on a length.
    var seconds by remember(settings.seconds) { mutableIntStateOf(settings.seconds) }

    GroupCard {
        GroupRow(title = "Crossfade",
            trailing = { GroupSwitch(on, { enabled -> store.updateCrossfade { it.copy(enabled = enabled) } }, enabled = !resting) })
    }
    Spacer(Modifier.height(16.dp))
    Box {
        Column(Modifier.fillMaxWidth().alpha(if (on) 1f else 0.35f)) {
            GroupCard {
                Text(secondsText(seconds), color = ink, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
                    style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
                OverlapPicture(seconds)
                LengthSlider(seconds, onChange = { seconds = it }, onDone = { store.updateCrossfade { it.copy(seconds = seconds) } })
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                GroupRow(title = "When Skipping", desc = "A short fade on Next and Previous",
                    trailing = { GroupSwitch(settings.onSkip, { skip -> store.updateCrossfade { it.copy(onSkip = skip) } }) })
                GroupDivider()
                GroupRow(title = "Keep Albums Together", desc = "No crossfade between songs of one album",
                    trailing = { GroupSwitch(settings.keepAlbums, { keep -> store.updateCrossfade { it.copy(keepAlbums = keep) } }) })
            }
        }
        if (!on) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
    }
    if (resting) GroupFooter("Off while Bit-Perfect is on. It plays songs unchanged.")
}

private fun secondsText(seconds: Int) = if (seconds == 1) "1 second" else "$seconds seconds"

private const val Bars = 52

/** One song fading out above, the next fading in below. */
@Composable
private fun OverlapPicture(seconds: Int) {
    val quiet = ink
    val accent = AppAccent
    Canvas(Modifier.fillMaxWidth().height(130.dp).padding(horizontal = 12.dp).graphicsLayer()) {
        val overlap = size.width * seconds * 0.042f
        val from = (size.width - overlap) / 2
        drawRoundRect(quiet.copy(alpha = 0.07f), Offset(from, 0f), Size(overlap, size.height), CornerRadius(10.dp.toPx()))
        val width = 3.2.dp.toPx()
        for (i in 0 until Bars) {
            val x = (i + 0.5f) * size.width / Bars
            val part = ((x - from) / overlap).coerceIn(0f, 1f)
            fun bar(color: Color, middle: Float, seed: Float, level: Float) {
                if (level < 0.02f) return
                val half = (10 + 16 * abs(sin(i * 1.7f + seed) * cos(i * 0.6f))).dp.toPx() * level
                drawLine(color.copy(alpha = 0.35f + 0.65f * level), Offset(x, middle - half), Offset(x, middle + half), width, StrokeCap.Round)
            }
            bar(quiet, size.height * 0.27f, 1f, cos(part * PI / 2).toFloat())
            bar(accent, size.height * 0.73f, 4f, sin(part * PI / 2).toFloat())
        }
    }
}

@Composable
private fun LengthSlider(seconds: Int, onChange: (Int) -> Unit, onDone: () -> Unit) {
    val range = CrossfadeSettings.LENGTHS
    val haptics = LocalHapticFeedback.current
    val shown by rememberUpdatedState(seconds)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val quiet = ink
    val accent = AppAccent
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)
                .semantics {
                    contentDescription = "Crossfade length"
                    stateDescription = secondsText(seconds)
                    progressBarRangeInfo = ProgressBarRangeInfo(seconds.toFloat(), range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
                    setProgress { value -> change(value.roundToInt().coerceIn(range)); done(); true }
                }
                .pointerInput(Unit) {
                    val thumb = 12.dp.toPx()
                    fun follow(x: Float) {
                        val part = ((x - thumb) / (size.width - thumb * 2)).coerceIn(0f, 1f)
                        val value = range.first + (part * (range.last - range.first)).roundToInt()
                        if (value != shown) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            change(value)
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        try {
                            follow(down.position.x)
                            while (true) {
                                val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                finger.consume()
                                if (!finger.pressed) break
                                follow(finger.position.x)
                            }
                        } finally {
                            done()
                        }
                    }
                }
        ) {
            val thumb = 12.dp.toPx()
            val y = size.height / 2
            val x = thumb + (size.width - thumb * 2) * (seconds - range.first) / (range.last - range.first)
            val stroke = 5.dp.toPx()
            drawLine(quiet.copy(alpha = 0.15f), Offset(stroke / 2, y), Offset(size.width - stroke / 2, y), stroke, StrokeCap.Round)
            drawLine(accent, Offset(stroke / 2, y), Offset(x, y), stroke, StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.12f), thumb + 1.dp.toPx(), Offset(x, y + 0.5.dp.toPx()))
            drawCircle(Color.White, thumb, Offset(x, y))
        }
    }
}
