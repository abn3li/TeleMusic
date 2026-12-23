package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.atan2
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.abn3li.telemusic.data.browse.fullSizeArtwork
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.ui.library.CalmSpinner
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.library.StarMark

// 33⅓ turns a minute.
private const val SPIN_DEG_PER_SEC = 200f
// How fast the platter reaches full speed or comes to rest (per second).
private const val SPIN_EASE = 3.2f

/**
 * The Vinyl player style's cover page: the song on a record that turns while it plays, a tonearm that sets
 * down on play and lifts on pause, the controls in a column on the right.
 *
 * The record is drawn once and only its layer turns, so a playing frame redraws nothing. The
 * turning stops whenever the song is paused or the player isn't on screen.
 */
@Composable
internal fun VinylPlayerPage(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    active: Boolean,
    overflowOpen: Boolean,
    coveredBySheet: Boolean,
    dismissDrag: Modifier,
    onInteraction: () -> Unit,
    onOpenOverflow: () -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    qualityStatus: @Composable () -> Unit,
    modifier: Modifier = Modifier
) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current
    val song = state.song
    val widthPx = with(density) { maxWidth.toPx() }
    val radiusPx = widthPx * 0.62f
    val center = Offset(widthPx * 0.22f, widthPx * 0.64f)
    val pivot = Offset(widthPx - with(density) { 46.dp.toPx() }, with(density) { 26.dp.toPx() })
    val armLength = widthPx * 0.62f
    // The arm hangs straight down at rest, by the record's edge. Playing, the needle sits on the
    // outer grooves at the song's start and travels in to the label by its end, like a record.
    fun armAngleAt(distance: Float): Float {
        var angle = 0f
        while (angle < 70f) {
            val rad = Math.toRadians(angle.toDouble())
            val tip = Offset(pivot.x - armLength * sin(rad).toFloat(), pivot.y + armLength * cos(rad).toFloat())
            if (hypot(tip.x - center.x, tip.y - center.y) <= distance) break
            angle += 0.25f
        }
        return angle
    }
    val armStart = remember(widthPx) { armAngleAt(radiusPx * 0.95f) }
    val armEnd = remember(widthPx) { armAngleAt(radiusPx * 0.45f) }

    val progress = viewModel.playbackProgress.collectAsStateWhileActive(active)
    // Where a turn of the record has moved the song to, while a finger turns it (-1 otherwise).
    val scrubMs = remember { mutableLongStateOf(-1L) }
    val scrubbing by remember { derivedStateOf { scrubMs.longValue >= 0 } }
    val songId = rememberUpdatedState(state.song?.telegramMessageId)

    // Spins up and winds down instead of starting and stopping dead. The frame loop runs only
    // while the record turns or is still coming to rest; a finger turning it stops the motor.
    val spinning = state.isPlaying && active && !scrubbing
    val angle = remember { mutableFloatStateOf(0f) }
    val speed = remember { floatArrayOf(0f) }
    LaunchedEffect(spinning) {
        if (!spinning && speed[0] == 0f) return@LaunchedEffect
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (last != 0L) {
                val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                val target = if (spinning) 1f else 0f
                speed[0] += (target - speed[0]) * (dt * SPIN_EASE).coerceAtMost(1f)
                if (!spinning && speed[0] < 0.004f) { speed[0] = 0f; break }
                angle.floatValue = (angle.floatValue + speed[0] * SPIN_DEG_PER_SEC * dt) % 360f
            }
            last = now
        }
    }
    // Followed outside composition, so the needle's slow travel never recomposes the page.
    val playing by rememberUpdatedState(state.isPlaying)
    val armAngle = remember { Animatable(0f) }
    LaunchedEffect(armStart, armEnd) {
        snapshotFlow {
            val held = scrubMs.longValue
            val p = progress.value
            if (!playing && held < 0) 0f to false
            else {
                val position = if (held >= 0) held else p.currentPositionMs
                val fraction = (position.toFloat() / p.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                (armStart + (armEnd - armStart) * fraction) to (held >= 0)
            }
        }.collectLatest { (target, held) ->
            armAngle.animateTo(target, spring(dampingRatio = 0.85f,
                stiffness = if (held) Spring.StiffnessMedium else Spring.StiffnessVeryLow))
        }
    }
    val haptics = LocalHapticFeedback.current

    // The record: a soft shadow, then the grooves and the cover as its label, turning as one.
    val diameter = (radiusPx * 2).toInt()
    val recordSpot = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(Constraints.fixed(diameter, diameter))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place((center.x - radiusPx).toInt(), (center.y - radiusPx).toInt())
        }
    }
    // While the page fades with the player's movement the record is see-through, and the shadow
    // shows under all of it.
    val transition = LocalPlayerTransition.current
    val solid by remember(transition) { derivedStateOf { transition == null || transition.content() >= 1f } }
    Box(Modifier.fillMaxSize().then(dismissDrag)) {
        Canvas(recordSpot.drawWithCache {
            val drop = 18.dp.toPx()
            val middle = Offset(size.width / 2f, size.height / 2f + drop)
            val outer = size.minDimension / 2f * 1.1f
            val shadow = Brush.radialGradient(
                0.84f to Color.Black.copy(alpha = 0.75f), 1f to Color.Transparent, center = middle, radius = outer
            )
            // Under a solid record only the shadow's rim can be seen, and only the rim is painted:
            // the whole circle was most of the screen, on every frame the record turned.
            val inner = size.minDimension / 2f - drop - 2.dp.toPx()
            onDrawBehind {
                if (solid) drawCircle(shadow, (outer + inner) / 2f, middle, style = Stroke(outer - inner))
                else drawCircle(shadow, outer, middle)
            }
        }) {}
        Box(
            // Drawn once into its own picture; each frame only turns that picture.
            recordSpot.graphicsLayer {
                rotationZ = angle.floatValue
                compositingStrategy = CompositingStrategy.Offscreen
            },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize().drawWithCache {
                val r = size.minDimension / 2f
                val groove = 1.dp.toPx()
                val step = 2.6.dp.toPx()
                // Round grooves look the same at any angle, so the black never seemed to turn. Two
                // broad, soft patches of light (slow enough not to flicker), a little dust and two
                // faint scratches show it moving.
                val wear = Brush.sweepGradient(
                    0f to Color.Transparent, 0.16f to Color.White.copy(alpha = 0.035f), 0.32f to Color.Transparent,
                    0.5f to Color.Transparent, 0.66f to Color.White.copy(alpha = 0.03f), 0.82f to Color.Transparent,
                    1f to Color.Transparent
                )
                val dustRandom = kotlin.random.Random(7)
                val dust = List(26) {
                    val a = dustRandom.nextFloat() * 2f * Math.PI.toFloat()
                    val d = r * (0.45f + dustRandom.nextFloat() * 0.5f)
                    Triple(Offset(center.x + cos(a) * d, center.y + sin(a) * d),
                        (0.3f + dustRandom.nextFloat() * 0.7f).dp.toPx(), 0.08f + dustRandom.nextFloat() * 0.17f)
                }
                onDrawBehind {
                    drawCircle(Color(0xFF0E0E10), r)
                    var ring = r * 0.43f
                    var i = 0
                    while (ring < r * 0.975f) {
                        drawCircle(Color.White.copy(alpha = if (i % 2 == 0) 0.03f else 0.015f), ring, style = Stroke(groove))
                        ring += step
                        i++
                    }
                    drawCircle(wear, r * 0.7025f, style = Stroke(r * 0.545f))
                    for ((at, size, alpha) in dust) drawCircle(Color.White.copy(alpha = alpha), size, at)
                    for ((radius, start, sweep) in listOf(Triple(0.71f, 23f, 40f), Triple(0.86f, 206f, 26f))) {
                        drawArc(Color.White.copy(alpha = 0.09f), start, sweep, useCenter = false,
                            topLeft = Offset(center.x - r * radius, center.y - r * radius), size = Size(r * radius * 2, r * radius * 2),
                            style = Stroke(groove * 0.7f))
                    }
                    // Gaps between tracks.
                    for (gap in floatArrayOf(0.55f, 0.67f, 0.8f, 0.9f)) {
                        drawCircle(Color.Black.copy(alpha = 0.7f), r * gap, style = Stroke(groove * 2.2f))
                    }
                    // A raised edge: a dark lip inside a thin lit rim.
                    drawCircle(Color.Black.copy(alpha = 0.4f), r * 0.968f, style = Stroke(groove * 3f))
                    drawCircle(Color.White.copy(alpha = 0.13f), r * 0.99f, style = Stroke(groove * 1.5f))
                    // The cover sits in the record: a black ring with a faint light edge round it.
                    drawCircle(Color.White.copy(alpha = 0.06f), r * 0.4f + groove * 3.5f, style = Stroke(groove))
                    drawCircle(Color.Black, r * 0.4f + groove, style = Stroke(groove * 2.5f))
                }
            }) {}
            VinylLabel(
                artwork = song?.displayArtwork,
                modifier = Modifier.size(with(density) { (radiusPx * 0.8f).toDp() })
            )
        }
        // Light on the vinyl stays where it is while the record turns under it.
        Canvas(recordSpot.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
            val r = size.minDimension / 2f
            val sheen = Brush.sweepGradient(
                0f to Color.Transparent, 0.09f to Color.White.copy(alpha = 0.11f), 0.15f to Color.White.copy(alpha = 0.02f),
                0.2f to Color.Transparent,
                0.5f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.08f), 0.63f to Color.White.copy(alpha = 0.015f),
                0.68f to Color.Transparent,
                1f to Color.Transparent
            )
            onDrawBehind {
                // On the grooves only, not over the cover.
                rotate(-30f) { drawCircle(sheen, r * 0.705f, style = Stroke(r * 0.52f)) }
                // The silver spindle through the middle.
                drawCircle(Color.Black.copy(alpha = 0.5f), 8.dp.toPx())
                drawCircle(
                    Brush.radialGradient(listOf(Color.White, Color(0xFFBBBBBB), Color(0xFF666666)),
                        center = center - Offset(1.5.dp.toPx(), 1.5.dp.toPx()), radius = 5.dp.toPx()),
                    5.dp.toPx()
                )
            }
        }) {}
        // Turning the record with a finger moves through the song: clockwise forward, back the
        // other way. A touch off the record is left to the drag that closes the player.
        Box(recordSpot.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val middle = Offset(size.width / 2f, size.height / 2f)
                if ((down.position - middle).getDistance() > size.width / 2f) return@awaitEachGesture
                val durationMs = progress.value.durationMs
                if (durationMs <= 0L) return@awaitEachGesture
                val slopped = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
                fun angleOf(point: Offset) = Math.toDegrees(atan2((point.y - middle.y).toDouble(), (point.x - middle.x).toDouble())).toFloat()
                // A full turn covers a quarter of the song, at least 20 seconds and at most 90.
                val msPerTurn = (durationMs / 4f).coerceIn(20_000f, 90_000f)
                var position = progress.value.currentPositionMs.toFloat()
                val turnedSong = songId.value
                var lastAngle = angleOf(slopped.position)
                var lastTick = (position / 10_000f).toInt()
                scrubMs.longValue = position.toLong()
                val finished = drag(slopped.id) { change ->
                    val now = angleOf(change.position)
                    var delta = now - lastAngle
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    lastAngle = now
                    angle.floatValue = (angle.floatValue + delta) % 360f
                    position = (position + delta / 360f * msPerTurn).coerceIn(0f, durationMs.toFloat())
                    scrubMs.longValue = position.toLong()
                    val tick = (position / 10_000f).toInt()
                    if (tick != lastTick) {
                        lastTick = tick
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    change.consume()
                }
                // A song that ended mid-turn keeps playing the next one from its start.
                if (finished && songId.value == turnedSong) {
                    viewModel.seekTo(position.toLong())
                    onInteraction()
                }
                scrubMs.longValue = -1L
            }
        })
        Tonearm(
            pivot = pivot,
            length = armLength,
            angle = { armAngle.value },
            modifier = Modifier.fillMaxSize()
        )
    }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.fillMaxWidth().padding(start = 26.dp, end = 18.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f).padding(end = 18.dp)) {
                Text(
                    text = song?.title ?: "Not Playing",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 26.sp
                )
                ArtistNameButton(song?.artist.orEmpty(), song?.album, 17.sp, onOpenArtist, onOpenAlbum)
                state.errorMessage?.let { error ->
                    Text(error, color = Color(0xFFFF8A80), fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                }
                if (state.lyricLines.isNotEmpty()) {
                    CurrentLyricLine(
                        lines = state.lyricLines,
                        viewModel = viewModel,
                        active = active && !coveredBySheet,
                        isPlaying = state.isPlaying,
                        onClick = onLyrics,
                        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().height(26.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                VinylTimes(progress = progress, scrubMs = scrubMs, qualityStatus = qualityStatus)
            }
            VinylControls(state = state, viewModel = viewModel, active = active, overflowOpen = overflowOpen,
                onInteraction = onInteraction, onOpenOverflow = onOpenOverflow)
        }
        Spacer(Modifier.height(18.dp))
        PlayerBottomRow(
            page = PlayerPage.ARTWORK,
            onLyrics = onLyrics,
            onQueue = onQueue,
            modifier = Modifier.padding(horizontal = 34.dp)
        )
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun VinylLabel(artwork: String?, modifier: Modifier) {
    val context = LocalContext.current
    val full = remember(artwork) { fullSizeArtwork(artwork) }
    val request = remember(full, context) {
        ImageRequest.Builder(context).data(full).crossfade(300).memoryCacheKey(full).diskCacheKey(full).build()
    }
    Box(modifier.clip(CircleShape).background(Color(0xFF2A2A2E)), contentAlignment = Alignment.Center) {
        Icon(TileIcons.Note, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.fillMaxSize(0.35f))
        if (!artwork.isNullOrEmpty()) {
            AsyncImage(model = request, contentDescription = "Album artwork", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        }
        Canvas(Modifier.fillMaxSize()) {
            // A soft shade in from the edge, so the cover reads as printed on the record.
            drawCircle(Brush.radialGradient(0.78f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)))
        }
    }
}

/** The arm, drawn once; setting it down or lifting it only turns its layer about the pivot. */
@Composable
private fun Tonearm(pivot: Offset, length: Float, angle: () -> Float, modifier: Modifier) {
    Canvas(
        modifier.graphicsLayer {
            rotationZ = angle()
            transformOrigin = TransformOrigin(pivot.x / size.width, pivot.y / size.height)
        }
    ) {
        val rod = 4.dp.toPx()
        val tip = Offset(pivot.x, pivot.y + length)
        val shadow = Offset(5.dp.toPx(), 8.dp.toPx())
        // The rod bends at its end so the head meets the record at an angle; the needle stays at tip.
        val bend = 22f
        val elbowLen = 18.dp.toPx()
        val bendRad = Math.toRadians(bend.toDouble())
        val elbow = Offset(tip.x - elbowLen * sin(bendRad).toFloat(), tip.y - elbowLen * cos(bendRad).toFloat())
        val metal = Brush.horizontalGradient(listOf(Color(0xFF7C7C7C), Color(0xFFFAFAFA), Color(0xFFA5A5A5)),
            startX = pivot.x - rod, endX = pivot.x + rod)
        // Its shadow falls on the record.
        drawLine(Color.Black.copy(alpha = 0.35f), pivot + shadow, elbow + shadow, rod * 1.4f, StrokeCap.Round)
        drawLine(Color.Black.copy(alpha = 0.35f), elbow + shadow, tip + shadow, rod * 1.4f, StrokeCap.Round)
        // Counterweight behind the pivot.
        val weight = Size(16.dp.toPx(), 24.dp.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(pivot.x - weight.width / 2, pivot.y - weight.height) + shadow, weight,
            CornerRadius(5.dp.toPx()))
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color(0xFF6D6D6D), Color(0xFFDCDCDC), Color(0xFF7D7D7D)),
                startX = pivot.x - weight.width / 2, endX = pivot.x + weight.width / 2),
            Offset(pivot.x - weight.width / 2, pivot.y - weight.height), weight, CornerRadius(5.dp.toPx())
        )
        drawLine(metal, pivot, elbow, rod, StrokeCap.Round)
        drawLine(metal, elbow, tip, rod, StrokeCap.Round)
        // Headshell, turned with the bend, with a small finger lift.
        val head = Size(15.dp.toPx(), 28.dp.toPx())
        rotate(-bend, tip) {
            drawRoundRect(Color.Black.copy(alpha = 0.4f), Offset(tip.x - head.width / 2, tip.y - 6.dp.toPx()) + shadow, head,
                CornerRadius(4.dp.toPx()))
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color(0xFF1E1E20), Color(0xFF3A3A3D)),
                    startX = tip.x - head.width / 2, endX = tip.x + head.width / 2),
                Offset(tip.x - head.width / 2, tip.y - 6.dp.toPx()), head, CornerRadius(4.dp.toPx())
            )
            drawLine(Color(0xFFCFCFCF), Offset(tip.x + head.width / 2 - 1.dp.toPx(), tip.y + 2.dp.toPx()),
                Offset(tip.x + head.width / 2 + 8.dp.toPx(), tip.y + 2.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
        }
        // Pivot.
        val base = 19.dp.toPx()
        drawCircle(Color.Black.copy(alpha = 0.35f), base, pivot + shadow)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFEDEDED), Color(0xFF7C7C80)), center = pivot - Offset(5.dp.toPx(), 5.dp.toPx()),
            radius = base * 1.4f), base, pivot)
        drawCircle(Color(0xFF636366), 5.dp.toPx(), pivot)
    }
}

