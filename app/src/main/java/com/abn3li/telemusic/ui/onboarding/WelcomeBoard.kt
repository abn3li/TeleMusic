package com.abn3li.telemusic.ui.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.GroupCardColor
import com.abn3li.telemusic.ui.theme.SystemBarsState
import com.abn3li.telemusic.ui.theme.TileIcons
import kotlin.math.ceil

private val Gap = 12.dp
private val CardShape = RoundedCornerShape(22.dp)

/** A card of the board: its height, and what it draws. */
private class BoardCard(val height: Dp, val content: @Composable BoxScope.() -> Unit)

private val RisingCards = listOf(
    BoardCard(168.dp) { PictureCard(Scene.Dusk, "Evening Light") },
    BoardCard(112.dp) { LyricsCard() },
    BoardCard(168.dp) { RecordCard() },
    BoardCard(168.dp) { PictureCard(Scene.Night, "Made for You") }
)

private val FallingCards = listOf(
    BoardCard(168.dp) { EqualizerCard() },
    BoardCard(168.dp) { PictureCard(Scene.Desert, "Daily Mix") },
    BoardCard(62.dp) { OfflineCard() },
    BoardCard(206.dp) { PictureCard(Scene.Lake, "Playlists") }
)

/**
 * The first welcome page's background: two columns of what the app does, one gliding up and one
 * down, reaching behind the status bar.
 *
 * The cards are painted once, each set into its own layer, and moving only shifts those layers:
 * nothing is recomposed, measured or repainted per frame. The motion belongs to this composable,
 * so it ends, and the layers are freed, the moment the page is left. It also rests while the app
 * is in the background, and stands still when the phone's animations are off.
 */
@Composable
internal fun WelcomeBoard(modifier: Modifier = Modifier) {
    // The status bar goes see-through over the board, like over an artist's photo.
    DisposableEffect(Unit) {
        SystemBarsState.heroPages++
        onDispose { SystemBarsState.heroPages-- }
    }
    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.getTop(density)
    val motion = rememberInfiniteTransition(label = "board")
    val rising = motion.animateFloat(0f, 1f, infiniteRepeatable(tween(38_000, easing = LinearEasing)), label = "rising")
    val falling = motion.animateFloat(1f, 0f, infiniteRepeatable(tween(46_000, easing = LinearEasing)), label = "falling")
    BoxWithConstraints(
        modifier
            .layout { measurable, constraints ->
                val height = constraints.maxHeight
                val placeable = measurable.measure(constraints.copy(minHeight = height + statusBar, maxHeight = height + statusBar))
                layout(placeable.width, height) { placeable.place(0, -statusBar) }
            }
            .clipToBounds()
            .clearAndSetSemantics {}
    ) {
        val visible = maxHeight
        // The cards are a picture, so their words don't grow with the phone's text size.
        CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
            Row(Modifier.fillMaxSize().padding(horizontal = Gap), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                BoardColumn(RisingCards, rising, visible, Modifier.weight(1f))
                BoardColumn(FallingCards, falling, visible, Modifier.weight(1f))
            }
        }
        // Darker behind the clock, and gone to black where the title begins.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f),
                    0.12f to Color.Transparent,
                    0.7f to Color.Transparent,
                    0.88f to Color.Black.copy(alpha = 0.66f),
                    1f to Color.Black
                )
            )
        )
    }
}

/** [cards] repeated often enough to fill [visible] at any point of the loop. */
@Composable
private fun BoardColumn(cards: List<BoardCard>, progress: State<Float>, visible: Dp, modifier: Modifier) {
    val period = cards.fold(0.dp) { sum, card -> sum + card.height + Gap }
    val copies = 1 + ceil(visible / period).toInt()
    Column(
        modifier
            .wrapContentHeight(Alignment.Top, unbounded = true)
            // Read here, in the layer, so a frame only moves it.
            .graphicsLayer { translationY = -period.toPx() * progress.value }
    ) {
        repeat(copies) {
            Column(Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                cards.forEach { card ->
                    Box(Modifier.fillMaxWidth().height(card.height).clip(CardShape).background(GroupCardColor), content = card.content)
                    Spacer(Modifier.height(Gap))
                }
            }
        }
    }
}

// ---- Cards ----

@Composable
private fun BoxScope.Caption(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 13.dp)
    )
}

@Composable
private fun BoxScope.PictureCard(scene: Scene, caption: String) {
    ScenePicture(scene, Modifier.fillMaxSize())
    Caption(caption)
}

@Composable
private fun BoxScope.LyricsCard() {
    Text(
        buildAnnotatedString {
            append("We drive until ")
            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.45f))) { append("the morning") }
            append("\n")
            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.3f))) { append("Windows open") }
        },
        color = Color.White,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF2B6470), Color(0xFF163641))))
            .wrapContentHeight(Alignment.CenterVertically)
            .padding(horizontal = 16.dp)
    )
}

