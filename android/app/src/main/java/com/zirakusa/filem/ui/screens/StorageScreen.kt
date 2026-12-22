package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.CleanKind
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.components.SegmentBar
import com.zirakusa.filem.ui.theme.FilemColors

/** The typed categories of the bar, in their «Navegador» colours (places overlap them, so they are left out). */
private val parts = listOf(Category.IMAGES to FilemColors.CatBlue, Category.VIDEOS to FilemColors.CatPurple,
    Category.AUDIO to FilemColors.CatRed, Category.DOCUMENTS to FilemColors.CatYellow, Category.APPS to FilemColors.CatGreen,
    Category.ZIPS to FilemColors.CatSky)

/** «Almacenamiento»: one bar with what takes the space, its legend, and the «Liberar espacio» lists. */
@Composable fun StorageScreen(state: FilesState) {
    val (free, total) = state.space
    val used = total - free
    val typed = parts.map { (c, color) -> Triple(c, color, state.breakdown[c]?.first ?: 0L) }
    val other = maxOf(0L, used - typed.sumOf { it.third })
    Column(Modifier.fillMaxSize().background(FilemColors.Background)) {
        TopBar(stringResource(R.string.storage), { state.back() }, stringResource(R.string.back))
        if (state.loading) SegmentBar(null, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), height = 4.dp, color = FilemColors.Accent, track = FilemColors.Track)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Card {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(FileRules.size(used), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = FilemColors.Text)
                    Text(" / " + FileRules.size(total), Modifier.padding(start = 4.dp, bottom = 4.dp), color = FilemColors.Muted)
                }
                Row(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(14.dp).clip(CircleShape).background(FilemColors.Track).testTag("storage_bar")) {
                    (typed.map { it.second to it.third } + (FilemColors.Muted to other)).forEach { (color, bytes) ->
                        if (total > 0 && bytes > 0) Box(Modifier.weight(bytes.toFloat() / total).fillMaxHeight().background(color))
                    }
                    if (free > 0 && total > 0) Spacer(Modifier.weight(free.toFloat() / total))
                }
                typed.forEach { (c, color, bytes) -> Legend(color, stringResource(categoryNames.getValue(c)), bytes) }
                Legend(FilemColors.Muted, stringResource(R.string.storage_other), other)
                Legend(FilemColors.Track, stringResource(R.string.storage_free), free)
            }
            Text(stringResource(R.string.free_up), Modifier.padding(start = 24.dp, top = 22.dp, bottom = 6.dp), fontSize = 15.sp, color = FilemColors.Muted)
            Card(padded = false) {
                fun count(kind: CleanKind) = state.cleanTotals[kind]
                Suggestion(Icons.Outlined.Inventory2, stringResource(R.string.clean_large), stringResource(R.string.clean_large_sub, state.largeMb),
                    count(CleanKind.LARGE)) { state.go(Screen.Clean(CleanKind.LARGE)) }
                Suggestion(Icons.Outlined.History, stringResource(R.string.clean_old), pluralStringResource(R.plurals.clean_old_sub, state.oldDays, state.oldDays),
                    count(CleanKind.OLD)) { state.go(Screen.Clean(CleanKind.OLD)) }
                Suggestion(Icons.Outlined.FileCopy, stringResource(R.string.clean_dupes), stringResource(R.string.clean_dupes_sub), null) {
                    state.go(Screen.Clean(CleanKind.DUPLICATES))
                }
                Suggestion(Icons.Outlined.Delete, stringResource(R.string.recently_deleted), "",
                    state.trash.size.let { n -> state.trash.sumOf { it.size } to n }) { state.go(Screen.Trash) }
            }
        }
    }
}

@Composable private fun Card(padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(FilemColors.Card).padding(if (padded) 20.dp else 0.dp), content = content)

@Composable private fun Legend(color: Color, name: String, bytes: Long) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Text(name, Modifier.weight(1f).padding(start = 12.dp), color = FilemColors.Text)
        Text(FileRules.size(bytes), color = FilemColors.Muted)
    }
}

/** One «Liberar espacio» list: what it is and, once counted, how much it takes ([total]: bytes and files). */
@Composable private fun Suggestion(icon: ImageVector, title: String, sub: String, total: Pair<Long, Int>?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(FilemColors.Tile), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = FilemColors.Accent)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, fontSize = 17.sp, color = FilemColors.Text)
            Text(listOfNotNull(sub.ifEmpty { null }, total?.let { (bytes, n) -> pluralStringResource(R.plurals.clean_count, n, n, FileRules.size(bytes)) })
                .joinToString(" · "),
                fontSize = 13.sp, color = FilemColors.Muted)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = FilemColors.Muted)
    }
}
