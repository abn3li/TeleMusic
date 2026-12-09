package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.ui.library.AppAccent

/**
 * When the current song's lyrics show: for a music video that has a song version, which of the
 * two plays (the song is the album's audio, which lyrics are timed to); and a nudge, a tenth of
 * a second a tap, kept for this song.
 */
/** The timing choices themselves, as a page of the player's menu ([inSheet]: the nudge and
 * Reset sit in the menu's rounded groups). */
@Composable
internal fun LyricsTimingContent(viewModel: NowPlayingViewModel, song: SongEntity, inSheet: Boolean) {
    var keepsVideo by remember(song.telegramMessageId) { mutableStateOf(viewModel.keepsVideo()) }
    var offset by remember(song.telegramMessageId) { mutableLongStateOf(viewModel.lyricsOffsetMs()) }
    val group = if (inSheet) Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f)) else Modifier
    Column(Modifier.fillMaxWidth()) {
        keepsVideo?.let { kept ->
            Label("Plays", inSheet)
            Row(
                Modifier.fillMaxWidth().then(if (inSheet) Modifier.height(38.dp) else Modifier).clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = if (inSheet) 0.07f else 0.08f)).padding(3.dp)
            ) {
                listOf(false to "Song", true to "Music video").forEach { (video, label) ->
                    val on = kept == video
                    Box(
                        Modifier.weight(1f).then(if (inSheet) Modifier.fillMaxHeight() else Modifier).clip(RoundedCornerShape(8.dp))
                            .background(if (on) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                            .clickable(enabled = !on) { viewModel.keepVideo(video); keepsVideo = video }
                            .padding(vertical = if (inSheet) 0.dp else 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (on) Color.White else Color.White.copy(alpha = 0.7f), fontSize = 15.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            Text(
                if (kept) "Lyrics follow the video's own timing." else "The song is the album's audio, which lyrics are timed to.",
                color = Color.White.copy(alpha = if (inSheet) 0.45f else 0.5f), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = if (inSheet) 8.dp else 4.dp, bottom = if (inSheet) 16.dp else 8.dp)
            )
            Label("Lyrics", inSheet)
        }
        Row(
            Modifier.fillMaxWidth().then(group)
                .then(if (inSheet) Modifier.height(80.dp).padding(horizontal = 16.dp) else Modifier.padding(vertical = 4.dp)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NudgeButton("−", "Earlier") { offset = viewModel.nudgeLyrics(-100L) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (offset == 0L) "0.0 s" else "%+.1f s".format(java.util.Locale.US, offset / 1000f),
                    color = Color.White, fontSize = if (inSheet) 26.sp else 22.sp, lineHeight = if (inSheet) 30.sp else 26.sp, fontWeight = FontWeight.SemiBold,
                    style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                Text(when { offset > 0 -> "later"; offset < 0 -> "earlier"; else -> "as found" },
                    color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            }
            NudgeButton("+", "Later") { offset = viewModel.nudgeLyrics(100L) }
        }
        if (inSheet) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().then(group).alpha(if (offset == 0L) 0.4f else 1f)
                    .clickable(enabled = offset != 0L) { offset = viewModel.nudgeLyrics(-offset) }
                    .height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { Text("Reset", color = Color.White, fontSize = 17.sp) }
        } else {
            Text(
                "Reset", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().alpha(if (offset == 0L) 0.35f else 1f)
                    .clickable(enabled = offset != 0L) { offset = viewModel.nudgeLyrics(-offset) }
                    .padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun Label(text: String, inSheet: Boolean) {
    if (inSheet) Text(text.uppercase(), color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.7.sp,
        modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
    else Text(text.uppercase(), color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 2.dp, top = 8.dp, bottom = 4.dp))
}

@Composable
private fun NudgeButton(label: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = AppAccent, fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}
