package com.abn3li.telemusic.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.data.local.AlbumSummary
import com.abn3li.telemusic.data.local.ArtistSummary
import com.abn3li.telemusic.ui.theme.ink

/** Names that aren't a real album: left out of the merge list. */
private val NoAlbumNames = setOf("", "unknown", "unknown album")

/** A credit shared between artists ("A & B", "A feat. B"): listed, but not ticked at first. */
private fun isShared(name: String): Boolean {
    val n = name.lowercase()
    return " & " in n || ", " in n || " feat" in n || " ft." in n || " x " in n || " with " in n
}

/**
 * Shown once to someone updating with songs already in the app: the Library now lists only the
 * albums and artists they add, so they pick which of theirs to keep. The ones with three songs or
 * more start ticked. Only Add or Start Fresh closes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryMergeSheet(
    albums: List<AlbumSummary>,
    artists: List<ArtistSummary>,
    signedIn: Boolean,
    onAdd: (albums: List<AlbumSummary>, artists: List<ArtistSummary>) -> Unit,
    onStartFresh: () -> Unit
) {
    val albumChoices = remember(albums) {
        albums.filter { it.album.trim().lowercase() !in NoAlbumNames }.sortedByDescending { it.songCount }
    }
    val artistChoices = remember(artists) { artists.filter { it.artist.isNotBlank() }.sortedByDescending { it.songCount } }
    val pickedAlbums = remember(albumChoices) {
        mutableStateListOf<String>().apply { addAll(albumChoices.filter { it.songCount >= 3 }.map { it.album }) }
    }
    val pickedArtists = remember(artistChoices) {
        mutableStateListOf<String>().apply { addAll(artistChoices.filter { it.songCount >= 3 && !isShared(it.artist) }.map { it.artist }) }
    }
    var showArtists by remember { mutableStateOf(false) }
    // Stays until it's answered: no swipe down, tap outside or Back closes it.
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden })

    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = state,
        containerColor = GroupCardColor,
        dragHandle = null,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(58.dp).clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFFF5F7E), Color(0xFF6A5CFF)))),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.LibraryMusic, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.height(12.dp))
                Text("Your Library Has a New Look", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Albums and artists now show when you add them. Pick the ones to keep." +
                        if (signedIn) " They're added to your YouTube account too." else "",
                    color = ink.copy(alpha = 0.62f), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip("Albums", null, selected = !showArtists) { showArtists = false }
                Spacer(Modifier.width(8.dp))
                FilterChip("Artists", null, selected = showArtists) { showArtists = true }
                Spacer(Modifier.weight(1f))
                val allPicked = if (showArtists) pickedArtists.size == artistChoices.size else pickedAlbums.size == albumChoices.size
                Text(if (allPicked) "Select None" else "Select All", color = AppAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        if (showArtists) { pickedArtists.clear(); if (!allPicked) pickedArtists.addAll(artistChoices.map { it.artist }) }
                        else { pickedAlbums.clear(); if (!allPicked) pickedAlbums.addAll(albumChoices.map { it.album }) }
                    }.padding(horizontal = 8.dp, vertical = 8.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                if (showArtists) items(artistChoices, key = { "ar_" + it.artist }) { a ->
                    MergeRow(a.artist, if (a.songCount == 1) "1 song" else "${a.songCount} songs", a.albumArtUrl, round = true,
                        picked = a.artist in pickedArtists) { if (!pickedArtists.remove(a.artist)) pickedArtists.add(a.artist) }
                } else items(albumChoices, key = { "al_" + it.album }) { a ->
                    MergeRow(a.album, "${a.artist} • ${if (a.songCount == 1) "1 song" else "${a.songCount} songs"}", a.albumArtUrl, round = false,
                        picked = a.album in pickedAlbums) { if (!pickedAlbums.remove(a.album)) pickedAlbums.add(a.album) }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 24.dp)) {
                val count = pickedAlbums.size + pickedArtists.size
                Text("${pickedAlbums.size} albums, ${pickedArtists.size} artists" + if (signedIn) " • also on YouTube" else "",
                    color = ink.copy(alpha = 0.55f), fontSize = 12.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp))
                        .background(if (count > 0) AppAccent else AppAccent.copy(alpha = 0.4f))
                        .clickable(enabled = count > 0) {
                            onAdd(albumChoices.filter { it.album in pickedAlbums }, artistChoices.filter { it.artist in pickedArtists })
                        },
                    contentAlignment = Alignment.Center
                ) { Text(if (count > 0) "Add $count" else "Add Selected", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onStartFresh),
                    contentAlignment = Alignment.Center) {
                    Text("Start Fresh", color = ink.copy(alpha = 0.75f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MergeRow(title: String, subtitle: String, art: String?, round: Boolean, picked: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (round) ArtistAvatar(art, 48)
        else CoverTile(art, Modifier.size(48.dp), corner = 6, placeholder = Icons.Rounded.Album)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = ink.copy(alpha = 0.55f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .then(if (picked) Modifier.background(AppAccent) else Modifier.border(2.dp, ink.copy(alpha = 0.3f), CircleShape)),
            contentAlignment = Alignment.Center
        ) { if (picked) Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(15.dp)) }
    }
}
