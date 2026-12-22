package com.zirakusa.filem.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.Progress
import com.zirakusa.filem.ui.theme.FilemColors
import kotlinx.coroutines.delay

/** Copy, move, compress or extract running: how far («3 de 10 · 12 MB»), a bar, and «Cancelar» (what is done stays). */
@Composable fun JobDialog(progress: Progress, onCancel: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(progress) { while (true) { delay(200); tick++ } }
    // A copy of the numbers, taken again on every tick (the job writes them from another thread).
    val counts = remember(tick) { Triple(progress.items, progress.totalItems, progress.bytes) }
    val fraction = remember(tick) { progress.fraction }
    AlertDialog({}, containerColor = FilemColors.Scrim, modifier = Modifier.testTag("job"),
        title = { Text(stringResource(R.string.job_working)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (fraction != null) LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth(), color = FilemColors.Accent, trackColor = FilemColors.Track)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = FilemColors.Accent, trackColor = FilemColors.Track)
                Text(stringResource(R.string.job_progress, counts.first, counts.second, FileRules.size(counts.third)), color = FilemColors.Muted)
            }
        },
        confirmButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } })
}
