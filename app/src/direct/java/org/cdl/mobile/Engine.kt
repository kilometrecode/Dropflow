package org.cdl.mobile

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil

object Engine {
    val advanced: ((android.app.Activity, android.widget.LinearLayout) -> Unit)? = null
    const val description = "Direct file links only · No Cyberdrop-DL engine\n\nPaste one HTTPS link per line. Android saves files in Downloads/CDL Direct."
    var status = ""
        private set

    fun start(context: Context, urls: ArrayList<String>) {
        val manager = context.getSystemService(DownloadManager::class.java)
        val batch = System.currentTimeMillis()
        urls.forEachIndexed { i, url ->
            val name = URLUtil.guessFileName(url, null, null)
                .replace(Regex("[^A-Za-z0-9._ -]"), "_").takeLast(120)
            val request = DownloadManager.Request(Uri.parse(url))
                .setAllowedOverMetered(true)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                    "CDL Direct/$batch-$i-$name")
            manager.enqueue(request)
            status = "Queued ${i + 1} of ${urls.size}. See Downloads for progress."
        }
    }
}
