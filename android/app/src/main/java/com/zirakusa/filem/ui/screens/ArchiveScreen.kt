package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.ZipRules
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.components.SegmentBar
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaEmptyState
import com.zirakusa.familia.ui.FamiliaErrorState

/** «Ver contenido»: the folders and files inside a ZIP, 7z or TAR, without extracting them, and «Extraer» (to a new folder). */
@Composable fun ArchiveScreen(state: FilesState, screen: Screen.Archive) {
    val name = screen.path.substringAfterLast('/')
    val nodes = ZipRules.level(state.archive, screen.inside)
    val unsafe = state.archive.count { !it.safe }
    Column(Modifier.fillMaxSize().background(FilemColors.Background)) {
        TopBar(if (screen.inside.isEmpty()) name else screen.inside.substringAfterLast('/'), { state.back() }, stringResource(R.string.back)) {
            if (!state.loadFailed && state.archive.isNotEmpty()) TextButton({ state.extract(screen.path) }) {
                Text(stringResource(R.string.extract), color = FilemColors.Accent)
            }
        }
        if (state.loading) SegmentBar(null, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), height = 4.dp, color = FilemColors.Accent, track = FilemColors.Track)
        if (screen.inside.isNotEmpty()) Text("$name › " + screen.inside.replace("/", " › "), Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            color = FilemColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (unsafe > 0) Text(pluralStringResource(R.plurals.archive_unsafe, unsafe, unsafe), Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            color = FilemColors.Danger, fontSize = 14.sp)
        when {
            state.loadFailed -> FamiliaErrorState({ state.back() }, title = stringResource(R.string.archive_failed),
                message = stringResource(R.string.archive_failed_text), icon = Icons.Outlined.FolderZip, onRetry = state::refresh)
            nodes.isEmpty() && !state.loading -> FamiliaEmptyState(Icons.Outlined.FolderZip, stringResource(R.string.archive_empty),
                stringResource(R.string.archive_empty_text), Modifier.weight(1f))
            else -> LazyColumn(Modifier.weight(1f).testTag("archive")) {
                items(nodes, key = { it.path }) { node ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = node.isDir) { state.go(Screen.Archive(screen.path, node.path)) }
                        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(FilemColors.Tile), contentAlignment = Alignment.Center) {
                            Icon(if (node.isDir) Icons.Filled.Folder else categoryIcon(FileRules.category(node.name)), null, tint = FilemColors.Folder)
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = FilemColors.Text, fontSize = 17.sp)
                            if (!node.isDir && node.size >= 0) Text(FileRules.size(node.size), color = FilemColors.Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
