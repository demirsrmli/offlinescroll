@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.offlinescroll.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import dev.offlinescroll.AppLanguage
import dev.offlinescroll.data.Appearance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.offlinescroll.AppState
import dev.offlinescroll.AppViewModel
import dev.offlinescroll.MainActivity
import dev.offlinescroll.OfflineScrollApplication
import dev.offlinescroll.R
import dev.offlinescroll.data.Access
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppScreen(model: AppViewModel, onChoose: () -> Unit, onBrowse: () -> Unit, onAndroidSettings: () -> Unit, onClear: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as MainActivity
    val app = activity.application as OfflineScrollApplication
    val language = LocalConfiguration.current.locales.get(0)?.language
    var destination by rememberSaveable { mutableIntStateOf(0) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var sources by rememberSaveable { mutableStateOf(false) }
    var permissionExplanation by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    var externalFallback by rememberSaveable { mutableStateOf(false) }
    var languagePicker by rememberSaveable { mutableStateOf(false) }
    var permissionStep by rememberSaveable { mutableStateOf(false) }
    var confirmedLanguage by remember { mutableStateOf(!AppLanguage.needsConfirmation(context)) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val inFeed = state.preferences.introSeen && destination == 0 && !hidden && document == null
    val feedHasPlayback = inFeed && state.queue.entries.isNotEmpty()
    val darkTheme = state.preferences.appearance == Appearance.DARK
    val darkNav = state.preferences.appearance == Appearance.DARK ||
        state.preferences.appearance == Appearance.AUTOMATIC && inFeed
    val navigationBackground by animateColorAsState(if (darkNav) Mono.Black else Mono.White, label = "navigation background")
    val navigationTint = if (navigationBackground.luminance() > 0.42f) Mono.Ink else Mono.White

    LaunchedEffect(state.message, language) {
        state.message?.let { snackbar.showSnackbar(context.getString(it)); model.consumeMessage() }
    }

    PredictiveBackHandler(document != null || hidden || destination != 0 || permissionStep && !state.preferences.introSeen) { progress ->
        try {
            progress.collect { backProgress = it.progress }
            when (document) {
                "dmSans", "notices", "apache", "mit" -> document = "licenses"
                null -> when {
                    hidden -> hidden = false
                    !state.preferences.introSeen -> permissionStep = false
                    else -> destination = 0
                }
                else -> document = null
            }
        } catch (_: CancellationException) {
            // Canceled gesture keeps the current destination.
        } finally { backProgress = 0f }
    }

    OfflineTheme(darkTheme) {
        val colors = MaterialTheme.colorScheme
        val background = if (feedHasPlayback) Mono.Black else colors.background
        SideEffect {
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            bars.isAppearanceLightStatusBars = background.luminance() > 0.42f
            bars.isAppearanceLightNavigationBars =
                (if (state.preferences.introSeen) navigationBackground else background).luminance() > 0.42f
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = background,
            contentWindowInsets = if (state.preferences.introSeen)
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            else WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (state.preferences.introSeen) Column(Modifier.background(navigationBackground)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                    HorizontalDivider(color = navigationTint.copy(alpha = 0.18f))
                    Row(Modifier.fillMaxWidth()) {
                        val labels = listOf(R.string.feed, R.string.library, R.string.settings)
                        val icons = listOf(R.drawable.ic_feed, R.drawable.ic_library, R.drawable.ic_settings)
                        labels.forEachIndexed { index, label ->
                            val active = index == destination
                            val tint = navigationTint.copy(alpha = if (active) 1f else 0.73f)
                            Column(Modifier.weight(1f).clickable(role = Role.Tab) {
                                destination = index
                                hidden = false
                                document = null
                            }.semantics { selected = active }.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                AppIcon(icons[index], tint = tint)
                                Text(stringResource(label), color = tint, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                Spacer(Modifier.padding(top = 4.dp).width(20.dp).height(2.dp)
                                    .background(if (active) tint else androidx.compose.ui.graphics.Color.Transparent))
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).graphicsLayer {
                val scale = 1f - backProgress.coerceIn(0f, 1f) * 0.035f
                scaleX = scale
                scaleY = scale
            }) {
                when {
                    !state.loaded -> Unit
                    !state.preferences.introSeen && !confirmedLanguage -> LanguageSelection(AppLanguage.suggested(context)) {
                        confirmedLanguage = true
                        AppLanguage.select(activity, it)
                    }
                    !state.preferences.introSeen && !permissionStep -> FirstLaunchWelcome { permissionStep = true }
                    !state.preferences.introSeen -> PermissionStep(
                        onBrowse = onBrowse,
                        onChoose = { model.completeIntro(); onChoose() },
                        onSkip = model::completeIntro,
                        onPrivacy = { document = "privacy" },
                    )
                    document != null -> LegalPage(document.orEmpty(), language == "tr", onNavigate = { document = it },
                        onOpen = { url -> if (!openLink(context, url)) scope.launch { snackbar.showSnackbar(context.getString(R.string.cannot_open_link)) } })
                    hidden -> LibraryScreen(state, app.thumbnails, true, model::filter, {}, { model.flag(it, hidden = false) },
                        { sources = true }, model::retryLibrary, { hidden = false }, model::libraryPage, model::folders)
                    destination == 1 -> LibraryScreen(state, app.thumbnails, false, model::filter,
                        { model.play(it); destination = 0 }, {}, { sources = true }, model::retryLibrary, {}, model::libraryPage, model::folders)
                    destination == 2 -> SettingsScreen(state, model::preferences, { sources = true }, { hidden = true },
                        { document = "privacy" }, { document = "licenses" },
                        { if (!openLink(context, context.getString(R.string.source_url))) externalFallback = true },
                        { clear = true }, { languagePicker = true })
                    state.queue.entries.isEmpty() -> SourceSetupScreen(state, onChoose,
                        { permissionExplanation = true }, onAndroidSettings)
                    else -> Column {
                        if (state.resumeAvailable) Surface {
                            ListRow(stringResource(R.string.resume_session), stringResource(R.string.resume_hint)) { model.resume() }
                        }
                        Box(Modifier.weight(1f)) {
                            FeedScreen(state, model::selectPage, model::checkpointForKey, model::preferences,
                                { key, favorite -> model.flag(key, favorite = favorite) },
                                { key, liked -> model.flag(key, liked = liked) }, { model.flag(it, hidden = true) },
                                model::shuffle, { sources = true }, model::rejectPlayback)
                        }
                    }
                }
                if (document == "privacy" && !state.preferences.introSeen) {
                    Surface(Modifier.fillMaxSize()) {
                        LegalPage("privacy", language == "tr", onNavigate = { document = it },
                            onOpen = { url -> if (!openLink(context, url)) scope.launch { snackbar.showSnackbar(context.getString(R.string.cannot_open_link)) } })
                    }
                }
            }
        }
        if (sources) ModalBottomSheet(onDismissRequest = { sources = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                SectionLabel(stringResource(R.string.manage_sources))
                Text(stringResource(R.string.source_hint), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
                ListRow(stringResource(R.string.choose_videos), stringResource(R.string.selected_count, state.sources.size), R.drawable.ic_library) { sources = false; onChoose() }
                if (state.sources.isNotEmpty()) ListRow(stringResource(R.string.remove_selection)) { model.forgetSources() }
                ToggleRow(stringResource(R.string.browse_device), stringResource(when (state.access) {
                    Access.FULL -> R.string.access_full
                    Access.PARTIAL -> R.string.access_partial
                    Access.DENIED -> R.string.access_denied
                }), state.preferences.gallery && state.access != Access.DENIED) {
                    if (it && state.access == Access.DENIED) { sources = false; permissionExplanation = true }
                    else model.setGallery(it)
                }
                ListRow(stringResource(R.string.reselect_access)) { sources = false; permissionExplanation = true }
                ListRow(stringResource(R.string.storage_permission_settings), stringResource(R.string.storage_permission_hint), action = onAndroidSettings)
                ListRow(stringResource(R.string.refresh), icon = R.drawable.ic_refresh) { model.retryLibrary(); sources = false }
                Text(stringResource(R.string.local_source_hint), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (permissionExplanation) AlertDialog(onDismissRequest = { permissionExplanation = false },
            title = { Text(stringResource(R.string.permission_title)) }, text = { Text(stringResource(R.string.permission_explanation)) },
            confirmButton = { TextButton(onClick = { permissionExplanation = false; onBrowse() }) { Text(stringResource(R.string.allow_videos)) } },
            dismissButton = { TextButton(onClick = { permissionExplanation = false }) { Text(stringResource(R.string.cancel)) } })
        if (languagePicker) ChoiceDialog(stringResource(R.string.language), { languagePicker = false }) {
            for ((tag, label) in listOf("en" to R.string.language_english, "tr" to R.string.language_turkish)) {
                ListRow(stringResource(label), icon = if (language == tag) R.drawable.ic_check else null) {
                    languagePicker = false
                    AppLanguage.select(activity, tag)
                }
            }
        }
        if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text(stringResource(R.string.clear_local_data)) },
            text = { Text(stringResource(R.string.clear_confirmation)) },
            confirmButton = { TextButton(onClick = {
                clear = false
                destination = 0
                hidden = false
                permissionStep = false
                confirmedLanguage = false
                onClear()
            }) { Text(stringResource(R.string.clear_app_data)) } },
            dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.cancel)) } })
        if (externalFallback) AlertDialog(onDismissRequest = { externalFallback = false }, text = { Text(stringResource(R.string.cannot_open_link)) },
            confirmButton = { TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                    ClipData.newPlainText(context.getString(R.string.source_code), context.getString(R.string.source_url)))
                externalFallback = false
                scope.launch { snackbar.showSnackbar(context.getString(R.string.copied)) }
            }) { Text(stringResource(R.string.copy_link)) } },
            dismissButton = { TextButton(onClick = { externalFallback = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

private fun openLink(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    true
} catch (_: ActivityNotFoundException) { false }
catch (_: SecurityException) { false }

@Composable
private fun LanguageSelection(default: String, onContinue: (String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(default) }
    SetupColumn {
        Brand()
        Text(stringResource(R.string.language), style = MaterialTheme.typography.headlineLarge)
        for ((tag, label) in listOf("en" to R.string.language_english, "tr" to R.string.language_turkish)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .clickable(role = Role.RadioButton) { selected = tag }.semantics { this.selected = selected == tag },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected == tag, onClick = null, Modifier.padding(horizontal = 12.dp))
                Text(stringResource(label))
            }
        }
        Button(onClick = { onContinue(selected) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.continue_action))
        }
    }
}

@Composable
private fun PermissionStep(onBrowse: () -> Unit, onChoose: () -> Unit, onSkip: () -> Unit, onPrivacy: () -> Unit) {
    SetupColumn {
        Brand()
        Text(stringResource(R.string.permission_title), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.permission_explanation), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onBrowse, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.allow_videos))
        }
        OutlinedButton(onClick = onChoose, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.choose_videos))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onPrivacy) { Text(stringResource(R.string.privacy_policy)) }
            TextButton(onClick = onSkip) { Text(stringResource(R.string.not_now)) }
        }
    }
}

