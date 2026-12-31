package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import com.zirakusa.filem.ui.components.SegmentBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaEmptyState

/** One folder of the storage. Also used for a category, «Destacados» and search results ([title] given, no FAB). */
@Composable fun BrowserScreen(state: FilesState, actions: Actions, title: String? = null) {
    var newFolder by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var trashing by remember { mutableStateOf(false) }
    var compressing by remember { mutableStateOf(false) }
    val path = (state.screen as? Screen.Browse)?.path
    val storage = stringResource(R.string.internal_storage)
    Box(Modifier.fillMaxSize().background(FilemColors.Background)) {
        Column(Modifier.fillMaxSize()) {
            if (state.selection.isNotEmpty()) SelectionBar(state, actions, { compressing = true }) { trashing = true }
            else TopBar(title ?: path?.substringAfterLast('/')?.ifEmpty { storage } ?: storage, { state.back() }, stringResource(R.string.back)) {
                if (path != null) IconButton({ state.go(Screen.Search(path)) }) {
                    Icon(Icons.Outlined.Search, stringResource(if (path.isEmpty()) R.string.search else R.string.search_here), tint = FilemColors.Text)
                }
                IconButton(state::toggleGrid) {
                    Icon(if (state.grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                        stringResource(if (state.grid) R.string.view_list else R.string.view_grid), tint = FilemColors.Text)
                }
                Overflow(onSelectAll = state::selectAll, onSort = { sorting = true }, onNewFolder = { newFolder = true }.takeIf { path != null })
            }
            if (state.loading) SegmentBar(null, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), height = 4.dp, color = FilemColors.Accent, track = FilemColors.Track)
            Listing(state, actions, Modifier.weight(1f), empty = { EmptyHere(state.screen, title) { newFolder = true } }) {
                if (path != null) Breadcrumb(path, storage) { state.go(Screen.Browse(it)) }
                if ((state.screen as? Screen.CategoryList)?.category == Category.RECEIVED) Sources(state.receivedSource, state::filterReceived)
            }
            state.clip?.let { clip ->
                Row(Modifier.fillMaxWidth().background(FilemColors.Bar).navigationBarsPadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(pluralStringResource(if (clip.move) R.plurals.moving else R.plurals.copying, clip.paths.size, clip.paths.size),
                        Modifier.weight(1f), color = FilemColors.Text)
                    TextButton({ state.clip = null }) { Text(stringResource(R.string.cancel), color = FilemColors.Text) }
                    Button(state::paste, enabled = path != null) { Text(stringResource(R.string.paste_here)) }
                }
            }
        }
        if (path != null && state.clip == null && state.selection.isEmpty()) FloatingActionButton({ newFolder = true },
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
            containerColor = FilemColors.Fab, contentColor = FilemColors.OnFab) {
            Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder))
        }
    }
    if (newFolder) NameDialog(stringResource(R.string.new_folder), "", stringResource(R.string.create_folder), { newFolder = false }, state.names) {
        state.createFolder(it); newFolder = false
    }
    if (compressing) {
        val names = state.items.filter { it.path in state.selection }.map { it.name }
        CompressDialog(names, { compressing = false }) { state.compress(state.selection, it); compressing = false }
    }
    if (sorting) SortDialog(state.sort, { sorting = false }) { state.sortBy(it); sorting = false }
    if (trashing) ConfirmDialog(pluralStringResource(R.plurals.trash_title, state.selection.size, state.selection.size),
        stringResource(R.string.trash_text), stringResource(R.string.move_to_trash), { trashing = false }) {
        state.trashSelected(); trashing = false
    }
}

/** Nothing here: a folder (with «Carpeta nueva»), a category with no files of its type, or no favourites yet. */
@Composable private fun EmptyHere(screen: Screen, title: String?, onNewFolder: () -> Unit) = when (screen) {
    is Screen.CategoryList -> FamiliaEmptyState(Icons.Outlined.SearchOff, stringResource(R.string.empty_category, title.orEmpty()),
        stringResource(R.string.empty_category_text))
    Screen.Starred -> FamiliaEmptyState(Icons.Outlined.StarOutline, stringResource(R.string.empty_favorites),
        stringResource(R.string.empty_favorites_text, stringResource(R.string.star)))
    else -> FolderEmpty(onNewFolder)
}

@Composable private fun Overflow(onSelectAll: () -> Unit, onSort: () -> Unit, onNewFolder: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options), tint = FilemColors.Text) }
        DropdownMenu(open, { open = false }, containerColor = FilemColors.Scrim) {
            DropdownMenuItem({ Text(stringResource(R.string.select_all)) }, { open = false; onSelectAll() })
            DropdownMenuItem({ Text(stringResource(R.string.sort_by)) }, { open = false; onSort() })
            if (onNewFolder != null) DropdownMenuItem({ Text(stringResource(R.string.add_new_folder)) }, { open = false; onNewFolder() })
        }
    }
}

/** «Almacenamiento interno › Download › Fotos», each part tappable. */
@Composable private fun Breadcrumb(path: String, storage: String, go: (String) -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(storage, Modifier.clickable { go("") }, color = FilemColors.Accent, fontSize = 17.sp)
        parts.forEachIndexed { i, part ->
            Icon(Icons.Outlined.ChevronRight, null, tint = FilemColors.Muted)
            Text(part, Modifier.clickable { go(parts.take(i + 1).joinToString("/")) }, color = FilemColors.Accent, fontSize = 17.sp)
        }
    }
}

/** «Recibido»: Todo, WhatsApp, Telegram, Bluetooth or Descargas. */
@Composable private fun Sources(current: String?, onPick: (String?) -> Unit) {
    val labels = mapOf("whatsapp" to R.string.source_whatsapp, "telegram" to R.string.source_telegram,
        "bluetooth" to R.string.source_bluetooth, "downloads" to R.string.source_downloads)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(current == null, { onPick(null) }, { Text(stringResource(R.string.source_all)) })
        FileRules.RECEIVED_SOURCES.forEach { s -> FilterChip(current == s, { onPick(s) }, { Text(stringResource(labels.getValue(s))) }) }
    }
}

@Composable private fun SelectionBar(state: FilesState, actions: Actions, onCompress: () -> Unit, onTrash: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(FilemColors.Bar).statusBarsPadding().height(72.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton({ state.selection = emptySet() }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = FilemColors.Text) }
        Text(pluralStringResource(R.plurals.selected, state.selection.size, state.selection.size), Modifier.weight(1f),
            fontSize = 18.sp, color = FilemColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ShareButton(actions) { state.selection.toList() }
        IconButton({ state.copy(move = false) }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_to), tint = FilemColors.Text) }
        IconButton({ state.copy(move = true) }) { Icon(Icons.Outlined.DriveFileMove, stringResource(R.string.move_to), tint = FilemColors.Text) }
        IconButton(onCompress) { Icon(Icons.Outlined.FolderZip, stringResource(R.string.compress), tint = FilemColors.Text) }
        IconButton(onTrash) { Icon(Icons.Outlined.Delete, stringResource(R.string.move_to_trash), tint = FilemColors.Text) }
        if (actions.pickMany) IconButton({ actions.pick(state.selection.toList()) }) {
            Icon(Icons.Outlined.Check, stringResource(R.string.pick_done), tint = FilemColors.Accent)
        }
    }
}
