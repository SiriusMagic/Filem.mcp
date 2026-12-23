package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.zirakusa.familia.ui.GuardTouches
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.mcp.AskNotes
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.theme.FilemColors

/** At most this many paths of the trash are written out; every other question shows all of its own (50 at most). */
private const val PATHS = 200

/** What the AI asked, whole: every path, how many files and how much, where it goes and the names it will get. Only a tap here does it. */
@Composable fun AskDialog(state: FilesState) {
    val asked = state.asks.shown ?: return
    val c = asked.confirm; val look = asked.look
    Dialog(state.asks::close) {
        GuardTouches()
        Column(Modifier.clip(RoundedCornerShape(28.dp)).background(FilemColors.Scrim).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(AskNotes.title(LocalContext.current, c), fontSize = 20.sp, color = FilemColors.Text)
            Text(pluralStringResource(R.plurals.ask_total, look.files, look.files, FileRules.size(look.bytes)), color = FilemColors.Muted, fontSize = 15.sp)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                look.paths.zip(look.measures).take(PATHS).forEach { (path, m) ->
                    Text(FileRules.plain("/$path"), color = FilemColors.Text, fontSize = 16.sp)
                    if (m.isDir) Text(pluralStringResource(R.plurals.ask_folder, m.files, m.files, FileRules.size(m.bytes)), color = FilemColors.Muted, fontSize = 13.sp)
                }
                if (look.paths.size > PATHS) Text(stringResource(R.string.ask_more, look.paths.size - PATHS), color = FilemColors.Muted)
                look.to?.let { Text(stringResource(if (c.tool == "files_rename") R.string.ask_new_name else R.string.confirm_move_to, FileRules.plain(it)), color = FilemColors.Text, fontSize = 16.sp) }
                look.clashes.forEach { (name, new) -> Text(stringResource(R.string.ask_clash, FileRules.plain(name), FileRules.plain(new)), color = FilemColors.Muted, fontSize = 14.sp) }
                if (c.tool == "files_rename" && FileRules.extensionChanged(look.paths.single().substringAfterLast('/'), look.to.orEmpty().substringAfterLast('/'))) Warn(R.string.ask_extension)
                if (look.to?.let { t -> FileRules.hiddenName(t.substringAfterLast('/')) } == true && c.tool in listOf("files_rename", "files_compress")) Warn(R.string.name_hidden)
                if (c.tool == "files_extract") Warn(R.string.ask_extract_risk)
                if (c.tool == "files_trash_empty") Warn(R.string.ask_forever)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton({ state.asks.decide(false) }, Modifier.weight(1f)) { Text(stringResource(R.string.ask_no), color = FilemColors.Text) }
                TextButton({ state.asks.decide(true) }, Modifier.weight(1f).clip(CircleShape).background(if (c.tool == "files_trash_empty") FilemColors.Danger else FilemColors.Accent)) {
                    Text(stringResource(R.string.confirm), color = FilemColors.OnAccent)
                }
            }
        }
    }
}

@Composable private fun Warn(text: Int) = Text(stringResource(text), color = FilemColors.Danger, fontSize = 14.sp)
