package com.abn3li.telemusic.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.repository.ArtworkChoice
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.ink
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.message.AppMessages
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.SmallIcons

/** The Artwork page's work: the covers for a title/artist (the song's album helps while the names
 * are unchanged), then saving the one picked (or a photo from the phone), for the song or its
 * whole album; and putting the original back. */
internal class ArtworkFinder(
    val search: suspend (title: String, artist: String, album: String) -> List<ArtworkChoice>,
    val use: suspend (SongEntity, String, String, ArtworkChoice, Boolean) -> Unit,
    val usePhoto: suspend (SongEntity, android.net.Uri, Boolean) -> Boolean,
    val hasOriginal: (SongEntity) -> Boolean,
    val restore: suspend (SongEntity, Boolean) -> Unit,
    val albumSize: suspend (SongEntity) -> Int,
    // Edit Info: the names before they were changed by hand, the cover before it was, and saving names.
    val originalInfo: (SongEntity) -> com.abn3li.telemusic.repository.SongInfo?,
    val originalArtwork: (SongEntity) -> String?,
    val saveInfo: suspend (SongEntity, String, String, String?) -> Unit
)

/** A cover picked on the Artwork page from Edit Info, kept until Save. */
internal sealed class PickedArtwork(val wholeAlbum: Boolean) {
    class Choice(val choice: ArtworkChoice, wholeAlbum: Boolean) : PickedArtwork(wholeAlbum)
    class Photo(val uri: android.net.Uri, wholeAlbum: Boolean) : PickedArtwork(wholeAlbum)
    class Original(wholeAlbum: Boolean) : PickedArtwork(wholeAlbum)
}

/** The covers found, as plain strings, so they survive a rotation. */
private val ArtworkChoicesSaver = Saver<List<ArtworkChoice>?, ArrayList<String>>(
    save = { list -> list?.flatMapTo(ArrayList()) { listOf(it.artworkUrl, it.album ?: "\u0000", it.artist ?: "\u0000", it.source) } },
    restore = { flat -> flat.chunked(4).map { (url, album, artist, source) ->
        ArtworkChoice(url, album.takeIf { it != "\u0000" }, artist.takeIf { it != "\u0000" }, source) } }
)

/**
 * A whole page for a song's cover: the cover now and the one picked side by side, Title and
 * Artist to search with (searched at once on opening), the sources to narrow the covers, a grid
 * that starts with Photo and, after a change by hand, Original; then the whole-album switch and
 * Use Artwork. Everything typed and found survives a rotation.
 */
@Composable
internal fun ArtworkPicker(song: SongEntity, finder: ArtworkFinder, onDismiss: () -> Unit) {
    var saving by remember { mutableStateOf(false) }
    // Drawn in the app's own window over everything, edge to edge, like the long-press menus.
    ContextMenuLayer(onDismissRequest = { if (!saving) onDismiss() }) {
        ArtworkPickerPage(song, finder, onDismiss, onSaving = { saving = it })
    }
}

/**
 * The Artwork page itself. With [onPicked] (opened from Edit Info) nothing is saved here: the cover
 * picked goes back to Edit Info, which saves it with the names.
 */
