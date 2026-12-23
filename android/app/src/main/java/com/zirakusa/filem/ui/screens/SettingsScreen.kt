package com.zirakusa.filem.ui.screens

import androidx.compose.material3.*
import com.zirakusa.familia.hub.HubIpc
import androidx.compose.foundation.layout.*
import com.zirakusa.filem.IconCard
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.filem.R
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.theme.FilemColors
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.zirakusa.familia.ui.FamiliaPage
import com.zirakusa.familia.ui.FamiliaPageScreen
import com.zirakusa.familia.ui.FamiliaSettingsRows
import com.zirakusa.familia.ui.FamiliaMcp
import com.zirakusa.familia.ui.LookPage
import com.zirakusa.familia.ui.AccentChoices

/**
 * Ajustes: hidden files, then the family's settings from Stone (module `familia`): Temas y personalización (Filem's
 * green or «Mío», letter size, icon), Pantalla inmersiva, Idioma, Conexión IPC con Gateway Hub, Opiniones y sugerencias and
 * Sobre Filem.
 */
@Composable fun SettingsScreen(state: FilesState, openArka: () -> Unit) {
    var page by rememberSaveable { mutableStateOf<FamiliaPage?>(null) }
    LaunchedEffect(state.openHub) { if (state.openHub) { page = FamiliaPage.HUB; state.openHub = false } }
    LaunchedEffect(Unit) { HubIpc.refresh() }
    page?.let { shown ->
        FamiliaPageScreen(shown, { page = it }) {
            LookPage(theme = null, accent = { AccentChoices(listOf(FilemColors.Green), listOf(stringResource(R.string.accent_green)), 0) {} },
                icon = { IconCard(FilemColors.Card, FilemColors.Text, FilemColors.Muted, FilemColors.Accent) }, onReset = {})
        }
        return
    }
    Column(Modifier.fillMaxSize().background(FilemColors.Background).verticalScroll(rememberScrollState())) {
        TopBar(stringResource(R.string.settings), { state.back() }, stringResource(R.string.back))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.show_hidden), fontSize = 18.sp, color = FilemColors.Text)
                    Text(stringResource(R.string.show_hidden_hint), color = FilemColors.Muted)
                }
                Switch(state.showHidden, state::setHidden)
            }
        }
        val mcp = stringResource(if (HubIpc.enabled) com.zirakusa.familia.R.string.familia_hub_status_on else R.string.mcp_status_off)
        Column(Modifier.padding(16.dp)) { FamiliaSettingsRows({ page = it }, FamiliaMcp(HubIpc.enabled, mcp, ipc = true) { page = FamiliaPage.HUB }) }
    }
}

@Composable private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(FilemColors.Card).then(modifier).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
