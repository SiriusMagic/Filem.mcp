package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.ZipRules
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaEmptyState
import com.zirakusa.familia.ui.FamiliaErrorState
import com.zirakusa.familia.ui.FamiliaSkeletonGrid
import com.zirakusa.familia.ui.FamiliaSkeletonList

/**
 * The files of a folder, a category or a search: list or grid, tap to open, long press to select, ⋮ for one item. While
 * the first files load, their silhouette; with none, [empty]; if they could not be read, what happened with Volver and
 * Reintentar ([onRetry]).
 */
@Composable fun Listing(state: FilesState, actions: Actions, modifier: Modifier = Modifier,
    empty: @Composable () -> Unit = { FolderEmpty() }, onRetry: () -> Unit = state::refresh, header: @Composable () -> Unit = {}) {
    var renaming by remember { mutableStateOf<FileItem?>(null) }
    var info by remember { mutableStateOf<FileItem?>(null) }
    var compressing by remember { mutableStateOf<FileItem?>(null) }
    var trashing by remember { mutableStateOf<FileItem?>(null) }
    /** «Cambiar nombre» that changes the extension: the item and the new name, waiting for «Cambiar». */
    var extension by remember { mutableStateOf<Pair<FileItem, String>?>(null) }
    val selecting = state.selection.isNotEmpty()
    val click: (FileItem) -> Unit = { item ->
        when {
            selecting -> state.toggle(item); item.isDir -> state.open(item)
            else -> actions.open(item) // a ZIP opens «Ver contenido» (MainActivity), unless another app is picking
        }
    }
    if (state.loadFailed) Column(modifier.fillMaxSize()) {
        header()
        FamiliaErrorState({ state.back() }, title = stringResource(R.string.load_failed_title), message = stringResource(R.string.load_failed_text),
            icon = Icons.Outlined.FolderOff, onRetry = onRetry)
    } else if (state.shown.isEmpty() && state.loading) Column(modifier.fillMaxSize()) {
        header()
        if (state.grid) FamiliaSkeletonGrid(Modifier.padding(horizontal = 6.dp), rows = 4) else FamiliaSkeletonList(avatar = 56.dp)
    } else if (state.shown.isEmpty()) Column(modifier.fillMaxSize()) {
        header()
        empty()
    } else if (state.grid) LazyVerticalGrid(GridCells.Adaptive(116.dp), modifier.fillMaxSize().testTag("grid"),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 96.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { header() }
        items(state.shown, key = { it.path }) { item ->
            FileTile(item, state.store.root, item.path in state.selection, selecting, { click(item) }, { state.toggle(item) })
        }
    } else LazyColumn(modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(bottom = 96.dp)) {
        item { header() }
        items(state.shown, key = { it.path }) { item ->
            FileRow(item, state.store.root, item.path in state.selection, selecting, { click(item) }, { state.toggle(item) }) {
                ItemMenu(item, state, actions, onRename = { renaming = item }, onInfo = { info = item }, onCompress = { compressing = item }, onTrash = { trashing = item })
            }
        }
    }
    renaming?.let { item ->
        NameDialog(stringResource(R.string.rename), item.name, stringResource(R.string.rename), { renaming = null }, state.names) {
            if (!item.isDir && FileRules.extensionChanged(item.name, it)) extension = item to it else state.rename(item, it)
            renaming = null
        }
    }
    extension?.let { (item, name) ->
        val none = stringResource(R.string.no_extension)
        fun ext(n: String) = n.substringAfterLast('.', "").takeIf { n.lastIndexOf('.') > 0 }?.let { ".$it" } ?: none
        ConfirmDialog(stringResource(R.string.rename_ext_title), stringResource(R.string.rename_ext_text, ext(item.name), ext(name.trim())),
            stringResource(R.string.rename_ext_ok), { extension = null }) { state.rename(item, name); extension = null }
    }
    compressing?.let { item -> CompressDialog(listOf(item.name), { compressing = null }) { state.compress(listOf(item.path), it); compressing = null } }
    info?.let { InfoDialog(it) { info = null } }
    trashing?.let { item ->
        ConfirmDialog(pluralStringResource(R.plurals.trash_title, 1, 1), stringResource(R.string.trash_text),
            stringResource(R.string.move_to_trash), { trashing = null }) { state.trashSelected(listOf(item.path)); trashing = null }
    }
}

/** An empty folder: what goes here and, where a folder can be made, the button for it. */
@Composable fun FolderEmpty(onNewFolder: (() -> Unit)? = null) = FamiliaEmptyState(Icons.Outlined.FolderOpen,
    stringResource(R.string.empty_folder), stringResource(R.string.empty_folder_text),
    actionLabel = stringResource(R.string.new_folder).takeIf { onNewFolder != null }, onAction = onNewFolder)

@Composable private fun ItemMenu(item: FileItem, state: FilesState, actions: Actions, onRename: () -> Unit, onInfo: () -> Unit,
    onCompress: () -> Unit, onTrash: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options), tint = FilemColors.Text) }
        DropdownMenu(open, { open = false }, containerColor = FilemColors.Scrim) {
            @Composable fun entry(label: Int, action: () -> Unit) =
                DropdownMenuItem({ Text(stringResource(label)) }, { open = false; action() })
            entry(R.string.open) { if (item.isDir) state.open(item) else actions.open(item) }
            entry(R.string.rename, onRename)
            entry(R.string.copy_to) { state.copy(listOf(item.path), move = false) }
            entry(R.string.move_to) { state.copy(listOf(item.path), move = true) }
            entry(if (item.path in state.starred) R.string.unstar else R.string.star) { state.star(item) }
            if (!item.isDir) entry(R.string.share) { actions.share(listOf(item.path)) }
            if (actions.canSend) entry(R.string.nearby_send) { actions.send(listOf(item.path)) }
            entry(R.string.compress, onCompress)
            if (ZipRules.opens(item.name)) {
                entry(R.string.view_contents) { state.go(Screen.Archive(item.path)) }
                entry(R.string.extract_here) { state.extract(item.path) }
            }
            entry(R.string.details, onInfo)
            entry(R.string.move_to_trash, onTrash) // asks first, like the selection bar
        }
    }
}
