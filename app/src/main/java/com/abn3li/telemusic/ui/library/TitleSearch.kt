package com.abn3li.telemusic.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.ui.theme.MenuIcons

/** Searching inside a page from its title bar: the button opens a field in the title's place. */
internal class TitleSearch(text: String, open: Boolean) {
    var text by mutableStateOf(text)
    var open by mutableStateOf(open)
    fun close() { text = ""; open = false }
}

/** Kept when the page is left and come back to. The phone's Back closes the search first. */
@Composable
internal fun rememberTitleSearch(): TitleSearch {
    val search = rememberSaveable(saver = listSaver(save = { listOf(it.text, it.open) },
        restore = { TitleSearch(it[0] as String, it[1] as Boolean) })) { TitleSearch("", false) }
    if (search.open) BackHandler { search.close() }
    return search
}

@Composable
internal fun TitleSearchButton(search: TitleSearch, title: String) =
    LibraryHeaderButton(MenuIcons.Search, "Search in $title") { search.open = true }

/** What takes the title's place while [TitleSearch.open]; null leaves the title there. */
internal fun TitleSearch.bar(title: String): (@Composable RowScope.() -> Unit)? = if (!open) null else { {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    LibrarySearchField(text, "Search in $title", { text = it }, Modifier.weight(1f), inBar = true, focus = focus)
    Text("Cancel", color = AppAccent, fontSize = 17.sp, maxLines = 1,
        modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp))
} }
