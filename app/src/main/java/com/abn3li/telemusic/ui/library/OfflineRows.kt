package com.abn3li.telemusic.ui.library

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.data.settings.OfflineMode
import com.abn3li.telemusic.repository.MusicRepository
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.theme.ink

/** The songs that play in Offline Mode; null while it's off, when they all do. */
internal val LocalKeptSongs = staticCompositionLocalOf<MusicRepository.KeptSongs?> { null }

/** How a song that needs the internet looks in Offline Mode. */
internal const val NotKeptAlpha = 0.35f

internal fun Context.sayNotKept() = Toast.makeText(this, "Offline Mode is on. This song isn't on your phone", Toast.LENGTH_SHORT).show()

/** Says Offline Mode is on, at the top of Library, and turns it off. */
@Composable
internal fun OfflineStrip() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 4.dp).height(46.dp)
            .clip(RoundedCornerShape(23.dp)).background(GroupCardColor).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(MenuIcons.Offline, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        Text("Offline Mode", color = ink, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        Box(
            Modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(ink.copy(alpha = 0.10f))
                .clickable { OfflineMode.setEnabled(false) }.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) { Text("Turn Off", color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
}
