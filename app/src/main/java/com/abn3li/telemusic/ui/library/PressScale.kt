package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** A page's Play / Shuffle / Search button giving a little under the finger: quickly down, back
 * with a calm spring on release. Runs only around a press; the scale is a layer change. */
@Composable
internal fun Modifier.pressScale(interaction: InteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) 0.94f else 1f,
        if (pressed) tween(110) else spring(dampingRatio = 1f, stiffness = 500f),
        label = "pressScale"
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}
