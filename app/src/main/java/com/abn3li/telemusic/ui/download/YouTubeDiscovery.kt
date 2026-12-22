package com.abn3li.telemusic.ui.download

import com.abn3li.telemusic.ui.theme.secondInk
import com.abn3li.telemusic.ui.library.sayNotKept
import androidx.compose.ui.draw.alpha
import com.abn3li.telemusic.ui.library.LocalCollectionPlayback
import com.abn3li.telemusic.ui.library.PlayingMark
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import com.abn3li.telemusic.ui.library.AlbumRowMinHeight
import com.abn3li.telemusic.ui.library.SongLength
import com.abn3li.telemusic.ui.library.coverEdge
import com.abn3li.telemusic.ui.library.CalmSpinner
import com.abn3li.telemusic.repository.SpotifyImportState
import androidx.compose.ui.text.input.KeyboardType
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AlertTextField
import com.abn3li.telemusic.ui.library.AlertNote
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.DestructiveRed
import com.abn3li.telemusic.ui.library.GroupLabelColor
import com.abn3li.telemusic.ui.library.SwipeToPlayNext
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.EmptyIcons

/** The Search tab's paste-a-link dialog, wired to [viewModel]: a YouTube playlist link is pinned into
 * Discovery, a Spotify link is imported into the Library. */
@Composable
internal fun ImportPlaylistPrompt(viewModel: DiscoveryViewModel, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val state by viewModel.uiState.collectAsState()
    val spotifyState by app.spotifyImporter.state.collectAsState()
    ImportPlaylistDialog(
        errorMessage = state.importPlaylistError,
        spotifyState = spotifyState,
        onDismiss = {
            onClose()
            viewModel.clearImportPlaylistError()
            app.spotifyImporter.acknowledge()
        },
        onImport = { url ->
            if (app.spotifyImporter.isSpotifyLink(url)) app.spotifyImporter.start(url)
            else viewModel.importPlaylist(url) { success -> if (success) onClose() }
        }
    )
}

