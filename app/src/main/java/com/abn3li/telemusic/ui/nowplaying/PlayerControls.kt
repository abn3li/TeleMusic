package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.runtime.State
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.tween

import com.abn3li.telemusic.ui.library.CalmSpinner
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Airplay
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

enum class PlayerPage { ARTWORK, LYRICS, QUEUE }

/** Playback runs left to right in every language: the bar fills that way, so its times, the volume
 * and Previous / Next go with it. */
@Composable
internal fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/**
 * Thin, thumbless track that thickens while touched. [value] and the callbacks are fractions in
 * 0..1. A touch jumps to the finger's position and follows it; [onValueChangeFinished] fires
 * once on release.
 */
@Composable
internal fun FlatSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    onInteraction: () -> Unit = {}
) {
    var pressed by remember { mutableStateOf(false) }
    val trackHeight by animateDpAsState(
        targetValue = if (pressed) 11.dp else 7.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "flatSliderHeight"
    )
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOnInteraction by rememberUpdatedState(onInteraction)
    val haptics = LocalHapticFeedback.current

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressed = true
                    latestOnInteraction()
                    latestOnChange((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (change.positionChange() != Offset.Zero) {
                            change.consume()
                            latestOnChange((change.position.x / size.width).coerceIn(0f, 1f))
                        }
                    }
                    pressed = false
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnFinished()
                }
            }
    ) {
        val stroke = trackHeight.toPx()
        val y = size.height / 2f
        val start = stroke / 2f
        val end = size.width - stroke / 2f
        drawLine(Color.White.copy(alpha = 0.22f), Offset(start, y), Offset(end, y), stroke, StrokeCap.Round)
        val fillEnd = start + (end - start) * value.coerceIn(0f, 1f)
        drawLine(
            Color.White.copy(alpha = if (pressed) 0.95f else 0.72f),
            Offset(start, y), Offset(fillEnd, y), stroke, StrokeCap.Round
        )
    }
}

/**
 * Scrubber + elapsed/remaining times. Collects playbackProgress itself so only
 * this block recomposes on the 300ms position tick, not the whole player.
 */
@Composable
internal fun PlayerScrubber(
    viewModel: NowPlayingViewModel,
    active: Boolean,
    onInteraction: () -> Unit,
    qualityStatus: @Composable () -> Unit,
    // The times and the quality line under the bar: Queue and Lyrics have just the bar.
    timesShown: Boolean,
    timesAlpha: () -> Float,
    modifier: Modifier = Modifier
) {
    // The player stays composed while collapsed.
    val progress by viewModel.playbackProgress.collectAsStateWhileActive(active)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val durationMs = progress.durationMs.coerceAtLeast(1L)
    val fraction = if (dragging) dragFraction else progress.currentPositionMs.toFloat() / durationMs
    val shownPositionMs = (fraction * durationMs).toLong()

    Column(modifier.fillMaxWidth()) {
        FlatSlider(
            value = fraction,
            onValueChange = { dragging = true; dragFraction = it },
            onValueChangeFinished = {
                viewModel.seekTo((dragFraction * durationMs).toLong())
                dragging = false
            },
            onInteraction = onInteraction
        )
        // Held, the times grow a little and turn white, each from its own outer edge. Layer
        // changes only, for the moment of the press.
        val held = animateFloatAsState(if (dragging) 1f else 0f,
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), label = "scrubberHeld")
        if (timesShown) {
        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = timesAlpha() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                formatMs(shownPositionMs),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp,
                // Every digit the same width, so the times don't shift sideways as they count.
                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f).heldTime(held, TransformOrigin(0f, 0f))
            )
            qualityStatus()
            Text(
                "-${formatMs((durationMs - shownPositionMs).coerceAtLeast(0))}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp,
                textAlign = TextAlign.End,
                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f).heldTime(held, TransformOrigin(1f, 0f))
            )
        }
        }
    }
}

