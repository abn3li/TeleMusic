package com.abn3li.telemusic.ui.message

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.abn3li.telemusic.ui.theme.SystemBarsState
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.SmallIcons
import kotlinx.coroutines.delay

/**
 * Short messages ("Playing next"), in a small pill above the player. With the app out of sight
 * they come as Android's own toasts, as nothing of the app is there to show them.
 */
object AppMessages {
    internal class Message(val text: String, val long: Boolean, val action: String? = null, val onAction: () -> Unit = {})

    internal var current by mutableStateOf<Message?>(null)
    // The places on screen that can show one; a dialog's, being above the page, comes last.
    internal val hosts = mutableStateListOf<Any>()
    /** How much of the page's bottom the mini player and the tabs take. */
    internal var dockHeight by mutableStateOf(0.dp)
    private val main = Handler(Looper.getMainLooper())

    /** From any thread, with a button ([action], "Undo") where it has one. A newer message takes the place of the one showing. */
    fun show(context: Context, text: String, long: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
        val app = context.applicationContext
        val show = Runnable {
            if (hosts.isEmpty()) Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            else current = Message(text, long, action, onAction)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) show.run() else main.post(show)
    }

    /** The icon that goes with [text]; a message that fits none is shown without. */
    internal fun iconFor(text: String): ImageVector? = when {
        text.startsWith("Playing next") -> SmallIcons.PlayNext
        text.startsWith("Added to Favorites") -> SmallIcons.StarFilled
        text.startsWith("Removed from Favorites") -> SmallIcons.Star
        text.contains("Queue") -> SmallIcons.Queue
        text.startsWith("Downloading") -> SmallIcons.Download
        text.startsWith("Link copied") -> SmallIcons.Link
        text.startsWith("Added") || text.startsWith("Downloaded") || text.startsWith("Saved") || text.startsWith("Created") -> SmallIcons.Check
        text.startsWith("Removed from Home") -> SmallIcons.NotInterested
        text.startsWith("Needs internet") || text.contains("Offline Mode") -> SmallIcons.Offline
        text.startsWith("Couldn't") || text.startsWith("No app") -> SmallIcons.About
        else -> null
    }
}

/** Shows [AppMessages] over what it's put on top of. [bottom]: how far up from the edge, when it
 * isn't the page with the dock. */
@Composable
internal fun AppMessageHost(bottom: Dp? = null) {
    val key = remember { Any() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && key !in AppMessages.hosts) AppMessages.hosts.add(key)
            if (event == Lifecycle.Event.ON_STOP) { AppMessages.hosts.remove(key); AppMessages.current = null }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); AppMessages.hosts.remove(key) }
    }
    val message = AppMessages.current.takeIf { AppMessages.hosts.lastOrNull() === key }
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        // A long one stays long enough to read.
        delay(maxOf(if (message.long) 3_800L else 2_200L, message.text.length * 55L))
        if (AppMessages.current === message) AppMessages.current = null
    }
    // Kept while it leaves, so the pill doesn't empty on its way out.
    val last = remember { arrayOfNulls<AppMessages.Message>(1) }
    if (message != null) last[0] = message
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn(tween(200)) + slideInVertically(spring(0.72f, 420f)) { it / 2 } + scaleIn(spring(0.72f, 420f), 0.92f),
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 3 } + scaleOut(tween(160), 0.95f)
        ) {
            val shown = last[0] ?: return@AnimatedVisibility
            val edge = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
            val rest = bottom ?: when {
                // Above the open player's bottom buttons.
                SystemBarsState.playerOpen -> 84.dp
                AppMessages.dockHeight > 0.dp -> AppMessages.dockHeight + 14.dp
                else -> 24.dp
            }
            MessagePill(shown.text, shown.action, { shown.onAction(); if (AppMessages.current === shown) AppMessages.current = null }, Modifier.padding(horizontal = 24.dp)
                .padding(bottom = maxOf(edge + rest, if (keyboard > 0.dp) keyboard + 12.dp else 0.dp)))
        }
    }
}

@Composable
private fun MessagePill(text: String, action: String?, onAction: () -> Unit, modifier: Modifier) {
    // The open player is dark in either theme.
    val light = LocalPalette.current.isLight && !SystemBarsState.playerOpen
    val content = if (light) Color.Black else Color.White
    val shape = RoundedCornerShape(21.dp)
    Row(
        modifier.widthIn(max = 420.dp).heightIn(min = 42.dp)
            .background(if (light) Color.White else Color(0xFF2A2A2D), shape)
            .border(1.dp, content.copy(alpha = 0.12f), shape)
            .padding(horizontal = 15.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        AppMessages.iconFor(text)?.let { Icon(it, contentDescription = null, tint = AppAccent, modifier = Modifier.size(18.dp)) }
        Text(text, color = content, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
            maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (action != null) Text(action, color = AppAccent, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onAction)
                .padding(start = 9.dp, end = 3.dp, top = 6.dp, bottom = 6.dp))
    }
}
