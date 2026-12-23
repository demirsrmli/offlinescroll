package dev.offlinescroll.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.offlinescroll.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LegalPage(page: String, turkish: Boolean, onNavigate: (String?) -> Unit, onOpen: (String) -> Unit) {
    val title = when (page) {
        "privacy" -> R.string.privacy_policy
        "dmSans" -> R.string.dm_sans
        "mit" -> R.string.mit_license
        "apache" -> R.string.apache_license
        "notices" -> R.string.third_party_notices
        else -> R.string.licenses
    }
    val parent = if (page == "licenses" || page == "privacy") null else "licenses"
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(stringResource(title)) {
            IconAction(R.drawable.ic_back, stringResource(R.string.back)) { onNavigate(parent) }
        }
        if (page == "licenses") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ListRow(stringResource(R.string.dm_sans), stringResource(R.string.ofl_license)) { onNavigate("dmSans") }
                ListRow(stringResource(R.string.third_party_notices)) { onNavigate("notices") }
                ListRow(stringResource(R.string.apache_license)) { onNavigate("apache") }
                ListRow(stringResource(R.string.mit_license)) { onNavigate("mit") }
            }
        } else {
            val asset = when (page) {
                "dmSans" -> "licenses/DM-Sans-OFL.txt"
                "apache" -> "licenses/Apache-2.0.txt"
                "mit" -> "licenses/MIT.txt"
                "notices" -> "licenses/NOTICES.txt"
                else -> if (turkish) "privacy-tr.txt" else "privacy.txt"
            }
            val context = LocalContext.current
            val body by produceState<String?>(null, asset) {
                value = withContext(Dispatchers.IO) {
                    runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }.getOrNull()
                }
            }
            key(asset) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    if (page == "dmSans") Text(stringResource(R.string.ofl_license), style = MaterialTheme.typography.titleMedium)
                    body?.let { Text(it, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
                    if (page == "dmSans") TextButton(onClick = { onOpen("https://github.com/googlefonts/dm-fonts") }) {
                        Text(stringResource(R.string.view_font_source))
                    }
                }
            }
        }
    }
}