/** A scrubber time at rest (45% white, 12sp) or held ([held] 1: white, about 14sp). */
private fun Modifier.heldTime(held: State<Float>, origin: TransformOrigin): Modifier = graphicsLayer {
    val h = held.value
    alpha = 0.45f + 0.55f * h
    // Straight onto the letters: faded as a group, each time took a layer of its own every frame.
    compositingStrategy = CompositingStrategy.ModulateAlpha
    val scale = 1f + 0.17f * h
    scaleX = scale
    scaleY = scale
    transformOrigin = origin
}

/** The cover's shrinking into the small header of the Lyrics and Queue pages, and the controls'
 * into their one row: one movement, the same both ways, that never bounces. */
internal val PlayerPageSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 360f)

/** By this much of the way to one row, everything the row has no place for is gone: before a
 * button moving down reaches it. */
private const val EXTRAS_GONE = 0.3f

private enum class ControlPart { SEEK, VOLUME, OUTPUT, PREVIOUS, PLAY, NEXT, LYRICS, QUEUE }

/**
 * The seek bar and every button under it. The cover page has them all, in three rows; Queue and
 * Lyrics keep Lyrics, Previous / Play / Next and Queue in one row, so their lists get the room.
 *
 * The buttons are the same ones on every page: they slide and shrink from one place to the other
 * with the seek bar, and never leave the screen on the way. The new height is taken at once, so
 * the page above is laid out a single time; the way there is layer moves only, all counted from
 * the bottom edge, the one that stays put.
 */
