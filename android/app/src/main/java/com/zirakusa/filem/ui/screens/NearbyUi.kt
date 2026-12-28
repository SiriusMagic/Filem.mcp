package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.theme.FilemColors

/** The share button of the selection: another app, or another phone (that one takes folders too). */
@Composable fun ShareButton(actions: Actions, selected: () -> List<String>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ if (actions.canSend) open = true else actions.share(selected()) }) {
            Icon(Icons.Outlined.Share, stringResource(R.string.share), tint = FilemColors.Text)
        }
        DropdownMenu(open, { open = false }, containerColor = FilemColors.Scrim) {
            DropdownMenuItem({ Text(stringResource(R.string.share_app)) }, { open = false; actions.share(selected()) })
            DropdownMenuItem({ Text(stringResource(R.string.nearby_send)) }, { open = false; actions.send(selected()) })
        }
    }
}

/** Stone Drop is not on this phone, or the one there is not ours ([foreign]): what to do. */
@Composable fun DropNeeded(foreign: Boolean, onStore: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss, shape = RoundedCornerShape(28.dp), containerColor = FilemColors.Scrim,
        title = { Text(stringResource(if (foreign) R.string.nearby_foreign_title else R.string.nearby_missing_title), fontSize = 24.sp) },
        text = { Text(stringResource(if (foreign) R.string.nearby_foreign_text else R.string.nearby_missing_text), color = FilemColors.Muted) },
        confirmButton = { Button(onStore) { Text(stringResource(R.string.nearby_store)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}
