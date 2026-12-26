package org.cdl.mobile

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import java.net.URI

/** All access happens on the main thread. Only the activity starts a download. */
object DownloadQueue {
    private const val KEY = "pending"
    private val revision = mutableIntStateOf(0)
    val version get() = revision.intValue
    private fun prefs(context: Context) = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun read(context: Context): List<String> {
        val stored = JSONArray(prefs(context).getString(KEY, "[]"))
        return List(stored.length()) { stored.getString(it) }
    }

    private fun write(context: Context, links: List<String>) {
        prefs(context).edit().putString(KEY, JSONArray(links).toString()).apply()
        revision.intValue++
    }

    fun begin(context: Context, batch: Batch, fromQueue: Boolean) {
        val editor = prefs(context).edit()
        if (fromQueue) {
            val left = read(context) - batch.links.toSet()
            editor.putString(KEY, JSONArray(left).toString())
        }
        Recovery.save(editor, batch)
        if (fromQueue) {
            revision.intValue++
            QueueNotice.dismiss(context)
        }
    }

    fun remove(context: Context, links: Collection<String>) {
        write(context, read(context) - links.toSet())
        QueueNotice.dismiss(context)
    }

    fun add(context: Context, intent: Intent): String {
        val candidates = linkedSetOf<String>()
        fun extract(text: CharSequence?) {
            if (text == null) return
            for (match in url.findAll(text)) {
                var link = match.value.trimEnd('.', ',', '!', ';', ':', '…', '”', '’')
                if (link.endsWith(')') && link.count { it == ')' } > link.count { it == '(' }) {
                    link = link.dropLast(1)
                }
                if (valid(link)) candidates.add(link)
            }
        }
        extract(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
        intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.forEach { extract(it) }
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                val item = clip.getItemAt(index)
                extract(item.text)
                extract(item.uri?.toString())
            }
        }
        extract(intent.dataString)
        if (candidates.isEmpty()) return "No HTTPS links found"
        val old = read(context)
        val added = candidates - old.toSet()
        if (added.isEmpty()) return "Already on the list · ${old.size} total"
        val combined = old + added
        if (!fits(combined)) return "List limit reached · ${old.size} total. Start or remove links first."
        write(context, combined)
        val noun = if (added.size == 1) "link" else "links"
        return "${added.size} $noun added to list · ${combined.size} total"
    }

    private val url = Regex("""https://[^\s<>"\u0000-\u001f]+""", RegexOption.IGNORE_CASE)
    fun valid(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null
    }
    fun fits(links: List<String>) = links.size in 1..100 && links.sumOf { it.length + 1 } <= 32001
}
