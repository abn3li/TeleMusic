package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.ui.theme.EmptyIcons
import com.abn3li.telemusic.ui.theme.ink
import kotlinx.coroutines.delay

/** What a page or a list says when there's nothing in it: a quiet [icon] over the line. */
@Composable
internal fun EmptyMessage(text: String, icon: ImageVector = EmptyIcons.Note, modifier: Modifier = Modifier, space: Dp = 72.dp) {
    // A list that is only just being read is empty for a moment too: nothing is said until it stays so.
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(220); shown.animateTo(1f, tween(200)) }
    Column(
        modifier.graphicsLayer { alpha = shown.value }.fillMaxWidth().padding(horizontal = 40.dp).padding(top = space, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ink.copy(alpha = 0.32f), modifier = Modifier.size(46.dp))
        Text(text, color = ink.copy(alpha = 0.55f), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    }
}
