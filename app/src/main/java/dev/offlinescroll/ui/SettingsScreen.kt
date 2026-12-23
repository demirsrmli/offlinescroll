package dev.offlinescroll.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.offlinescroll.AppState
import dev.offlinescroll.BuildConfig
import dev.offlinescroll.R
import dev.offlinescroll.data.Preferences
import dev.offlinescroll.data.Appearance
import androidx.compose.runtime.*

@Composable
fun SettingsScreen(
    state: AppState, onPreferences: (Preferences) -> Unit,
    onSources: () -> Unit, onHidden: () -> Unit, onPrivacy: () -> Unit,
    onLicenses: () -> Unit, onGithub: () -> Unit, onClear: () -> Unit, onLanguage: () -> Unit,
) {
    val preferences = state.preferences
    var appearanceOpen by remember { mutableStateOf(false) }
    val appearanceTitles = listOf(R.string.automatic, R.string.light, R.string.dark)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenTitle(stringResource(R.string.settings)) }
        item { SectionLabel(stringResource(R.string.appearance)) }
        item { ListRow(stringResource(R.string.theme), stringResource(appearanceTitles[preferences.appearance.ordinal])) { appearanceOpen = true } }
        item {
            val language = androidx.compose.ui.platform.LocalConfiguration.current.locales.get(0)?.language
            ListRow(stringResource(R.string.language), stringResource(if (language == "tr") R.string.language_turkish else R.string.language_english), action = onLanguage)
        }
        item { SectionLabel(stringResource(R.string.playback)) }
        item { ToggleRow(stringResource(R.string.auto_next), stringResource(R.string.auto_next_hint), preferences.autoNext) { onPreferences(preferences.copy(autoNext = it)) } }
        item { ToggleRow(stringResource(R.string.default_audio), stringResource(R.string.default_audio_hint), preferences.muted) { onPreferences(preferences.copy(muted = it)) } }
        item { ToggleRow(stringResource(R.string.fill_screen), stringResource(R.string.fit_hint), preferences.fill) { onPreferences(preferences.copy(fill = it)) } }
        item { ToggleRow(stringResource(R.string.low_resource), stringResource(R.string.low_resource_hint), preferences.lowResource) { onPreferences(preferences.copy(lowResource = it)) } }
        if (state.pressure) item { Text(stringResource(R.string.pressure_hint), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium) }
        item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 16.dp)) }
        item { SectionLabel(stringResource(R.string.library)) }
        item { ListRow(stringResource(R.string.manage_sources), icon = R.drawable.ic_folder, action = onSources) }
        item { ListRow(stringResource(R.string.hidden_videos), icon = R.drawable.ic_eye_off, action = onHidden) }
        item { ToggleRow(stringResource(R.string.remember_session), stringResource(R.string.remember_hint), preferences.rememberSession) { onPreferences(preferences.copy(rememberSession = it)) } }
        item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 16.dp)) }
        item { SectionLabel(stringResource(R.string.privacy)) }
        item { Text(stringResource(R.string.privacy_summary), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { ListRow(stringResource(R.string.privacy_policy), action = onPrivacy) }
        item { ListRow(stringResource(R.string.clear_local_data), action = onClear) }
        item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 16.dp)) }
        item { SectionLabel(stringResource(R.string.about)) }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Image(painterResource(R.drawable.logo_light), null, Modifier.size(64.dp))
                Column {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { ListRow(stringResource(R.string.licenses), action = onLicenses) }
        item { ListRow(stringResource(R.string.source_code), stringResource(R.string.external_hint), R.drawable.ic_external, onGithub) }
    }
    if (appearanceOpen) ChoiceDialog(stringResource(R.string.theme), { appearanceOpen = false }) {
        Appearance.entries.forEach { mode ->
            ListRow(stringResource(appearanceTitles[mode.ordinal]),
                icon = if (mode == preferences.appearance) R.drawable.ic_check else null) {
                onPreferences(preferences.copy(appearance = mode))
                appearanceOpen = false
            }
        }
    }
}

@Composable
fun ToggleRow(title: String, hint: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChecked(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChecked, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
    }
}