@Composable
internal fun PlayerControls(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    page: PlayerPage,
    visualsActive: Boolean,
    onInteraction: () -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    qualityStatus: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val oneRow = page != PlayerPage.ARTWORK
    // Stops within a fraction of a pixel: the usual cut-off, a hundredth of the way, shows as a
    // small jump of the seek bar.
    val shrink = animateFloatAsState(if (oneRow) 1f else 0f, PlayerPageSpec, visibilityThreshold = 0.0005f,
        label = "controlsShrink")
    val extrasVisible by remember { derivedStateOf { shrink.value < EXTRAS_GONE } }
    val extras = !oneRow || extrasVisible
    val extrasAlpha = remember { { (1f - shrink.value / EXTRAS_GONE).coerceIn(0f, 1f) } }
    // Heights of the parts one row leaves out, kept for the way there after they are gone.
    val timesHeight = remember { intArrayOf(0) }
    val lastRowHeight = remember { intArrayOf(0) }

    LeftToRight { Layout(
        content = {
            PlayerScrubber(
                viewModel = viewModel, active = visualsActive, onInteraction = onInteraction,
                qualityStatus = qualityStatus, timesShown = extras, timesAlpha = extrasAlpha,
                modifier = Modifier.layoutId(ControlPart.SEEK)
            )
            if (extras) {
                VolumeRow(onInteraction, Modifier.layoutId(ControlPart.VOLUME).graphicsLayer { alpha = extrasAlpha() })
                OutputButton(Modifier.layoutId(ControlPart.OUTPUT).graphicsLayer { alpha = extrasAlpha() })
            }
            TransportButton(PlayerIcons.Previous, "Previous", 44.dp, state.hasPrevious, onPrevious,
                modifier = Modifier.layoutId(ControlPart.PREVIOUS))
            TransportButton(
                icon = if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                iconSize = 54.dp,
                enabled = true,
                onClick = onPlayPause,
                animateSwap = true,
                loading = visualsActive && (state.isBuffering || state.loadingSongId != null),
                modifier = Modifier.layoutId(ControlPart.PLAY)
            )
            TransportButton(PlayerIcons.Next, "Next", 44.dp, state.hasNext, onNext,
                modifier = Modifier.layoutId(ControlPart.NEXT))
            BottomRowButton(PlayerIcons.Lyrics, "Lyrics", page == PlayerPage.LYRICS, onLyrics,
                Modifier.layoutId(ControlPart.LYRICS))
            BottomRowButton(PlayerIcons.Queue, "Queue", page == PlayerPage.QUEUE, onQueue,
                Modifier.layoutId(ControlPart.QUEUE))
        },
        modifier = modifier
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        // The cover page's last row: three equal columns, 8 dp in from the sides, under Previous,
        // Play and Next.
        val columnsInset = 8.dp.roundToPx()
        val column = (width - 2 * columnsInset) / 3
        val parts = measurables.associate { part ->
            val id = part.layoutId as ControlPart
            id to part.measure(when (id) {
                ControlPart.SEEK, ControlPart.VOLUME -> Constraints.fixedWidth(width)
                ControlPart.OUTPUT -> Constraints.fixedWidth(column.coerceAtLeast(0))
                else -> Constraints()
            })
        }
        val seek = parts.getValue(ControlPart.SEEK)
        val volume = parts[ControlPart.VOLUME]
        val output = parts[ControlPart.OUTPUT]
        val bar = 26.dp.roundToPx()
        if (output != null) {
            timesHeight[0] = seek.height - bar
            lastRowHeight[0] = maxOf(40.dp.roundToPx(), output.height)
        }

        // Three rows, from the top: the bar, its times, Previous / Play / Next, the volume, the
        // last row.
        val transportTop = bar + timesHeight[0]
        val transportY = transportTop + 44.dp.roundToPx()
        val volumeTop = transportTop + 88.dp.roundToPx()
        val lastRowY = volumeTop + 34.dp.roundToPx() + lastRowHeight[0] / 2
        val fullHeight = volumeTop + 34.dp.roundToPx() + lastRowHeight[0] + 36.dp.roundToPx()
        // One row under the bar.
        val rowY = bar + 36.dp.roundToPx()
        val rowHeight = bar + 82.dp.roundToPx()

        val height = if (oneRow) rowHeight else fullHeight
        val fullTop = height - fullHeight
        val rowTop = height - rowHeight
        layout(width, height) {
            seek.placeWithLayer(0, fullTop) { translationY = (rowTop - fullTop) * shrink.value }
            volume?.place(0, fullTop + volumeTop)
            output?.place((width - output.width) / 2, fullTop + lastRowY - output.height / 2)

            // Centres: on the cover page, then in the one row.
            fun move(part: ControlPart, fullX: Int, fullY: Int, rowX: Int, small: Float) {
                val button = parts.getValue(part)
                val dx = rowX - fullX
                val dy = (rowTop + rowY) - (fullTop + fullY)
                button.placeWithLayer(fullX - button.width / 2, fullTop + fullY - button.height / 2) {
                    val t = shrink.value
                    translationX = dx * t
                    translationY = dy * t
                    val scale = 1f + (small - 1f) * t
                    scaleX = scale
                    scaleY = scale
                }
            }
            val middle = width / 2
            val apart = 105.dp.roundToPx()
            val rowApart = 82.dp.roundToPx()
            move(ControlPart.PREVIOUS, middle - apart, transportY, middle - rowApart, small = 34f / 44f)
            move(ControlPart.PLAY, middle, transportY, middle, small = 42f / 54f)
            move(ControlPart.NEXT, middle + apart, transportY, middle + rowApart, small = 34f / 44f)
            val side = columnsInset + column / 2
            val rowSide = 19.dp.roundToPx()
            move(ControlPart.LYRICS, side, lastRowY, rowSide, small = 1f)
            move(ControlPart.QUEUE, width - side, lastRowY, width - rowSide, small = 1f)
        }
    } }
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    contentDescription: String,
    iconSize: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
    animateSwap: Boolean = false,
    loading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.82f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "transportScale"
    )
    val pressGlow by animateFloatAsState(if (pressed) 0.04f else 0f,
        animationSpec = tween(if (pressed) 60 else 140), label = "transportGlow")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.3f, label = "transportAlpha")

    Box(
        modifier = modifier
            .size(iconSize + 22.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) { drawCircle(Color.White.copy(alpha = pressGlow)) }
        if (animateSwap) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (scaleIn(initialScale = 0.3f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.3f) + fadeOut())
                },
                label = "playPauseSwap"
            ) { glyph ->
                Icon(glyph, contentDescription, tint = Color.White, modifier = Modifier.size(iconSize))
            }
        } else {
            Icon(icon, contentDescription, tint = Color.White, modifier = Modifier.size(iconSize).alpha(alpha))
        }
        if (loading) {
            CalmSpinner(
                color = Color.White.copy(alpha = 0.55f),
                strokeWidth = 2.dp,
                modifier = Modifier.size(iconSize + 16.dp)
            )
        }
    }
}

