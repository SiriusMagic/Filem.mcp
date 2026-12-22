package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.Sort
import com.zirakusa.filem.data.SortBy
import com.zirakusa.filem.data.ZipRules
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.familia.ui.FamiliaFieldError

/**
 * «Carpeta nueva» / «Cambiar nombre»: one field, the button only works with a valid name, and why not right under the
 * field ([taken]: the names already in that folder). An empty field says nothing until the person has typed.
 */
@Composable fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, taken: List<String> = emptyList(),
    onDone: (String) -> Unit) {
    val form = rememberNameForm(initial, taken)
    AlertDialog(onDismiss, shape = RoundedCornerShape(28.dp), containerColor = FilemColors.Scrim,
        title = { Text(title, fontSize = 26.sp) },
        text = { NameField(form) { if (form.valid) onDone(form.text) } },
        confirmButton = { Button({ onDone(form.text) }, enabled = form.valid) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
    LaunchedEffect(Unit) { runCatching { form.focus.requestFocus() } }
}

/** «Comprimir en ZIP»: the proposed name («Fotos.zip», or «Archivos.zip» for several), editable before it starts. */
@Composable fun CompressDialog(names: List<String>, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val proposed = ZipRules.proposedName(names, stringResource(R.string.archive_many))
    val form = rememberNameForm(proposed, emptyList())
    AlertDialog(onDismiss, shape = RoundedCornerShape(28.dp), containerColor = FilemColors.Scrim,
        title = { Text(stringResource(R.string.compress_title), fontSize = 24.sp) },
        text = { NameField(form) { if (form.issue == null) onDone(form.text.trim()) } },
        confirmButton = { Button({ onDone(form.text.trim()) }, enabled = form.issue == null) { Text(stringResource(R.string.compress)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** What the name field holds: the text (name selected without its extension), whether the person has typed yet. */
@Stable class NameForm(val initial: String, taken: List<String>) {
    var value by mutableStateOf(TextFieldValue(initial, TextRange(0, initial.lastIndexOf('.').takeIf { it > 0 } ?: initial.length)))
    var typed by mutableStateOf(false)
    var taken by mutableStateOf(taken)
    val focus = FocusRequester()
    val text: String get() = value.text
    val issue: String? get() = FileRules.nameIssue(value.text, initial, taken)
    val valid: Boolean get() = issue == null && value.text.trim() != initial
}

@Composable fun rememberNameForm(initial: String, taken: List<String>): NameForm =
    remember(initial) { NameForm(initial, taken) }.also { it.taken = taken }

/** The name box and, right under it, why that name can't be used. An empty box says nothing until the person types. */
@Composable fun NameField(form: NameForm, onDone: () -> Unit) {
    val error = nameIssueText(form.issue?.takeIf { it != "EMPTY" || form.typed })
    Column {
        OutlinedTextField(form.value, { if (it.text != form.value.text) form.typed = true; form.value = it },
            Modifier.fillMaxWidth().focusRequester(form.focus),
            singleLine = true, isError = error != null,
            placeholder = { Text(stringResource(R.string.folder_name_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }))
        FamiliaFieldError(error)
        if (error == null && FileRules.hiddenName(form.text)) Text(stringResource(R.string.name_hidden), color = FilemColors.Muted, fontSize = 13.sp)
    }
}

/** What is wrong with a name, in the person's words ([FileRules.nameIssue]'s code), or null. */
@Composable private fun nameIssueText(code: String?): String? = when (code) {
    null -> null
    "EMPTY" -> stringResource(R.string.name_empty)
    "TOO_LONG" -> pluralStringResource(R.plurals.name_too_long, FileRules.NAME_MAX, FileRules.NAME_MAX)
    "RESERVED" -> stringResource(R.string.name_reserved)
    "TAKEN" -> stringResource(R.string.name_taken)
    else -> stringResource(R.string.name_bad_character)
}

@Composable fun SortDialog(current: Sort, onDismiss: () -> Unit, onPick: (Sort) -> Unit) {
    val options = listOf(Sort(SortBy.NAME) to R.string.sort_name_az, Sort(SortBy.NAME, true) to R.string.sort_name_za,
        Sort(SortBy.DATE, true) to R.string.sort_newest, Sort(SortBy.DATE) to R.string.sort_oldest,
        Sort(SortBy.SIZE, true) to R.string.sort_largest, Sort(SortBy.SIZE) to R.string.sort_smallest, Sort(SortBy.TYPE) to R.string.sort_type)
    AlertDialog(onDismiss, containerColor = FilemColors.Scrim, title = { Text(stringResource(R.string.sort_by)) },
        text = {
            Column {
                options.forEach { (sort, label) ->
                    Row(Modifier.fillMaxWidth().selectable(sort == current) { onPick(sort) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(sort == current, null)
                        Text(stringResource(label), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable fun InfoDialog(item: FileItem, onDismiss: () -> Unit) = AlertDialog(onDismiss, containerColor = FilemColors.Scrim,
    title = { Text(item.name) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.info_location, "/" + FileRules.parent(item.path)))
            if (item.isDir) Text(stringResource(R.string.info_items, item.children))
            else Text(stringResource(R.string.info_size, FileRules.size(item.size)))
            Text(stringResource(R.string.info_modified, friendlyDate(item.modified)))
        }
    },
    confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } })

@Composable fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    AlertDialog(onDismiss, containerColor = FilemColors.Scrim, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirm, color = FilemColors.Danger) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
