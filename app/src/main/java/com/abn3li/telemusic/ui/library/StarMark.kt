package com.abn3li.telemusic.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons

/**
 * The favorite star: it pops in when [on] is set and just settles when it's taken off. Another
 * [of] (the song or the album it's about) shows its own star at once.
 */
@Composable
internal fun StarMark(on: Boolean, of: Any?, description: String, tint: Color, size: Dp) = key(of) {
    AnimatedContent(
        targetState = on,
        transitionSpec = {
            val enter = if (targetState) scaleIn(spring(dampingRatio = 0.42f, stiffness = 520f), 0.4f) else scaleIn(tween(200), 0.86f)
            enter + fadeIn(tween(110)) togetherWith fadeOut(tween(110)) using null
        },
        contentAlignment = Alignment.Center,
        label = "star"
    ) { filled ->
        Icon(if (filled) PlayerIcons.StarFilled else PlayerIcons.Star, description, tint = tint, modifier = Modifier.size(size))
    }
}
