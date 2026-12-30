package org.cdl.mobile

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private fun fetch(url: String): JSONObject {
    val request = URL(url).openConnection() as HttpURLConnection
    try {
        request.connectTimeout = 10000
        request.readTimeout = 12000
        request.setRequestProperty("User-Agent", "gooner-dl/${BuildConfig.VERSION_NAME}")
        check(request.responseCode == 200) { "HTTP ${request.responseCode}" }
        return request.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally {
        request.disconnect()
    }
}

// Compare stable three-part versions. A dev build precedes the stable tag of the same version.
private fun version(value: String): Long {
    val match = Regex("""v?(\d{1,5})\.(\d{1,5})\.(\d{1,5})(?:\.?dev\d+)?""").matchEntire(value)
        ?: error("Unrecognized version")
    return match.groupValues.drop(1).fold(0L) { n, part -> n * 100000 + part.toLong() } * 2 +
        if ("dev" in value) 0 else 1
}

private fun checkRelease(installed: String, lookup: () -> String): String = try {
    val latest = lookup()
    when (version(latest).compareTo(version(installed))) {
        1 -> "New release available · $latest"
        0 -> "Up to date · $latest"
        else -> "Installed build is ahead of stable $latest"
    }
} catch (_: Exception) {
    "Couldn’t check for releases. Try again later."
}

fun checkUpdates(): String {
    val repo = BuildConfig.RELEASE_REPO
    val app = if (repo.isBlank()) "App checks will be available once a release repository is configured." else checkRelease(BuildConfig.VERSION_NAME) {
        fetch("https://api.github.com/repos/$repo/releases/latest").getString("tag_name")
    }
    val engine = checkRelease(BuildConfig.ENGINE_VERSION) {
        fetch("https://pypi.org/pypi/cyberdrop-dl/json").getJSONObject("info").getString("version")
    }
    return "gooner-dl\n$app\n\nCyberdrop-DL\n$engine"
}
