package com.abn3li.telemusic.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.ink
import kotlinx.coroutines.launch

private val RestoreRed = Color(0xFFFF453A)

/**
 * A song's names and cover, changed by hand: the cover (tap it for the Artwork page), Title,
 * Artist and Album, and Restore Original once something was changed. Nothing is saved until Save;
 * Cancel leaves the song as it was.
 */
@Composable
internal fun EditInfoPage(song: SongEntity, finder: ArtworkFinder, onDismiss: () -> Unit) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var title by rememberSaveable(song.telegramMessageId) { mutableStateOf(song.title) }
    var artist by rememberSaveable(song.telegramMessageId) { mutableStateOf(song.artist) }
    var album by rememberSaveable(song.telegramMessageId) { mutableStateOf(song.album.orEmpty()) }
    // Kept across a rotation, like the names typed.
    var pending by rememberSaveable(stateSaver = PickedArtworkSaver) { mutableStateOf<PickedArtwork?>(null) }
    var failed by remember { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val original = remember(song.telegramMessageId) { finder.originalInfo(song) }
    val hasOriginalArt = remember(song.telegramMessageId) { finder.hasOriginal(song) }

    val namesChanged = title.trim() != song.title || artist.trim() != song.artist || album.trim() != song.album.orEmpty()
    val canSave = !saving && title.isNotBlank() && artist.isNotBlank() && (namesChanged || pending != null)
    val cover: Any? = when (val p = pending) {
        is PickedArtwork.Choice -> p.choice.artworkUrl
        is PickedArtwork.Photo -> p.uri
        is PickedArtwork.Original -> finder.originalArtwork(song)
        null -> song.displayArtwork
    }

    fun save() {
        focus.clearFocus()
        saving = true
        failed = false
        scope.launch {
            val ok = try {
                when (val p = pending) {
                    is PickedArtwork.Choice -> finder.use(song, song.title, song.artist, p.choice, p.wholeAlbum)
                    is PickedArtwork.Photo -> finder.usePhoto(song, p.uri, p.wholeAlbum)
                    is PickedArtwork.Original -> finder.restore(song, p.wholeAlbum)
                    null -> Unit
                }
                // Names last, so a cover's own album never takes the place of the one typed here.
                if (namesChanged) finder.saveInfo(song, title, artist, album)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            saving = false
            // Didn't save: the page stays, with what was typed, to try again.
            if (ok) onDismiss() else failed = true
        }
    }

    ContextMenuLayer(onDismissRequest = {
        when {
            pickerOpen -> pickerOpen = false
            !saving -> onDismiss()
        }
    }) {
        val page = LocalPalette.current.background
        Box(Modifier.fillMaxSize().background(page)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                // Cancel - Edit Info - Save
                Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp)) {
                    Text("Cancel", color = AppAccent, fontSize = 17.sp,
                        modifier = Modifier.align(Alignment.CenterStart).clickable(enabled = !saving, onClick = onDismiss))
                    Text("Edit Info", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                    Box(Modifier.align(Alignment.CenterEnd)) {
                        if (saving) CalmSpinner(color = AppAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Text("Save", color = AppAccent.copy(alpha = if (canSave) 1f else 0.4f), fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.clickable(enabled = canSave) { save() })
                    }
                }

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // The cover, with a pencil: tap it to pick another.
                    Box(
                        Modifier.padding(top = 16.dp).size(168.dp).clip(RoundedCornerShape(12.dp))
                            .background(LocalPalette.current.field).clickable(enabled = !saving) { pickerOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.Rounded.MusicNote, null, tint = ink.copy(alpha = 0.3f), modifier = Modifier.size(44.dp))
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(8.dp).size(32.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Edit, "Change Artwork", tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                    Text("Change Artwork", color = AppAccent, fontSize = 15.sp,
                        modifier = Modifier.padding(top = 12.dp, bottom = 24.dp).clickable(enabled = !saving) { pickerOpen = true })

                    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(LocalPalette.current.field)) {
                        InfoField("Title", title, { title = it }, ImeAction.Next)
                        FieldDivider()
                        InfoField("Artist", artist, { artist = it }, ImeAction.Next)
                        FieldDivider()
                        InfoField("Album", album, { album = it }, ImeAction.Done) { focus.clearFocus() }
                    }

                    if (failed) Text("Couldn't save. Check your connection and try again.", color = RestoreRed, fontSize = 13.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth())

                    if (original != null || hasOriginalArt) {
                        Box(
                            Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp).fillMaxWidth().height(46.dp)
                                .clip(RoundedCornerShape(12.dp)).background(LocalPalette.current.field)
                                .clickable(enabled = !saving) {
                                    // Puts the original back in the page; Save keeps it.
                                    original?.let { title = it.title; artist = it.artist; album = it.album.orEmpty() }
                                    if (hasOriginalArt) pending = PickedArtwork.Original(false)
                                },
                            contentAlignment = Alignment.Center
                        ) { Text("Restore Original", color = RestoreRed, fontSize = 17.sp) }
                    }
                }
            }

            // The Artwork page, over Edit Info: its pick comes back here and waits for Save.
            if (pickerOpen) ArtworkPickerPage(
                song = song,
                finder = finder,
                onDismiss = { pickerOpen = false },
                onPicked = { pending = it }
            )
        }
    }
}

@Composable
private fun FieldDivider() {
    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(ink.copy(alpha = 0.12f)))
}

/** A labelled field on one line, inside the Title/Artist/Album group. */
@Composable
private fun InfoField(label: String, value: String, onChange: (String) -> Unit, ime: ImeAction, onDone: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ink.copy(alpha = 0.45f), fontSize = 15.sp, modifier = Modifier.width(64.dp))
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = ink, fontSize = 17.sp),
            cursorBrush = SolidColor(AppAccent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ime),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.weight(1f)
        )
    }
}

/** Edit Info's picked cover as plain strings, so it survives a rotation. */
private val PickedArtworkSaver = androidx.compose.runtime.saveable.Saver<PickedArtwork?, ArrayList<String>>(
    save = { picked ->
        when (picked) {
            is PickedArtwork.Choice -> arrayListOf("choice", picked.wholeAlbum.toString(), picked.choice.artworkUrl,
                picked.choice.album ?: " ", picked.choice.artist ?: " ", picked.choice.source)
            is PickedArtwork.Photo -> arrayListOf("photo", picked.wholeAlbum.toString(), picked.uri.toString())
            is PickedArtwork.Original -> arrayListOf("original", picked.wholeAlbum.toString())
            null -> arrayListOf()
        }
    },
    restore = { saved ->
        val whole = saved.getOrNull(1) == "true"
        when (saved.firstOrNull()) {
            "choice" -> PickedArtwork.Choice(com.abn3li.telemusic.repository.ArtworkChoice(saved[2],
                saved[3].takeIf { it != " " }, saved[4].takeIf { it != " " }, saved[5]), whole)
            "photo" -> PickedArtwork.Photo(android.net.Uri.parse(saved[2]), whole)
            "original" -> PickedArtwork.Original(whole)
            else -> null
        }
    }
)
