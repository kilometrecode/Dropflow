package org.cdl.mobile

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun MainActivity.Downloads(
    queue: List<String>, openQueue: Int, input: String, edit: (String) -> Unit, profile: String, profiles: () -> Unit,
    active: Boolean, status: String, count: Int, transfers: List<Transfer>, files: List<SavedFile>, history: () -> Unit,
    start: (ArrayList<String>, Boolean) -> Unit
) {
    val batch = remember(Recovery.version) { Recovery.read(this) }
    val busy = active || batch != null
    var cancelling by remember { mutableStateOf(false) }
    if (cancelling && batch != null) AlertDialog(onDismissRequest = { cancelling = false },
        title = { Text("Cancel this batch?") },
        text = { Text("Completed files will be saved. Partial files can be cleared in Advanced settings. Links queued for later stay on the list.") },
        confirmButton = { TextButton(onClick = {
            cancelling = false
            Engine.cancel(this)
        }) { Text("Cancel batch") } },
        dismissButton = { TextButton(onClick = { cancelling = false }) { Text("Keep batch") } })
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    LaunchedEffect(openQueue, queue.size) {
        if (openQueue > 0 && queue.isNotEmpty()) list.scrollToItem(0)
    }
    var reviewQueue by remember(active, openQueue) { mutableStateOf(false) }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        if (batch != null) item(key = "batch") {
            val paused = batch.paused.isNotEmpty()
            val waiting = status.startsWith("Waiting")
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (active && !waiting) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(when {
                        paused && active -> "Pausing…"
                        paused -> batch.paused
                        batch.cancelling -> "Cancelling · saving completed files…"
                        batch.exporting -> "Saving to Downloads/CDL…"
                        waiting || transfers.isEmpty() -> status.ifBlank { "Preparing downloads…" }
                        else -> "${transfers.count { !it.complete }} active"
                    }, style = MaterialTheme.typography.titleMedium)
                }
                val links = if (batch.links.size == 1) "1 link" else "${batch.links.size} links"
                Caption("$links  ·  ${maxOf(batch.completed, count)} downloaded")
                if (paused && status.startsWith("Download interrupted.")) Caption(status.substringAfter('\n'))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (paused && !active) {
                        Button(onClick = { Engine.resume(this@Downloads) }) { Text("Resume") }
                    } else if (!batch.cancelling) {
                        OutlinedButton(onClick = { Engine.pause(this@Downloads) }, enabled = !paused) { Text("Pause") }
                    }
                    if (!batch.cancelling && !batch.exporting)
                        TextButton(onClick = { cancelling = true }) { Text("Cancel") }
                }
            }
        }
        if (busy && queue.isNotEmpty()) item(key = "later") {
            TextButton(onClick = { reviewQueue = !reviewQueue }) {
                Text(if (reviewQueue) "Hide download list" else "Review ${queue.size} queued for later")
            }
        }
        if (queue.isNotEmpty() && (!busy || reviewQueue)) item(key = "queue") {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Download list", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Caption("${queue.size} total")
                }
                var expanded by rememberSaveable { mutableStateOf(false) }
                val visible = if (expanded) queue else queue.take(3)
                for (link in visible) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(link, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        IconButton(onClick = { DownloadQueue.remove(this@Downloads, listOf(link)) }) {
                            Icon(Icons.Default.Close, "Remove $link")
                        }
                    }
                }
                if (queue.size > 3) TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Show less" else "Show all ${queue.size} links")
                }
                ProfileRow(profile, profiles)
                Button(onClick = { focus.clearFocus(); start(ArrayList(queue), true) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp)) {
                    Text(if (busy) "Batch in progress" else if (queue.size == 1) "Start download" else "Start downloads")
                }
            }
        }
        if (!busy) item(key = "manual") {
            Panel {
                Text("New download", style = MaterialTheme.typography.titleMedium)
                TextField(input, edit, Modifier.fillMaxWidth(), maxLines = 5,
                    placeholder = { Text("Paste HTTPS links") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = { TextButton(onClick = {
                        val text = clipboard.getText()?.text?.trim().orEmpty()
                        if (text.isBlank()) toast("Clipboard is empty")
                        else edit(listOf(input.trim(), text).filter(String::isNotBlank).joinToString("\n"))
                    }) { Text("Paste") } },
                    shape = RoundedCornerShape(8.dp),
                    colors = TextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
                ProfileRow(profile, profiles)
                Button(onClick = {
                    val links = input.lines().map { it.trim() }.filter(String::isNotEmpty).distinct()
                    if (!DownloadQueue.fits(links) || links.any { !DownloadQueue.valid(it) }) toast("Enter 1–100 HTTPS links, one per line.")
                    else { focus.clearFocus(); start(ArrayList(links), false) }
                }, modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp)) {
                    Icon(painterResource(R.drawable.download), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download")
                }
            }
        }
        if (!busy && status.isNotBlank()) item(key = "result") {
            var detail by remember(status) { mutableStateOf(false) }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(status.substringBefore('\n'), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (status.contains('\n')) {
                        TextButton(onClick = { detail = !detail }) { Text(if (detail) "Hide" else "Details") }
                    }
                }
                if (detail) Caption(status.substringAfter('\n'))
            }
        }
        item(key = "heading") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Files", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = history) { Text("View history") }
            }
        }
        items(transfers, key = { it.path }) { TransferRow(it) }
        val remaining = (RECENT_LIMIT - transfers.count { it.complete }).coerceAtLeast(0)
        items(files.take(remaining), key = { it.uri.toString() }) { FileRow(it) }
        if (files.isEmpty() && transfers.isEmpty() && !active) item {
            Panel { Caption("File progress and completed downloads will appear here.") }
        }
    }
}

@Composable
private fun MainActivity.TransferRow(file: Transfer) {
    val bytes = Formatter.formatShortFileSize(this, file.received)
    val known = file.total > 0
    val fraction = if (known) (file.received.toFloat() / file.total).coerceIn(0f, 1f) else 0f
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (file.complete) {
                Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
            }
            Text(file.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(10.dp))
            Text(when {
                file.complete -> "Downloaded"
                known -> "${(fraction * 100).toInt()}%"
                else -> "Downloading"
            }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (!file.complete) {
            if (known) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Caption(if (known && !file.complete) "$bytes of ${Formatter.formatShortFileSize(this@TransferRow, file.total)}" else bytes)
    }
}

@Composable
fun MainActivity.History(files: List<SavedFile>) {
    var search by rememberSaveable { mutableStateOf("") }
    val filtered = remember(files, search) {
        files.filter { it.name.contains(search, true) || it.album.contains(search, true) }
    }
    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text("Search files or albums") },
        shape = RoundedCornerShape(10.dp))
    Spacer(Modifier.height(14.dp))
    Caption("${filtered.size} saved  ·  Downloads/CDL")
    LazyColumn(contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (filtered.isEmpty()) item { Text(if (search.isEmpty()) "No saved files yet" else "No matching files") }
        items(filtered, key = { it.uri.toString() }) { FileRow(it) }
    }
}

@Composable
private fun MainActivity.FileRow(file: SavedFile) {
    val date = remember(file.time) { SimpleDateFormat("d MMM · HH:mm", Locale.getDefault()).format(Date(file.time)) }
    Surface(onClick = {
        open(Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, contentResolver.getType(file.uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }, shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(file.album, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Caption(Formatter.formatShortFileSize(this@FileRow, file.bytes))
                Caption(date)
            }
        }
    }
}

@Composable
private fun ProfileRow(profile: String, profiles: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = profiles).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Download profile", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(profile, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.primary)
    }
}
