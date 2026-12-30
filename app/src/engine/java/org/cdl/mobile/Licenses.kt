package org.cdl.mobile

import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream

private data class Notice(val title: String, val text: String)

// Chaquopy already packages the Python projects' notices inside its dependency archive.
private fun AssetManager.pythonNotices(): List<Notice> = buildList {
    for (archive in listOf("bootstrap", "requirements-common", "requirements-arm64-v8a")) {
        ZipInputStream(open("chaquopy/$archive.imy").buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && listOf("license", "copying", "notice").any { name.contains(it, true) }) {
                    val dependency = entry.name.substringBefore(".dist-info/").substringAfterLast('/')
                    add(Notice("$dependency · $name", zip.readBytes().decodeToString()))
                }
            }
        }
    }
}.sortedBy { it.title.lowercase() }

@Composable
fun MainActivity.Licenses(close: () -> Unit) {
    var selected by remember { mutableStateOf<Notice?>(null) }
    val dependencies by produceState<List<Notice>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { assets.pythonNotices() }.getOrDefault(emptyList())
        }
    }
    fun back() { if (selected == null) close() else selected = null }
    fun show(title: String, file: String) {
        selected = Notice(title, assets.open("licenses/$file").bufferedReader().use { it.readText() })
    }
    fun browse(url: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(selected?.title ?: "Open-source licences", style = MaterialTheme.typography.titleLarge)
                }
                val notice = selected
                if (notice != null) {
                    SelectionContainer {
                        LazyColumn {
                            items(notice.text.split("\n\n")) { Text(it, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("FFmpeg and FFprobe 8.1.4", style = MaterialTheme.typography.titleMedium)
                            Text("gooner-dl uses code from the FFmpeg project under the GNU Lesser General Public License version 2.1 or later. Copyright © the FFmpeg developers.")
                            Action("GNU LGPL 2.1", "Read the full licence") { show("GNU LGPL 2.1", "LGPL-2.1.txt") }
                            Action("FFmpeg licence notes", "Upstream licensing details") { show("FFmpeg", "FFmpeg.txt") }
                            Action("Build instructions", "Unmodified source · ARM64 configuration") { show("Build script", "ffmpeg.sh") }
                            Action("Download source", "ffmpeg.org · 8.1.4 source archive") {
                                browse("https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz")
                            }
                            HorizontalDivider()
                            Action("gooner-dl, Dropflow and Cyberdrop-DL", "GNU GPL 3.0") { show("GNU GPL 3.0", "GPL-3.0.txt") }
                            Action("Cyberdrop-DL source", "Version ${BuildConfig.ENGINE_VERSION}") {
                                browse("https://github.com/Cyberdrop-DL/cyberdrop-dl/tree/${BuildConfig.ENGINE_REVISION}")
                            }
                            if (BuildConfig.RELEASE_REPO.isNotEmpty()) Action("This app's source", BuildConfig.RELEASE_REPO) {
                                browse("https://github.com/${BuildConfig.RELEASE_REPO}")
                            }
                            Action("Original Dropflow", "By nab240100 · GNU GPL 3.0") {
                                browse("https://github.com/nab240100/Dropflow")
                            }
                            Action("Cyberdrop-DL project", "The download engine, by the Cyberdrop-DL contributors") {
                                browse("https://github.com/Cyberdrop-DL/cyberdrop-dl")
                            }
                            Action("Python 3.14", "Python Software Foundation and contributors") { show("Python", "Python.txt") }
                            Action("Chaquopy", "MIT") { show("Chaquopy", "Chaquopy.txt") }
                            Action("Kotlin and AndroidX", "Apache License 2.0") { show("Apache 2.0", "Apache-2.0.txt") }
                            HorizontalDivider()
                            Text("Python dependency notices", style = MaterialTheme.typography.titleMedium)
                            if (dependencies?.isEmpty() == true) Caption("Unable to read packaged notices.")
                        }
                        items(dependencies.orEmpty()) { dep -> TextButton(onClick = { selected = dep }) { Text(dep.title) } }
                    }
                }
            }
        }
    }
}
