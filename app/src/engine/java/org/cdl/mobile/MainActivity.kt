package org.cdl.mobile

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private val dark = darkColorScheme(
    primary = Color(0xff65dbbc), onPrimary = Color(0xff00382f),
    background = Color(0xff101414), surface = Color(0xff1b2120),
    surfaceContainer = Color(0xff171e1d), surfaceVariant = Color(0xff25302e),
    secondaryContainer = Color(0xff204b42), onSecondaryContainer = Color(0xff88efd2),
    onBackground = Color(0xffe1e9e6), onSurface = Color(0xffe1e9e6), onSurfaceVariant = Color(0xffa8b5b0))
private val light = lightColorScheme(
    primary = Color(0xff006b57), background = Color(0xfff2f7f5), surface = Color.White,
    surfaceContainer = Color.White, surfaceVariant = Color(0xffedf4f1),
    secondaryContainer = Color(0xffc9f3e6), onSecondaryContainer = Color(0xff004535),
    onBackground = Color(0xff17211e), onSurface = Color(0xff17211e), onSurfaceVariant = Color(0xff52635d))

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("ui", MODE_PRIVATE) }
    private var refresh by mutableIntStateOf(0)
    private var openQueue by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == QueueNotice.OPEN) openQueue++
    }

    override fun onResume() {
        super.onResume()
        Engine.recover(this)
        refresh++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == QueueNotice.OPEN && savedInstanceState == null) openQueue++
        setContent {
            var theme by remember { mutableStateOf(prefs.getString("theme", "System") ?: "System") }
            val night = theme == "Dark" || theme == "System" && isSystemInDarkTheme()
            LaunchedEffect(night) {
                val bars = if (night) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            MaterialTheme(colorScheme = if (night) dark else light) {
                Dropflow(theme) { theme = it; prefs.edit().putString("theme", it).apply() }
            }
        }
    }

    @Composable
    private fun Dropflow(theme: String, setTheme: (String) -> Unit) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var input by rememberSaveable { mutableStateOf("") }
        val queue = remember(DownloadQueue.version, refresh) { DownloadQueue.read(this) }
        var options by remember { mutableStateOf(DownloadLimits.values(this)) }
        var sheet by remember { mutableStateOf("") }
        LaunchedEffect(openQueue) {
            if (openQueue > 0) {
                tab = 0
                sheet = ""
            }
        }
        val profile = DownloadLimits.profiles.find { DownloadLimits.preset(it) == options } ?: "Custom"
        var files by remember { mutableStateOf<List<SavedFile>?>(null) }
        var active by remember { mutableStateOf(Engine.running) }
        var status by remember { mutableStateOf(Engine.status) }
        var transfers by remember { mutableStateOf(emptyList<Transfer>()) }
        var count by remember { mutableIntStateOf(0) }
        var update by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        LaunchedEffect(refresh) {
            while (true) {
                active = Engine.running
                status = Engine.status
                count = Engine.completed.get()
                if (active) transfers = Engine.transfers.snapshot()
                delay(if (active) 200L else 600L)
            }
        }
        LaunchedEffect(refresh, active, tab) {
            try {
                files = withContext(Dispatchers.IO) { savedFiles(this@MainActivity) }
                if (!active) transfers = emptyList()
            } catch (_: SecurityException) {
                files = emptyList()
                toast("Android denied access to saved downloads.")
            }
        }
        BackHandler(tab != 0 && sheet.isEmpty()) { tab = 0 }
        Scaffold(bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                listOf("Downloads", "History", "Settings").forEachIndexed { i, title ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, label = { Text(title) },
                        icon = {
                            when (i) {
                                0 -> Icon(painterResource(R.drawable.download), null, Modifier.size(24.dp))
                                1 -> Icon(Icons.Default.DateRange, null)
                                else -> Icon(Icons.Default.Settings, null)
                            }
                        })
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tab == 0) {
                        Image(painterResource(R.drawable.drop), null, Modifier.size(46.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(listOf("gooner-dl", "History", "Settings")[tab],
                            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        if (tab == 0) Caption("Powered by CyberDL")
                    }
                    if (tab != 2) IconButton(onClick = {
                        open(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
                    }) { Icon(Icons.AutoMirrored.Filled.List, "Open Android Downloads") }
                }
                val saved = files
                if (saved == null && tab != 2) LinearProgressIndicator(Modifier.fillMaxWidth())
                else when (tab) {
                    0 -> Downloads(queue, openQueue, input, { input = it }, profile, { sheet = "profiles" },
                        active, status, count, transfers, saved.orEmpty(), { tab = 1 }, { links, fromQueue ->
                            try {
                                Engine.start(this@MainActivity, links, fromQueue)
                                if (!fromQueue) input = ""
                                active = true
                            } catch (e: Exception) { toast("Couldn’t start download") }
                        })
                    1 -> History(saved.orEmpty())
                    2 -> Settings(profile, { sheet = it }, theme, setTheme, update) {
                        update = "Checking…"
                        scope.launch { update = withContext(Dispatchers.IO) { checkUpdates() } }
                    }
                }
            }
        }
        if (sheet.isNotEmpty()) LimitsSheet(sheet, profile, options, { sheet = it }) {
            DownloadLimits.save(this, it)
            options = it
            sheet = ""
            toast("Saved for the next batch")
        }
    }

    fun open(action: Intent) {
        try { startActivity(action) } catch (_: Exception) { toast("No app available to open this item") }
    }
    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

@Composable fun Caption(value: String) = Text(value, style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