@Composable
internal fun ArtworkPickerPage(
    song: SongEntity,
    finder: ArtworkFinder,
    onDismiss: () -> Unit,
    onSaving: (Boolean) -> Unit = {},
    onPicked: ((PickedArtwork) -> Unit)? = null
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf(song.title) }
    var artist by rememberSaveable { mutableStateOf(song.artist) }
    var choices by rememberSaveable(stateSaver = ArtworkChoicesSaver) { mutableStateOf<List<ArtworkChoice>?>(null) }
    var pickedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var wholeAlbum by rememberSaveable { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(saving) { onSaving(saving) }
    val albumSize by produceState(1, song.telegramMessageId) { value = finder.albumSize(song) }
    val hasOriginal = remember(song.telegramMessageId) { finder.hasOriginal(song) }
    val forAlbum = wholeAlbum && albumSize > 1

    fun search() {
        focus.clearFocus()
        searching = true
        scope.launch {
            try {
                // The song's own album narrows the covers, only while the names are the song's.
                val sameSong = title.trim() == song.title && artist.trim() == song.artist
                val found = finder.search(title.trim(), artist.trim(), if (sameSong) song.album.orEmpty() else "")
                choices = found
                source = null
                pickedUrl = found.firstOrNull()?.artworkUrl
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                choices = choices ?: emptyList()
            } finally {
                searching = false
            }
        }
    }
    // Searched once on opening (not again after a rotation).
    LaunchedEffect(Unit) { if (choices == null) search() }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (onPicked != null) {
            onPicked(PickedArtwork.Photo(uri, forAlbum))
            onDismiss()
            return@rememberLauncherForActivityResult
        }
        saving = true
        scope.launch {
            val ok = finder.usePhoto(song, uri, forAlbum)
            saving = false
            if (ok) onDismiss() else AppMessages.show(context, "Couldn't use that photo")
        }
    }

    val all = choices.orEmpty()
    val sources = remember(all) { listOf("iTunes", "Deezer", "YouTube").filter { s -> all.any { it.source == s } } }
    val shown = if (source == null) all else all.filter { it.source == source }
    val picked = all.firstOrNull { it.artworkUrl == pickedUrl }

    run {
        val page = LocalPalette.current.background
        Box(Modifier.fillMaxSize().background(page)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                // Top bar
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(ink.copy(alpha = 0.09f)).clickable(enabled = !saving, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        if (onPicked != null) Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ink, modifier = Modifier.size(20.dp))
                        else Icon(Icons.Rounded.Close, "Close", tint = ink, modifier = Modifier.size(20.dp))
                    }
                    Text("Artwork", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
                    // Room under the last row for the bar that floats over the grid.
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (albumSize > 1) 180.dp else 134.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(span = { GridItemSpan(3) }) {
                        Column {
                            // The cover now and the one picked, side by side in the middle.
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                CoverBox(song.displayArtwork, highlighted = false, label = "Now")
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = ink.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(horizontal = 16.dp).size(22.dp))
                                CoverBox(picked?.artworkUrl, highlighted = picked != null, label = "New")
                            }
                            // Title and Artist as one group, then the search itself on its own line.
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalPalette.current.field)) {
                                PickerField("Title", title, { title = it }, ImeAction.Search) { if (title.isNotBlank()) search() }
                                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(ink.copy(alpha = 0.12f)))
                                PickerField("Artist", artist, { artist = it }, ImeAction.Search) { if (title.isNotBlank()) search() }
                            }
                            Row(
                                Modifier.padding(top = 12.dp).fillMaxWidth().height(42.dp).clip(RoundedCornerShape(21.dp))
                                    .background(AppAccent.copy(alpha = 0.14f))
                                    .clickable(enabled = title.isNotBlank() && !searching) { search() },
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (searching) CalmSpinner(color = AppAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                else {
                                    Icon(Icons.Rounded.Search, null, tint = AppAccent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Search", color = AppAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (sources.size > 1) {
                                LazyRow(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    // The picked cover is always one that's shown.
                                    fun show(s: String?) {
                                        source = s
                                        val visible = if (s == null) all else all.filter { it.source == s }
                                        if (visible.none { it.artworkUrl == pickedUrl }) pickedUrl = visible.firstOrNull()?.artworkUrl
                                    }
                                    item { FilterChip("All ${all.size}", null, selected = source == null) { show(null) } }
                                    items(sources) { s -> FilterChip(s, null, selected = source == s) { show(if (source == s) null else s) } }
                                }
                            } else Spacer(Modifier.height(16.dp))
                            if (!searching && choices != null && all.isEmpty()) {
                                Text("No covers found. Try other names, or pick a photo.", color = ink.copy(alpha = 0.55f), fontSize = 13.sp,
                                    modifier = Modifier.padding(bottom = 8.dp))
                            }
                        }
                    }
                    item {
                        ActionTile(Icons.Rounded.PhotoLibrary, "Photo", enabled = !saving) {
                            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                    if (hasOriginal) item {
                        ActionTile(Icons.AutoMirrored.Rounded.Undo, "Original", enabled = !saving) {
                            if (onPicked != null) {
                                onPicked(PickedArtwork.Original(forAlbum))
                                onDismiss()
                                return@ActionTile
                            }
                            saving = true
                            scope.launch { finder.restore(song, forAlbum); onDismiss() }
                        }
                    }
                    itemsIndexed(shown, key = { _, c -> c.artworkUrl }) { _, choice ->
                        CoverTile(choice, selected = choice.artworkUrl == pickedUrl) { if (!saving) pickedUrl = choice.artworkUrl }
                    }
                }
            }

            // Over the grid at the bottom: a fade, the whole-album switch, then Use Artwork.
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page))))
                Column(Modifier.fillMaxWidth().background(page).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
                if (albumSize > 1) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("All $albumSize songs in ${song.album}", color = ink, fontSize = 15.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
                        GroupSwitch(wholeAlbum, { wholeAlbum = it }, enabled = !saving)
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp))
                        .background(AppAccent.copy(alpha = if (picked != null) 1f else 0.4f))
                        .clickable(enabled = picked != null && !saving) {
                            val choice = picked ?: return@clickable
                            if (onPicked != null) {
                                onPicked(PickedArtwork.Choice(choice, forAlbum))
                                onDismiss()
                                return@clickable
                            }
                            saving = true
                            scope.launch {
                                // Title and Artist are only what's searched for: the song keeps its names.
                                finder.use(song, song.title, song.artist, choice, forAlbum)
                                onDismiss()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (saving) CalmSpinner(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    else Text("Use Artwork", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                }
            }
        }
    }
}

