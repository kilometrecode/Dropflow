package org.cdl.mobile

import android.content.Context

/** Persist validated values, never a free-form command line. */
object DownloadLimits {
    data class Limit(
        val flag: String, val label: String, val default: String, val gentle: String,
        val choices: List<String>
    )

    private fun numbers(range: IntRange) = range.map { it.toString() }
    private val seconds = listOf("0", "0.5", "1", "2", "3", "5", "10", "15", "30", "60")
    val total = Limit("--downloads", "Parallel downloads", "15", "2", numbers(1..15))
    val domain = Limit("--downloads.per-domain", "Files per domain", "5", "1", numbers(1..15))
    val rate = Limit("--rate-limit", "Scrape requests / sec", "25", "1",
        listOf("0.2", "0.5") + numbers(1..25))
    val limits = listOf(
        total, domain, rate,
        Limit("--delay", "Delay per file (sec)", "0", "2", seconds),
        Limit("--jitter", "Extra random wait (sec)", "0", "1", seconds),
        Limit("--attempts", "Attempts per file", "2", "2", numbers(1..5))
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences("download_limits", Context.MODE_PRIVATE)

    fun values(context: Context) = limits.associateWith { limit ->
        prefs(context).getString(limit.flag, null)?.takeIf { it in limit.choices } ?: limit.default
    }

    fun arguments(context: Context): Array<String> =
        values(context).flatMap { (limit, value) -> listOf(limit.flag, value) }.toTypedArray()

    val profiles = listOf("Standard", "Large album", "Gentle")
    fun preset(name: String) = limits.associateWith {
        when (name) {
            "Standard" -> it.default
            "Gentle" -> when (it.flag) {
                "--downloads" -> "1"
                "--delay" -> "5"
                "--rate-limit" -> "0.5"
                else -> it.gentle
            }
            else -> it.gentle
        }
    }
    fun save(context: Context, selected: Map<Limit, String>) {
        val editor = prefs(context).edit()
        selected.forEach { (limit, value) -> editor.putString(limit.flag, value) }
        editor.apply()
    }
}
