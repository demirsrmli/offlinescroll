@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.offlinescroll.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.offlinescroll.R
import dev.offlinescroll.data.CommentStore
import dev.offlinescroll.data.Video
import dev.offlinescroll.data.VideoComment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun VideoCommentsSheet(video: Video, store: CommentStore, onChange: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(video.identity) { mutableStateOf("") }
    var editing by rememberSaveable(video.identity) { mutableStateOf<Long?>(null) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    var limit by remember { mutableIntStateOf(25) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val comments by produceState<List<VideoComment>?>(null, video.identity, revision, limit) {
        try { value = withContext(Dispatchers.IO) { store.read(video.identity, limit + 1) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    fun mutate(action: () -> Unit, done: () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                done()
                revision++
                onChange()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.comments), style = MaterialTheme.typography.headlineSmall)
                Text(video.name, style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.comments_local), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                if (failed) Text(stringResource(R.string.comment_failed), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(text, { if (it.length <= CommentStore.MAX_LENGTH) text = it },
                    label = { Text(stringResource(if (editing == null) R.string.write_comment else R.string.edit_comment)) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus), enabled = !busy, maxLines = 4)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = text.isNotBlank() && !busy, onClick = {
                        val body = text
                        val id = editing
                        mutate({ store.save(video.identity, id, body) }) { text = ""; editing = null }
                    }) { Text(stringResource(R.string.save)) }
                    if (editing != null) TextButton(onClick = { text = ""; editing = null }, enabled = !busy) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
            if (comments?.isEmpty() == true) item { Text(stringResource(R.string.no_comments)) }
            items(comments.orEmpty().take(limit), key = VideoComment::id) { comment ->
                HorizontalDivider()
                Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(enabled = !busy, onClick = {
                        editing = comment.id
                        text = comment.text
                        focus.requestFocus()
                    }) { Text(stringResource(R.string.edit)) }
                    TextButton(enabled = !busy, onClick = { deleting = comment.id }) { Text(stringResource(R.string.delete)) }
                }
            }
            if ((comments?.size ?: 0) > limit) item {
                TextButton(onClick = { limit += 25 }) { Text(stringResource(R.string.more_comments)) }
            }
        }
    }
    deleting?.let { id ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_comment)) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                mutate({ store.remove(video.identity, id) }) {
                    if (editing == id) { editing = null; text = "" }
                }
            }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
