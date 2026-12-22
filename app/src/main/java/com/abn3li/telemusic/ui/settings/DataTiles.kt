package com.abn3li.telemusic.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.data.settings.DataSaver
import com.abn3li.telemusic.data.settings.OfflineMode
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.GroupCardColor
import com.abn3li.telemusic.ui.library.pressScale
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.ink

/** Data Saver and Offline Mode: two big switches, first thing in Settings. */
@Composable
internal fun DataTiles() {
    val saver by DataSaver.enabled.collectAsState()
    val offline by OfflineMode.enabled.collectAsState()
    Row(Modifier.fillMaxWidth().padding(start = 16.5.dp, end = 16.5.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DataTile("Data Saver", if (saver) "On mobile data" else "Off", TileIcons.DataSaver, saver, Modifier.weight(1f)) { DataSaver.setEnabled(it) }
        DataTile("Offline Mode", if (offline) "On" else "Off", TileIcons.Offline, offline, Modifier.weight(1f)) { OfflineMode.setEnabled(it) }
    }
}

/** One tile: accent-coloured while [on]. */
@Composable
private fun DataTile(title: String, status: String, icon: ImageVector, on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (on) AppAccent else GroupCardColor, label = "dataTile")
    val content = if (on) Color.White else ink
    Column(
        modifier.pressScale(interaction).height(124.dp).clip(RoundedCornerShape(22.dp)).background(background)
            .toggleable(on, interaction, indication = null, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onChange(it)
            }
            .padding(14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(26.dp))
        Spacer(Modifier.weight(1f))
        Text(title, color = content, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(status, color = content.copy(alpha = if (on) 0.88f else 0.55f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
    }
}
