package org.cdl.mobile

import android.content.Context
import android.content.Intent

object Engine {
    @Volatile var status = ""
    @Volatile var running = false
    val completed = java.util.concurrent.atomic.AtomicInteger()
    val transfers = Transfers()

    fun start(context: Context, urls: ArrayList<String>, fromQueue: Boolean) {
        context.startForegroundService(Intent(context, DownloadService::class.java)
            .putExtra("fromQueue", fromQueue)
            .putStringArrayListExtra("links", urls))
    }
}