@Composable
private fun CoverBox(url: String?, highlighted: Boolean, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(112.dp)
                .then(if (highlighted) Modifier.border(2.dp, AppAccent, RoundedCornerShape(13.dp)).padding(4.dp) else Modifier)
                .clip(RoundedCornerShape(10.dp)).background(LocalPalette.current.field),
            contentAlignment = Alignment.Center
        ) {
            if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.MusicNote, null, tint = ink.copy(alpha = 0.3f), modifier = Modifier.size(32.dp))
        }
        Text(label, color = ink.copy(alpha = 0.5f), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** A labelled field on one line, inside the Title/Artist group. */
@Composable
internal fun PickerField(label: String, value: String, onChange: (String) -> Unit, ime: ImeAction, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ink.copy(alpha = 0.45f), fontSize = 15.sp, modifier = Modifier.width(56.dp))
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = ink, fontSize = 15.sp),
            cursorBrush = SolidColor(AppAccent),
            keyboardOptions = KeyboardOptions(imeAction = ime),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActionTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(9.dp)).background(LibraryCardColor).clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = ink.copy(alpha = 0.85f), modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = ink.copy(alpha = 0.8f), fontSize = 13.sp)
    }
}

@Composable
private fun CoverTile(choice: ArtworkChoice, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.aspectRatio(1f)
            .then(if (selected) Modifier.border(2.5.dp, AppAccent, RoundedCornerShape(11.dp)).padding(3.5.dp) else Modifier)
            .clip(RoundedCornerShape(8.dp)).background(LocalPalette.current.field).clickable(onClick = onClick)
    ) {
        AsyncImage(choice.artworkUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        // Where it's from, small in a corner so it doesn't hide the cover's own lettering.
        if (choice.source.isNotEmpty()) Text(
            choice.source, color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp, lineHeight = 13.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 4.dp, vertical = 1.5.dp)
        )
        if (selected) Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(AppAccent),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(13.dp)) }
    }
}
