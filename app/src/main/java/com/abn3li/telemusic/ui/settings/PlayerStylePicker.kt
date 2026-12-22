package com.abn3li.telemusic.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.pressScale
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.theme.ink

/** How the player looks, picked from a small picture of each. The pictures don't move. */
@Composable
internal fun PlayerStylePicker(vinyl: Boolean, onPick: (vinyl: Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp).selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
        PlayerStyle("Classic", !vinyl, { onPick(false) }) { classicPlayer() }
        PlayerStyle("Vinyl", vinyl, { onPick(true) }) { vinylPlayer() }
    }
}

@Composable
private fun PlayerStyle(name: String, selected: Boolean, onClick: () -> Unit, picture: DrawScope.() -> Unit) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val ring by animateColorAsState(if (selected) AppAccent else AppAccent.copy(alpha = 0f), label = "styleRing")
    val dot by animateColorAsState(if (selected) AppAccent else AppAccent.copy(alpha = 0f), label = "styleDot")
    Column(
        Modifier.pressScale(interaction).selectable(selected, interaction, indication = null, role = Role.RadioButton) {
            if (!selected) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.border(2.dp, ring, RoundedCornerShape(25.dp)).padding(5.dp)) {
            Canvas(Modifier.width(PICTURE_WIDTH.dp).aspectRatio(PICTURE_WIDTH / PICTURE_HEIGHT).clip(RoundedCornerShape(20.dp))) {
                // Drawn on a grid of one unit per dp.
                scale(size.width / PICTURE_WIDTH, pivot = Offset.Zero) { picture() }
            }
        }
        Text(name, color = ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(dot)
                .then(if (selected) Modifier else Modifier.border(2.dp, ink.copy(alpha = 0.3f), CircleShape)),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(SmallIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize().padding(4.dp))
        }
    }
}

private const val PICTURE_WIDTH = 118f
private const val PICTURE_HEIGHT = 246f

private val PAGE = Brush.verticalGradient(
    0f to Color(0xFF6B2F52), 0.6f to Color(0xFF33182F), 1f to Color(0xFF1B0F1C), startY = 0f, endY = PICTURE_HEIGHT
)

private fun DrawScope.classicPlayer() {
    drawRect(PAGE, size = Size(PICTURE_WIDTH, PICTURE_HEIGHT))
    bar(50f, 8f, 18f, 2.4f, 0.35f)
    cover(Rect(11f, 24f, 107f, 120f), 9f)
    names(11f, 136f)
    drawCircle(Color.White, 5f, Offset(102f, 141f), alpha = 0.18f)
    progress(11f, 165f, 96f)
    for (x in floatArrayOf(54f, 64f)) drawLine(Color.White, Offset(x, 184f), Offset(x, 202f), 5f, StrokeCap.Round)
    for (x in floatArrayOf(79f, 88f)) arrow(x, x + 9f)
    for (x in floatArrayOf(30f, 39f)) arrow(x, x - 9f)
    progress(11f, 216f, 96f)
    bottomButtons()
}

private fun DrawScope.vinylPlayer() {
    drawRect(PAGE, size = Size(PICTURE_WIDTH, PICTURE_HEIGHT))
    val middle = Offset(26f, 86f)
    drawCircle(Color.Black, 75f, middle.copy(y = 90f), alpha = 0.35f)
    drawCircle(Color(0xFF0E0E10), 73f, middle)
    var groove = 33f
    while (groove < 70f) {
        drawCircle(Color.White, groove, middle, alpha = 0.09f, style = Stroke(0.5f))
        groove += 3.4f
    }
    // Light across the grooves.
    for (start in floatArrayOf(-128f, 50f)) drawArc(Color.White, start, 26f, useCenter = true,
        topLeft = Offset(middle.x - 72f, middle.y - 72f), size = Size(144f, 144f), alpha = 0.07f)
    cover(Rect(middle, 29f), 29f)
    drawCircle(Color(0xFFDDDDDD), 2.4f, middle)
    val arm = Path().apply { moveTo(103f, 14f); lineTo(84f, 78f); lineTo(74f, 90f) }
    drawPath(arm, Color(0xFFC9C9CE), style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(Color(0xFFD8D8DC), 6f, Offset(103f, 14f))
    drawCircle(Color(0xFF77777C), 2.6f, Offset(103f, 14f))
    names(9f, 176f)
    progress(9f, 204f, 72f)
    for ((y, r) in listOf(112f to 5f, 128f to 5f, 146f to 6f, 190f to 6f)) drawCircle(Color.White, r, Offset(104f, y), alpha = 0.18f)
    drawCircle(Color.White, 9f, Offset(104f, 168f))
    for (x in floatArrayOf(102f, 106f)) drawLine(Color.Black, Offset(x, 164.6f), Offset(x, 171.4f), 2f, StrokeCap.Round)
    bottomButtons()
}

/** A made-up cover filling [area]. */
private fun DrawScope.cover(area: Rect, corner: Float) {
    val shape = Path().apply { addRoundRect(RoundRect(area, CornerRadius(corner))) }
    clipPath(shape) {
        drawRect(Color(0xFF3B1C4A), area.topLeft, area.size)
        drawPath(Path().apply {
            moveTo(area.left, area.top); lineTo(area.right, area.top); lineTo(area.left, area.bottom); close()
        }, Color(0xFFE4577B))
        drawCircle(Color(0xFFFFD6A5), area.width * 0.18f, Offset(area.left + area.width * 0.62f, area.top + area.height * 0.62f))
    }
}

private fun DrawScope.bar(x: Float, y: Float, width: Float, height: Float, alpha: Float) =
    drawRoundRect(Color.White, Offset(x, y), Size(width, height), CornerRadius(height / 2), alpha = alpha)

/** The song's title and artist. */
private fun DrawScope.names(x: Float, y: Float) {
    bar(x, y, 52f, 5.4f, 1f)
    bar(x, y + 9.5f, 34f, 4f, 0.5f)
}

private fun DrawScope.progress(x: Float, y: Float, width: Float) {
    bar(x, y, width, 2.4f, 0.28f)
    bar(x, y, width * 0.4f, 2.4f, 1f)
}

/** Half of Previous or Next, its point at [to]. */
private fun DrawScope.arrow(from: Float, to: Float) = drawPath(Path().apply {
    moveTo(from, 186f); lineTo(to, 193f); lineTo(from, 200f); close()
}, Color.White)

private fun DrawScope.bottomButtons() {
    for (x in floatArrayOf(30f, 59f, 88f)) drawCircle(Color.White, 3.4f, Offset(x, 231f), alpha = 0.6f, style = Stroke(1.5f))
}