@Composable
private fun SetupColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.logo_light), null, Modifier.size(44.dp).clip(Mono.Radius))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun FirstLaunchWelcome(onStart: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf(R.string.feed, R.string.save, R.string.share)
    val tips = listOf(R.string.intro_feed, R.string.intro_save, R.string.intro_share)
    val icons = listOf(R.drawable.ic_feed, R.drawable.ic_bookmark, R.drawable.ic_share_video)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.logo_light), null, Modifier.size(44.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.intro_headline), Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.tagline), Modifier.padding(top = 6.dp, bottom = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.fillMaxWidth().clip(Mono.Radius).background(Mono.Ink).padding(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEachIndexed { index, label ->
                    val active = index == page
                    Box(Modifier.weight(1f).clip(CircleShape).background(if (active) Mono.White else Mono.Black)
                        .clickable(role = Role.Tab) { page = index }.semantics { selected = active }
                        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(label), color = if (active) Mono.Ink else Mono.White,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Crossfade(page, animationSpec = tween(160), label = "gesture preview") { index ->
                Column(Modifier.fillMaxWidth().heightIn(min = 148.dp).padding(top = 22.dp)) {
                    Icon(painterResource(icons[index]), null, Modifier.size(30.dp), tint = Mono.White)
                    Text(stringResource(tips[index]), Modifier.padding(top = 12.dp), color = Mono.White)
                }
            }
        }
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_check)
            Text(stringResource(R.string.offline_badge), style = MaterialTheme.typography.labelLarge)
        }
        Text(stringResource(R.string.intro_privacy), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Button(shape = Mono.Radius, onClick = onStart, modifier = Modifier.fillMaxWidth().padding(top = 22.dp).heightIn(min = 52.dp)) {
            Text(stringResource(R.string.lets_start))
        }
    }
}

@Composable
private fun SourceSetupScreen(state: AppState, onChoose: () -> Unit, onBrowse: () -> Unit, onAndroidSettings: () -> Unit) {
    val needsAccess = state.access == Access.DENIED && state.sources.isEmpty()
    SetupColumn {
        Brand()
        Text(stringResource(if (needsAccess) R.string.permission_title else R.string.feed), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(when {
            needsAccess && state.preferences.gallery -> R.string.permission_denied
            needsAccess -> R.string.tagline
            state.filter != dev.offlinescroll.data.LibraryFilter() -> R.string.no_matching_videos
            else -> R.string.feed_empty_hint
        }), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onChoose, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.choose_videos)) }
        OutlinedButton(onClick = onBrowse, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(if (state.access == Access.PARTIAL) R.string.reselect_access else R.string.browse_device))
        }
        if (state.preferences.gallery && needsAccess) TextButton(onClick = onAndroidSettings) {
            Text(stringResource(R.string.storage_permission_settings))
        }
    }
}
