package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.foundation.background
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.playback.SleepTimer
import com.abn3li.telemusic.ui.library.AppAccent

/** The sleep timer's page in the player's menu: its choices, the one set ticked. While set,
 * a card above them shows what's left (a thin bar running down) with Stop. A choice shows here at
 * once and the menu stays open; [onBack] returns to the menu. */
@Composable
internal fun SleepTimerOptions(onBack: () -> Unit) {
    val context = LocalContext.current
    val timer = (context.applicationContext as TgMusicApp).sleepTimer
    val state by timer.state.collectAsState()

    Column(Modifier.fillMaxWidth()) {
        MenuPageTop("Sleep Timer", if (state == SleepTimer.State.Off) "The music fades out and stops." else null, onBack)
        when (val set = state) {
            is SleepTimer.State.At -> {
                // Ticks once a second, and only while this page is open.
                var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
                LaunchedEffect(set) {
                    while (true) {
                        now = SystemClock.elapsedRealtime()
                        delay(1000L - now % 1000L)
                    }
                }
                val leftMs = (set.endsAt - now).coerceAtLeast(0L)
                val secs = (leftMs + 999) / 1000
                val minutes = (set.lengthMs / 60_000).toInt()
                TimerCard(
                    big = "%d:%02d".format(secs / 60, secs % 60),
                    small = if (minutes > 0) "left of " + if (minutes == 60) "1 hour" else "$minutes minutes" else "left",
                    fraction = if (set.lengthMs > 0) leftMs.toFloat() / set.lengthMs else null,
                    onStop = { timer.cancel() }
                )
                Spacer(Modifier.height(16.dp))
            }
            SleepTimer.State.EndOfSong -> {
                TimerCard(big = "End of Song", small = "Stops when this song ends", fraction = null, onStop = { timer.cancel() })
                Spacer(Modifier.height(16.dp))
            }
            SleepTimer.State.Off -> Unit
        }
        val chosen = (state as? SleepTimer.State.At)?.lengthMs?.let { (it / 60_000).toInt() }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))) {
            for (minutes in SleepTimer.CHOICES) {
                val label = if (minutes == 60) "1 hour" else "$minutes minutes"
                TimerChoice(label, selected = chosen == minutes) { timer.start(minutes) }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(start = 16.dp))
            }
            TimerChoice("End of Song", selected = state == SleepTimer.State.EndOfSong) { timer.stopAtEndOfSong() }
        }
    }
}

/** What's left, large, with Stop beside it, and a thin bar running down under them. */
@Composable
private fun TimerCard(big: String, small: String, fraction: Float?, onStop: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(big, fontSize = if (fraction != null) 34.sp else 22.sp, lineHeight = if (fraction != null) 40.sp else 28.sp,
                    fontWeight = FontWeight.SemiBold, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
                Text(small, fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.5f))
            }
            Box(
                Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(StopRed.copy(alpha = 0.14f))
                    .clickable(onClick = onStop).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) { Text("Stop", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = StopRed) }
        }
        if (fraction != null) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.1f))) {
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(AppAccent))
            }
        }
    }
}

private val StopRed = Color(0xFFFF453A)

@Composable
private fun TimerChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).height(52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, contentDescription = "On", tint = AppAccent, modifier = Modifier.size(20.dp))
    }
}