@Composable
private fun VinylControls(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    active: Boolean,
    overflowOpen: Boolean,
    onInteraction: () -> Unit,
    onOpenOverflow: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VinylButton(PlayerIcons.More, "More options", 42.dp, 20.dp, inverted = overflowOpen) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onOpenOverflow()
        }
        val favorite = state.song?.isFavorite == true
        VinylButton(if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star,
            if (favorite) "Remove from favorites" else "Add to favorites", 42.dp, 20.dp,
            star = favorite to state.song?.telegramMessageId) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.toggleFavorite()
        }
        VinylButton(PlayerIcons.Previous, "Previous", 50.dp, 24.dp, enabled = state.hasPrevious) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onInteraction(); viewModel.previousSong()
        }
        val loading = active && (state.isBuffering || state.loadingSongId != null)
        Box(contentAlignment = Alignment.Center) {
            VinylButton(if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                if (state.isPlaying) "Pause" else "Play", 60.dp, 28.dp, filled = true) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onInteraction(); viewModel.togglePlayPause()
            }
            if (loading) CalmSpinner(color = Color.White.copy(alpha = 0.6f), strokeWidth = 2.dp, modifier = Modifier.size(68.dp))
        }
        VinylButton(PlayerIcons.Next, "Next", 50.dp, 24.dp, enabled = state.hasNext) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onInteraction(); viewModel.nextSong()
        }
    }
}

