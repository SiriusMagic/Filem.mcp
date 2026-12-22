package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.CleanKind
import com.zirakusa.filem.data.CleanupRules
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.components.SegmentBar
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaEmptyState
import com.zirakusa.familia.ui.FamiliaSkeletonList

/**
 * «Archivos grandes», «Archivos antiguos» and «Duplicados»: tap to mark, then «A la Papelera» (with a confirmation).
 * Nothing is deleted for good here; in «Duplicados» one copy of each group always stays (the state refuses the last).
 */
@Composable fun CleanScreen(state: FilesState, actions: Actions, kind: CleanKind) {
    var confirming by remember { mutableStateOf(false) }
    val title = stringResource(when (kind) { CleanKind.LARGE -> R.string.clean_large; CleanKind.OLD -> R.string.clean_old; CleanKind.DUPLICATES -> R.string.clean_dupes })
    val marked = state.items.filter { it.path in state.selection }
    Column(Modifier.fillMaxSize().background(FilemColors.Background)) {
        TopBar(title, { state.back() }, stringResource(R.string.back)) {
            if (state.items.isNotEmpty()) TextButton(state::selectAll) {
                Text(stringResource(if (kind == CleanKind.DUPLICATES) R.string.dupes_extras else R.string.select_all), color = FilemColors.Accent)
            }
        }
        if (state.loading) SegmentBar(null, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), height = 4.dp, color = FilemColors.Accent, track = FilemColors.Track)
        when (kind) {
            CleanKind.LARGE -> Choices(CleanupRules.LARGE_CHOICES, state.largeMb, { stringResource(R.string.mb_choice, it) }, state::chooseLargeMb)
            CleanKind.OLD -> Choices(CleanupRules.OLD_CHOICES, state.oldDays, { pluralStringResource(R.plurals.days_choice, it, it) }, state::chooseOldDays)
            CleanKind.DUPLICATES -> Unit
        }
        Text(stringResource(if (kind == CleanKind.DUPLICATES) R.string.dupes_hint else R.string.clean_hint),
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = FilemColors.Muted, fontSize = 14.sp)
        Box(Modifier.weight(1f)) {
            when {
                state.items.isEmpty() && state.loading -> FamiliaSkeletonList(avatar = 56.dp)
                state.items.isEmpty() -> FamiliaEmptyState(Icons.Outlined.CleaningServices, stringResource(R.string.clean_none), stringResource(R.string.clean_none_text))
                kind == CleanKind.DUPLICATES -> LazyColumn(Modifier.fillMaxSize().testTag("clean_list")) {
                    state.dupes.forEach { group ->
                        item(key = "h" + group.hash) {
                            Text(pluralStringResource(R.plurals.dupes_group, group.files.size, group.files.size, FileRules.size(group.size)),
                                Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp), color = FilemColors.Accent, fontSize = 15.sp)
                        }
                        items(group.files, key = { group.hash + it.path }) { Row(state, actions, it) }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize().testTag("clean_list")) { items(state.items, key = { it.path }) { Row(state, actions, it) } }
            }
        }
        if (marked.isNotEmpty()) Button({ confirming = true }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = FilemColors.Fab, contentColor = FilemColors.OnFab)) {
            Text(pluralStringResource(R.plurals.trash_selected, marked.size, marked.size, FileRules.size(CleanupRules.total(marked))))
        }
    }
    if (confirming) ConfirmDialog(pluralStringResource(R.plurals.trash_title, marked.size, marked.size), stringResource(R.string.trash_text),
        stringResource(R.string.move_to_trash), { confirming = false }) { state.trashSelected(); confirming = false }
}

/** Always in «marking» mode: a tap marks or unmarks, a long press opens the file. */
@Composable private fun Row(state: FilesState, actions: Actions, item: FileItem) =
    FileRow(item, state.store.root, item.path in state.selection, true, { state.toggle(item) }, { actions.open(item) },
        detail = "/" + FileRules.parent(item.path) + " • " + subtitle(item)) {}

@Composable private fun Choices(values: List<Int>, current: Int, label: @Composable (Int) -> String, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { v -> FilterChip(v == current, { onPick(v) }, { Text(label(v)) }) }
    }
}