/** Device music volume, kept in sync with the hardware volume keys. */
@Composable
internal fun VolumeRow(onInteraction: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVolume.toFloat())
    }
    var dragging by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (!dragging && intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_MUSIC) {
                    volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVolume.toFloat()
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(PlayerIcons.VolumeDown, null, tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(20.dp))
        FlatSlider(
            value = volume,
            onValueChange = { fraction ->
                dragging = true
                volume = fraction
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (fraction * maxVolume).roundToInt(), 0)
            },
            onValueChangeFinished = { dragging = false },
            onInteraction = onInteraction,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Icon(PlayerIcons.VolumeUp, null, tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(20.dp))
    }
}

/** Lyrics toggle, audio output picker, queue toggle. */
@Composable
internal fun PlayerBottomRow(
    page: PlayerPage,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier
) = LeftToRight {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BottomRowButton(
            icon = PlayerIcons.Lyrics,
            contentDescription = "Lyrics",
            active = page == PlayerPage.LYRICS,
            onClick = onLyrics,
            modifier = Modifier.weight(1f)
        )
        OutputButton(Modifier.weight(1f))
        BottomRowButton(
            icon = PlayerIcons.Queue,
            contentDescription = "Queue",
            active = page == PlayerPage.QUEUE,
            onClick = onQueue,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Where the sound goes: the phone, or the named headphones. Opens the system's picker. */
@Composable
private fun OutputButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val outputName = rememberExternalOutputName()
    Column(
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) { openSystemOutputSwitcher(context) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            if (outputName != null) PlayerIcons.Headphones else PlayerIcons.Cast,
            contentDescription = "Audio output",
            tint = Color.White.copy(alpha = if (outputName != null) 1f else 0.85f),
            modifier = Modifier.size(26.dp)
        )
        if (outputName != null) {
            Text(
                outputName,
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BottomRowButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    val haptics = LocalHapticFeedback.current
    val pillAlpha by animateFloatAsState(if (active) 0.9f else 0f, label = "bottomRowPill")
    // The glyph turns dark once the pill behind it is light enough, and back: at the tap itself it
    // was white on white, or black on black, for a moment.
    val onPill by remember { derivedStateOf { pillAlpha > 0.45f } }
    val tintAlpha by animateFloatAsState(if (active) 1f else 0.85f, label = "bottomRowTint")
    Box(modifier.height(40.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(38.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clickable(interactionSource = interaction, indication = null) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    Color.White.copy(alpha = pillAlpha),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())
                )
            }
            Icon(
                icon,
                contentDescription,
                tint = if (onPill) Color.Black else Color.White.copy(alpha = tintAlpha),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** Name of a connected headphone/Bluetooth/USB output, or null when playing through the phone. */
@Composable
internal fun rememberExternalOutputName(): String? {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var name by remember { mutableStateOf(currentExternalOutputName(audioManager)) }
    DisposableEffect(audioManager) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                name = currentExternalOutputName(audioManager)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                name = currentExternalOutputName(audioManager)
            }
        }
        audioManager.registerAudioDeviceCallback(callback, null)
        onDispose { audioManager.unregisterAudioDeviceCallback(callback) }
    }
    return name
}

private val externalOutputTypes = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER
)

private fun currentExternalOutputName(audioManager: AudioManager): String? =
    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type in externalOutputTypes }
        ?.let { device -> device.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Headphones" }

/** Opens the system "play media to" output picker, falling back to the volume panel. */
internal fun openSystemOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val shown = runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)
        if (shown) return
    }
    val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
        context.startActivity(Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!opened) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