@Composable
private fun VinylButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    filled: Boolean = false,
    inverted: Boolean = false,
    enabled: Boolean = true,
    // The favorite button: whether it's on, and for which song.
    star: Pair<Boolean, Long?>? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    val light = filled || inverted
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.35f }
            .clip(CircleShape)
            .background(if (light) Color.White.copy(alpha = 0.94f) else Color.White.copy(alpha = 0.14f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val tint = if (light) Color.Black else Color.White
        if (star != null) StarMark(star.first, star.second, contentDescription, tint, iconSize)
        else Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Elapsed and remaining time with the quality button between them; white while the record is turned by hand. */
@Composable
private fun VinylTimes(
    progress: State<PlaybackProgress>,
    scrubMs: State<Long>,
    qualityStatus: @Composable () -> Unit
) = LeftToRight {
    val held = scrubMs.value
    val p = progress.value
    val durationMs = p.durationMs.coerceAtLeast(1L)
    val shown = (if (held >= 0) held else p.currentPositionMs).coerceIn(0L, durationMs)
    val tint = Color.White.copy(alpha = if (held >= 0) 1f else 0.5f)
    val style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(formatMs(shown), color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp,
            style = style, modifier = Modifier.weight(1f))
        qualityStatus()
        Text("-${formatMs(durationMs - shown)}", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp, textAlign = TextAlign.End, style = style, modifier = Modifier.weight(1f))
    }
}

