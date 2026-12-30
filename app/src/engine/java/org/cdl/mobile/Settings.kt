package org.cdl.mobile

import kotlinx.coroutines.*
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun MainActivity.Settings(profile: String, sheet: (String) -> Unit, theme: String,
                          setTheme: (String) -> Unit, update: String, check: () -> Unit) {
    var licenses by remember { mutableStateOf(false) }
    if (licenses) Licenses { licenses = false }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Panel {
            Text("Downloads", style = MaterialTheme.typography.titleMedium)
            Action("Download profile", profile) { sheet("profiles") }
            HorizontalDivider()
            Action("Advanced", "Parallel files, delays and recovery") { sheet("advanced") }
        }
        Panel {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("System", "Light", "Dark").forEach { name ->
                    FilterChip(theme == name, { setTheme(name) }, label = { Text(name) })
                }
            }
        }
        Panel {
            Text("gooner-dl ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Caption("Powered by CyberDL  ·  Cyberdrop-DL ${BuildConfig.ENGINE_VERSION}")
            Caption("Based on Dropflow by nab240100")
            Caption("Includes FFmpeg and FFprobe 8.1.4 · LGPL 2.1 or later")
            Action("Open-source licences", "Read licences, credits and build information") { licenses = true }
            OutlinedButton(onClick = check, enabled = update != "Checking…",
                modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text("Check for updates")
            }
            if (update.isNotEmpty()) {
                Text(update, style = MaterialTheme.typography.bodyMedium)
                if (BuildConfig.RELEASE_REPO.isNotBlank()) TextButton(onClick = {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.RELEASE_REPO}/releases")))
                }) { Text("gooner-dl releases") }
            }
            Caption("Manual checks only. Engine updates come with a new gooner-dl APK.")
            if (BuildConfig.DONATE_URL.isNotBlank()) {
                HorizontalDivider()
                Action("Support development", "Donations are optional and help keep this fork going") {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.DONATE_URL)))
                }
            }
        }
    }
}

@Composable
internal fun Action(title: String, detail: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Caption(detail)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

typealias Limits = Map<DownloadLimits.Limit, String>

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainActivity.LimitsSheet(page: String, profile: String, options: Limits, show: (String) -> Unit, save: (Limits) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { show("") }, sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (page == "profiles") {
                Text("Download profile", style = MaterialTheme.typography.headlineSmall)
                DownloadLimits.profiles.forEach { name ->
                    val preset = DownloadLimits.preset(name)
                    Row(Modifier.fillMaxWidth().clickable { save(preset) }.heightIn(min = 54.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = name == profile, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(name)
                            Caption("${preset[DownloadLimits.total]} parallel · ${preset[DownloadLimits.domain]} per domain · ${preset[DownloadLimits.rate]} req/s")
                        }
                    }
                }
                HorizontalDivider()
                Action("Advanced", if (profile == "Custom") "Custom profile active" else "Customize these limits") { show("advanced") }
            } else {
                var draft by remember { mutableStateOf(options) }
                Text("Advanced", style = MaterialTheme.typography.headlineSmall)
                Caption("Changes apply to your next batch. Use lower limits for large albums.")
                DownloadLimits.limits.forEach { limit ->
                    var expanded by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().clickable { expanded = true }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(limit.label, Modifier.weight(1f))
                        Box {
                            Row {
                                Text(draft.getValue(limit), color = MaterialTheme.colorScheme.primary)
                                Icon(Icons.Default.ArrowDropDown, null)
                            }
                            DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 280.dp)) {
                                limit.choices.forEach { choice ->
                                    DropdownMenuItem(text = { Text(choice) }, onClick = {
                                        draft = draft + (limit to choice)
                                        expanded = false
                                    })
                                }
                            }
                        }
                    }
                }
                Caption("Scraping finds links. A rate of 0.5 allows one request every two seconds. Attempts include the first try.")
                val valid = draft.getValue(DownloadLimits.domain).toInt() <= draft.getValue(DownloadLimits.total).toInt()
                if (!valid) Text("Per-domain files cannot exceed parallel downloads.", color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { draft = DownloadLimits.preset("Standard") }) { Text("Reset defaults") }
                    Button(onClick = { save(draft) }, enabled = valid) { Text("Save changes") }
                }
                HorizontalDivider()
                RecoverySettings()
            }
        }
    }
}

@Composable
private fun MainActivity.RecoverySettings() {
    var policy by remember { mutableStateOf(Recovery.policy(this)) }
    var confirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun change(next: Policy) {
        policy = next
        Recovery.configure(this, next)
    }
    Text("Recovery", style = MaterialTheme.typography.titleMedium)
    Caption("Recovery settings apply immediately. A manual pause always waits for you.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Automatic recovery", Modifier.weight(1f))
        Switch(policy.automatic, { change(policy.copy(automatic = it)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Resume over Wi-Fi only", Modifier.weight(1f))
        Switch(policy.wifi, { change(policy.copy(wifi = it)) })
    }
    if (policy.automatic) {
        Text("Maximum recovery attempts")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 3, 5, 10).forEach { n ->
                FilterChip(policy.maximum == n, { change(policy.copy(maximum = n)) }, label = { Text("$n") })
            }
        }
    }
    TextButton(onClick = { confirm = true }, enabled = !clearing) { Text("Clear unfinished downloads") }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Remove partial files?") },
        text = { Text("This clears unfinished files and temporary stream segments. Your saved downloads and list stay intact. Finish or cancel the current batch first.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            if (Engine.running || Recovery.read(this) != null) toast("Finish or cancel the current batch first")
            else {
                clearing = true
                Engine.clearing = true
                scope.launch {
                    val success = withContext(Dispatchers.IO) {
                        runCatching { clearPartialFiles(java.io.File(filesDir, "staging")) }.isSuccess
                    }
                    clearing = false
                    toast(if (success) "Partial files cleared" else "Couldn’t clear all partial files")
                }.invokeOnCompletion { Engine.clearing = false }
            }
        }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } })
}
