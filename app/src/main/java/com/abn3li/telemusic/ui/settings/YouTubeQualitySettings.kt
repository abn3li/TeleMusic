package com.abn3li.telemusic.ui.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.data.youtube.stream.NativeStreamResolver
import com.abn3li.telemusic.data.youtube.stream.YouTubeQuality
import com.abn3li.telemusic.ui.library.*

/** Free accounts: one fixed line, their best. Premium: Low, Medium or High. */
@Composable
internal fun YouTubeQualitySettingsGroup() {
    val premium by NativeStreamResolver.premium.collectAsState()
    val quality by NativeStreamResolver.quality.collectAsState()
    if (!premium) {
        GroupHeader("YouTube")
        GroupCard {
            GroupRow(title = "Quality", trailing = { GroupValue("160 kbps", showChevron = false) })
        }
        GroupFooter("Always the best a free account gets. YouTube Premium lets you choose.")
        return
    }
    GroupHeader("YouTube Quality")
    GroupCard {
        YouTubeQuality.entries.forEachIndexed { index, option ->
            if (index > 0) GroupDivider()
            GroupRow(
                title = option.title,
                desc = option.detail,
                onClick = { if (option != quality) NativeStreamResolver.setQuality(option) },
                trailing = if (option == quality) {
                    { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = AppAccent, modifier = Modifier.size(20.dp)) }
                } else null
            )
        }
    }
}
