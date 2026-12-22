package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.TrashEntry
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaEmptyState
import com.zirakusa.familia.ui.FamiliaSkeletonList

/** «Papelera»: what Filem (or an AI) deleted, restorable for 30 days. */
@Composable fun TrashScreen(state: FilesState) {
    var emptying by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf<TrashEntry?>(null) }
    var query by remember { mutableStateOf("") }
    val shown = state.trash.filter { query.isBlank() || FileRules.matches(it.name, query) }.sortedByDescending { it.deletedAt }
    Column(Modifier.fillMaxSize().background(FilemColors.Background)) {
        TopBar(stringResource(R.string.trash), { state.back() }, stringResource(R.string.back)) {
            if (state.trash.isNotEmpty()) TextButton({ emptying = true }) { Text(stringResource(R.string.empty_trash), color = FilemColors.Accent) }
        }
        if (state.trash.isEmpty()) {
            // Nothing deleted: say what the bin is for (its silhouette while it is still being read).
            if (state.loading) FamiliaSkeletonList(Modifier.weight(1f), rows = 3, avatar = 0.dp)
            else FamiliaEmptyState(Icons.Outlined.DeleteOutline, stringResource(R.string.trash_none), stringResource(R.string.trash_hint), Modifier.weight(1f))
        } else {
            Text(stringResource(R.string.trash_hint), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), color = FilemColors.Muted)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("trash_search"),
                singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                placeholder = { Text(stringResource(R.string.trash_search)) })
            if (shown.isEmpty()) FamiliaEmptyState(Icons.Outlined.SearchOff, stringResource(R.string.trash_no_match), "", Modifier.weight(1f))
        }
        if (shown.isNotEmpty()) LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.id }) { entry ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(FilemColors.Tile), contentAlignment = Alignment.Center) {
                        Icon(if (entry.isDir) Icons.Filled.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile, null, tint = FilemColors.Folder)
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = FilemColors.Text, fontSize = 17.sp)
                        val left = state.store.daysLeft(entry)
                        Text("/" + FileRules.parent(entry.original) + " • " + friendlyDate(entry.deletedAt) + " • " +
                            pluralStringResource(R.plurals.trash_days_left, left, left), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = FilemColors.Muted, fontSize = 13.sp)
                    }
                    TextButton({ state.restore(entry) }) { Text(stringResource(R.string.restore), color = FilemColors.Accent) }
                    TextButton({ forever = entry }) { Text(stringResource(R.string.delete), color = FilemColors.Danger) }
                }
            }
        }
    }
    if (emptying) ConfirmDialog(stringResource(R.string.empty_trash), stringResource(R.string.forever_text), stringResource(R.string.delete),
        { emptying = false }) { state.emptyTrash(); emptying = false }
    forever?.let { entry ->
        ConfirmDialog(stringResource(R.string.delete_forever_title, entry.name), stringResource(R.string.forever_text),
            stringResource(R.string.delete), { forever = null }) { state.deleteForever(entry); forever = null }
    }
}