@Composable
private fun BoxScope.RecordCard() {
    Canvas(Modifier.fillMaxSize().background(Color(0xFF3A1A2B)).padding(10.dp)) {
        val radius = size.minDimension / 2
        drawCircle(Color(0xFF19191B), radius)
        var groove = radius * 0.46f
        while (groove < radius * 0.97f) {
            drawCircle(Color.White.copy(alpha = 0.06f), groove, style = Stroke(1.dp.toPx()))
            groove += 3.dp.toPx()
        }
        val clear = Color.Transparent
        val shine = Color.White.copy(alpha = 0.14f)
        drawCircle(
            Brush.sweepGradient(
                0f to clear, 0.08f to clear, 0.13f to shine, 0.19f to clear,
                0.57f to clear, 0.63f to shine, 0.69f to clear, 1f to clear
            ),
            radius
        )
        val label = radius * 0.4f
        val circle = Path().apply { addOval(Rect(center, label)) }
        clipPath(circle) {
            withTransform({ translate(center.x - label, center.y - label) }) { drawScene(Scene.Ember, label * 2, label * 2) }
        }
        drawCircle(Color.Black, radius * 0.035f)
    }
}

private val EqualizerLevels = intArrayOf(7, 6, 4, 2, 1, 2, 3, 5, 6, 4)
private const val EQUALIZER_ROWS = 9

@Composable
private fun BoxScope.EqualizerCard() {
    Canvas(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 42.dp)) {
        val column = size.width / EqualizerLevels.size
        val row = size.height / EQUALIZER_ROWS
        val lit = minOf(column, row) * 0.36f
        EqualizerLevels.forEachIndexed { x, level ->
            repeat(EQUALIZER_ROWS) { y ->
                val step = EQUALIZER_ROWS - 1 - y
                val on = step <= level
                drawCircle(
                    if (on) AppAccent.copy(alpha = 0.45f + 0.55f * step / (EQUALIZER_ROWS - 1)) else Color.White.copy(alpha = 0.18f),
                    if (on) lit else lit * 0.52f,
                    Offset((x + 0.5f) * column, (y + 0.5f) * row)
                )
            }
        }
    }
    Caption("Equalizer")
}

@Composable
private fun BoxScope.OfflineCard() {
    Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(TileIcons.Download, contentDescription = null, tint = AppAccent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text("Offline", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---- Drawn covers ----

/** A drawn cover: a sky, a light in it, and three hills in front. Sizes are on a 100-unit square. */
internal enum class Scene(
    val skyTop: Color,
    val skyBottom: Color,
    val light: Color,
    val lightX: Float,
    val lightY: Float,
    val lightRadius: Float,
    val hills: List<Color>
) {
    Dusk(Color(0xFFF0A17A), Color(0xFF7A3B6A), Color(0xFFFFE7C4), 70f, 34f, 11f, listOf(Color(0xFF5C2B55), Color(0xFF3C1D42), Color(0xFF20102B))),
    Desert(Color(0xFFF6C667), Color(0xFFD9603B), Color(0xFFFFF3D6), 50f, 48f, 17f, listOf(Color(0xFFA93F2F), Color(0xFF6E2428), Color(0xFF3B131D))),
    Night(Color(0xFF1A1C3C), Color(0xFF54488C), Color(0xFFE9E2FF), 66f, 28f, 8f, listOf(Color(0xFF383070), Color(0xFF231F4C), Color(0xFF12112B))),
    Lake(Color(0xFFB9D6D8), Color(0xFF6F9FB0), Color.White, 38f, 36f, 10f, listOf(Color(0xFF4B7F92), Color(0xFF2F5B70), Color(0xFF1A3A4C))),
    Ember(Color(0xFF33122A), Color(0xFFC23C5E), Color(0xFFFFD3C2), 50f, 42f, 14f, listOf(Color(0xFF7D2246), Color(0xFF4D1532), Color(0xFF280B1D)))
}

private val HillPaths by lazy {
    listOf(
        "M0 64C14 52 24 50 36 60S62 70 74 56S94 52 100 58V100H0Z",
        "M0 78C18 66 34 70 48 76S80 80 100 68V100H0Z",
        "M0 92C22 80 46 86 62 88S88 88 100 82V100H0Z"
    ).map { PathParser().parsePathString(it).toPath() }
}

@Composable
internal fun ScenePicture(scene: Scene, modifier: Modifier) {
    Canvas(modifier.clipToBounds()) { drawScene(scene, size.width, size.height) }
}

/** Fills [width] x [height], cropping the square's longer side evenly. */
private fun DrawScope.drawScene(scene: Scene, width: Float, height: Float) {
    val side = maxOf(width, height)
    withTransform({
        translate((width - side) / 2, (height - side) / 2)
        scale(side / 100f, side / 100f, Offset.Zero)
    }) {
        val square = Size(100f, 100f)
        drawRect(Brush.verticalGradient(0f to scene.skyTop, 0.8f to scene.skyBottom, startY = 0f, endY = 100f), Offset.Zero, square)
        val at = Offset(scene.lightX, scene.lightY)
        drawCircle(scene.light.copy(alpha = 0.16f), scene.lightRadius * 1.9f, at)
        drawCircle(scene.light, scene.lightRadius, at)
        HillPaths.forEachIndexed { i, hill -> drawPath(hill, scene.hills[i]) }
    }
}
