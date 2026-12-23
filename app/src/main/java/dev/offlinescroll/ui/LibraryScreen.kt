package dev.offlinescroll.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.offlinescroll.AppState
import dev.offlinescroll.R
import dev.offlinescroll.data.*
import java.util.Locale

fun timeLabel(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}

@Composable
internal fun LibraryScreen(
    state: AppState, thumbnails: Thumbnails, hidden: Boolean,
    onFilter: (LibraryFilter) -> Unit, onPlay: (Video) -> Unit,
    onRestore: (String) -> Unit, onSources: () -> Unit, onRefresh: () -> Unit, onBack: () -> Unit,
    loadPage: suspend (Boolean, Int) -> LibraryPage, loadFolders: suspend () -> List<String>,
) {
    var foldersOpen by remember { mutableStateOf(false) }
    var durationOpen by remember { mutableStateOf(false) }
    var page by rememberSaveable(state.filter, hidden) { mutableIntStateOf(0) }
    val result by produceState(LibraryPage(), state.catalogRevision, state.filter, page, hidden) {
        value = loadPage(hidden, page)
        if (page > 0 && value.videos.isEmpty()) page--
    }
    val videos = result.videos
    val folderNames by produceState(emptyList<String>(), state.catalogRevision, foldersOpen) {
        value = if (foldersOpen) loadFolders() else emptyList()
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenTitle(stringResource(if (hidden) R.string.hidden_videos else R.string.library)) {
            if (hidden) IconAction(R.drawable.ic_back, stringResource(R.string.back), action = onBack)
            else {
                IconAction(R.drawable.ic_folder, stringResource(R.string.manage_sources), action = onSources)
                IconAction(R.drawable.ic_refresh, stringResource(R.string.refresh), action = onRefresh)
            }
        }
        if (!hidden) {
            OutlinedTextField(value = state.filter.query, onValueChange = { onFilter(state.filter.copy(query = it)) },
                label = { Text(stringResource(R.string.search_videos)) }, singleLine = true,
                leadingIcon = { AppIcon(R.drawable.ic_search) },
                trailingIcon = { if (state.filter.query.isNotEmpty()) IconAction(R.drawable.ic_close, stringResource(R.string.clear_search)) { onFilter(state.filter.copy(query = "")) } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), shape = Mono.Radius,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = !state.filter.favorites, onClick = { onFilter(state.filter.copy(favorites = false)) },
                    label = { Text(stringResource(R.string.all_videos)) }, modifier = Modifier.heightIn(min = 48.dp)) }
                item { FilterChip(selected = state.filter.favorites, onClick = { onFilter(state.filter.copy(favorites = !state.filter.favorites)) },
                    label = { Text(stringResource(R.string.favorites)) }, modifier = Modifier.heightIn(min = 48.dp)) }
                item { FilterChip(selected = state.filter.folder != null, onClick = { foldersOpen = true },
                    label = { Text(state.filter.folder?.let { folderTitle(it) } ?: stringResource(R.string.folders)) }, modifier = Modifier.heightIn(min = 48.dp)) }
                item { FilterChip(selected = state.filter.duration != DurationFilter.ALL, onClick = { durationOpen = true },
                    label = { Text(stringResource(R.string.duration)) }, modifier = Modifier.heightIn(min = 48.dp)) }
                if (state.filter != LibraryFilter()) item {
                    TextButton(onClick = { onFilter(LibraryFilter()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reset_filters)) }
                }
            }
        }
        if (videos.isEmpty()) {
            EmptyState(stringResource(when {
                hidden -> R.string.no_hidden
                state.filter.favorites -> R.string.no_favorites
                state.filter != LibraryFilter() -> R.string.no_matching_videos
                else -> R.string.no_videos_found
            }), actionLabel = stringResource(if (hidden) R.string.back else if (state.filter != LibraryFilter()) R.string.reset_filters else R.string.manage_sources),
                action = { if (hidden) onBack() else if (state.filter != LibraryFilter()) onFilter(LibraryFilter()) else onSources() })
        } else {
            val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            LaunchedEffect(page) { grid.scrollToItem(0) }
            LazyVerticalGrid(state = grid, columns = GridCells.Adaptive(144.dp), contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.weight(1f)) {
                items(videos, key = { it.key }) { video ->
                    VideoTile(video, thumbnails, !state.preferences.lowResource && !state.pressure,
                        state.flags[video.key]?.favorite == true,
                        onClick = { if (!hidden) onPlay(video) },
                        restore = if (hidden) ({ onRestore(video.key) }) else null)
                }
            }
            if (page > 0 || result.hasNext) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = page > 0, onClick = { page-- }) { Text(stringResource(R.string.previous_page)) }
                Text(stringResource(R.string.page_number, page + 1), style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = result.hasNext, onClick = { page++ }) { Text(stringResource(R.string.next_page)) }
            }
        }
    }
    if (foldersOpen) ChoiceDialog(stringResource(R.string.folders), onDismiss = { foldersOpen = false }) {
        ListRow(stringResource(R.string.all_folders), icon = if (state.filter.folder == null) R.drawable.ic_check else null) { onFilter(state.filter.copy(folder = null)); foldersOpen = false }
        folderNames.forEach { folder -> ListRow(folderTitle(folder), icon = if (state.filter.folder == folder) R.drawable.ic_check else null) { onFilter(state.filter.copy(folder = folder)); foldersOpen = false } }
    }
    if (durationOpen) ChoiceDialog(stringResource(R.string.duration), onDismiss = { durationOpen = false }) {
        val labels = listOf(R.string.any_duration, R.string.duration_short, R.string.duration_medium, R.string.duration_long)
        DurationFilter.entries.forEachIndexed { index, value -> ListRow(stringResource(labels[index]), icon = if (state.filter.duration == value) R.drawable.ic_check else null) { onFilter(state.filter.copy(duration = value)); durationOpen = false } }
    }
}

@Composable
private fun VideoTile(video: Video, thumbnails: Thumbnails, enabled: Boolean, favorite: Boolean, onClick: () -> Unit, restore: (() -> Unit)?) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, video.key, enabled) { value = thumbnails.load(video, enabled) }
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(Mono.Radius).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick).semantics { contentDescription = video.name }) {
            bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_play, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(timeLabel(video.durationMs), Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .clip(RoundedCornerShape(4.dp)).background(Mono.Black).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Mono.White, style = MaterialTheme.typography.labelSmall)
            if (favorite) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).background(Mono.Black, RoundedCornerShape(4.dp)).padding(4.dp)) {
                AppIcon(R.drawable.ic_bookmark_saved, stringResource(R.string.favorites), Mono.White)
            }
        }
        Text(video.name, Modifier.padding(top = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (restore != null) TextButton(onClick = restore, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.restore_video)) }
    }
}

@Composable
fun ChoiceDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), content = content) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}


@Composable
internal fun folderTitle(folder: String): String = when (folder) {
    DOCUMENT_FOLDER -> stringResource(R.string.selected_videos)
    "" -> stringResource(R.string.device_videos)
    else -> folder
}