/** Remote artwork decoded at [requestPx], with a music-note placeholder. */
@Composable
internal fun Thumbnail(url: String?, modifier: Modifier, corner: Int, requestPx: Int) {
    val context = LocalContext.current
    Box(modifier.coverEdge(RoundedCornerShape(corner.dp)).clip(RoundedCornerShape(corner.dp)).background(LocalPalette.current.raised), contentAlignment = Alignment.Center) {
        Icon(TileIcons.Note, null, tint = ink.copy(alpha = 0.3f), modifier = Modifier.fillMaxSize(0.4f))
        val gate = com.abn3li.telemusic.ui.library.LocalArtworkGate.current
        if (url != null && (gate == null || gate.open)) {
            val request = remember(url) { ImageRequest.Builder(context).data(url).size(requestPx, requestPx).build() }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** A browse track: artwork, title, artist and Download. The row itself plays. */
@Composable
internal fun TrackResultRow(
    track: com.abn3li.telemusic.data.browse.BrowseTrack,
    title: String,
    artist: String,
    thumbnailUrl: String?,
    isDownloading: Boolean,
    onDownloadClick: () -> Unit,
    onPlayClick: () -> Unit,
    onPlayNext: () -> Unit,
    ownMark: Pair<androidx.compose.ui.graphics.vector.ImageVector, Color>? = null,
    // An album's song: its number in place of the cover every row would repeat.
    number: Int? = null,
    // The album's own artist: a song of theirs doesn't repeat the name.
    albumArtist: String? = null
) {
    val playback = LocalCollectionPlayback.current
    val current = playback.isCurrent(null, track.videoId)
    val oneLine = number != null && artist.equals(albumArtist, ignoreCase = true)
    // One that's yours plays from your own copy, which its own row answers for.
    val kept = ownMark != null || com.abn3li.telemusic.ui.library.LocalKeptSongs.current?.hasVideo(track.videoId) ?: true
    val context = androidx.compose.ui.platform.LocalContext.current
    // Swipe right to queue it next, like a library song row.
    SwipeToPlayNext(onPlayNext) { swipeModifier ->
    Row(
        swipeModifier
            .fillMaxWidth()
            .heightIn(min = if (oneLine) AlbumRowMinHeight else 64.dp)
            .alpha(if (kept) 1f else com.abn3li.telemusic.ui.library.NotKeptAlpha)
            .youtubeTrackActions(track, { if (kept) onPlayClick() else context.sayNotKept() }, onDownloadClick)
            .padding(start = 16.dp, end = 8.dp, top = if (oneLine) 4.dp else 6.dp, bottom = if (oneLine) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (number != null) Box(Modifier.width(28.dp).height(44.dp), contentAlignment = Alignment.Center) {
            if (current) Box(Modifier.size(24.dp)) { PlayingMark(playback.isPlaying, AppAccent, scrim = null) }
            else Text("$number", color = ink.copy(alpha = 0.42f), fontSize = 15.sp, maxLines = 1,
                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        } else Box {
            Thumbnail(thumbnailUrl, Modifier.size(52.dp), corner = 8, requestPx = 150)
            if (current) PlayingMark(playback.isPlaying, Color.White, RoundedCornerShape(8.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(title, color = if (current) AppAccent else ink, fontSize = 17.sp,
                fontWeight = if (number != null) FontWeight.Medium else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!oneLine) Row(verticalAlignment = Alignment.CenterVertically) {
                // Also yours (Telegram or the phone): its mark first, and it plays from there.
                if (ownMark != null) {
                    val (icon, tint) = ownMark
                    androidx.compose.material3.Icon(icon, contentDescription = "In your library", tint = tint, modifier = Modifier.size(13.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(4.dp))
                }
                com.abn3li.telemusic.ui.library.SourceMark(com.abn3li.telemusic.ui.library.YouTubeMark)
                Text(artist, color = if (current) AppAccent.copy(alpha = 0.75f) else secondInk(0.5f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // With no second line, the mark of your own copy stands before the length.
        if (oneLine && ownMark != null) androidx.compose.material3.Icon(ownMark.first, contentDescription = "In your library",
            tint = ownMark.second, modifier = Modifier.padding(end = 6.dp).size(13.dp))
        if (number != null) SongLength(track.durationSeconds)
        // The same ••• as a library song: Download is in its menu.
        YouTubeTrackMoreButton(track, onPlayClick, onDownloadClick, downloading = isDownloading)
    }
    }
}

@Composable
internal fun CenteredSpinner() {
    // The rows that are on their way, as shimmering placeholders.
    com.abn3li.telemusic.ui.library.SkeletonSongRows()
}

@Composable
internal fun CenteredMessage(text: String) {
    com.abn3li.telemusic.ui.library.EmptyMessage(text, if (text.startsWith("Couldn't")) EmptyIcons.About else EmptyIcons.Search)
}


/** Paste a YouTube playlist link to pin it in Discovery, or a Spotify playlist/album link to
 * import it into the Library as YouTube Music songs (progress shown here while it runs; closing
 * the dialog doesn't stop it). */
@Composable
private fun ImportPlaylistDialog(
    errorMessage: String?,
    spotifyState: SpotifyImportState,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    when (spotifyState) {
        is SpotifyImportState.Running -> AppAlert(
            title = "Importing from Spotify",
            message = "Matching \"${spotifyState.name}\" with YouTube Music: ${spotifyState.done} of ${spotifyState.total}. You can close this - it keeps going.",
            onDismiss = onDismiss,
            actions = listOf(AlertAction("Hide", bold = true, onClick = onDismiss))
        )
        is SpotifyImportState.Finished -> AppAlert(
            title = "Imported",
            message = spotifyState.summary + " It's in Library > Playlists." +
                if (spotifyState.missing.isNotEmpty()) " Open it to find the rest." else "",
            onDismiss = onDismiss,
            actions = listOf(AlertAction("Done", bold = true, onClick = onDismiss))
        )
        else -> AppAlert(
            title = "Import Playlist",
            message = "Paste a YouTube Music playlist link to add it to Discovery, or a Spotify playlist or album link to import its songs into your Library.",
            onDismiss = onDismiss,
            actions = listOf(
                AlertAction("Cancel", onClick = onDismiss),
                AlertAction("Import", bold = true, enabled = url.isNotBlank()) { onImport(url.trim()) }
            )
        ) {
            AlertTextField(url, { url = it }, "YouTube Music or Spotify link", keyboardType = KeyboardType.Uri, isError = errorMessage != null || spotifyState is SpotifyImportState.Failed)
            (errorMessage ?: (spotifyState as? SpotifyImportState.Failed)?.message)?.let { AlertNote(it, color = DestructiveRed) }
        }
    }
}

/** "Already in your library (in higher quality) - download anyway?" before a YouTube download. */
@Composable
internal fun DownloadAnywayPrompt(conflict: DownloadConflict, onDismiss: () -> Unit) {
    AppAlert(
        title = "Already in Your Library",
        message = "\u201C${conflict.title}\u201D is already in your library" +
            (if (conflict.higherQuality) " in higher quality" else " in the same quality") +
            ". Are you sure you want to download it?",
        onDismiss = onDismiss,
        actions = listOf(
            AlertAction("Cancel", bold = true, onClick = onDismiss),
            AlertAction("Download") { onDismiss(); conflict.confirm() }
        )
    )
}
