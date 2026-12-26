package org.cdl.mobile

import android.app.NotificationManager
import android.content.Context
import android.content.Intent

object Engine {
    @Volatile var status = ""
    @Volatile var clearing = false
    @Volatile var running = false
    val completed = java.util.concurrent.atomic.AtomicInteger()
    val transfers = Transfers()

    fun start(context: Context, urls: ArrayList<String>, fromQueue: Boolean) {
        check(!clearing && !running && Recovery.read(context) == null)
        val job = Batch(urls, DownloadLimits.arguments(context).toList(), Recovery.boot(context))
        DownloadQueue.begin(context, job, fromQueue)
        launch(context, job)
    }

    fun recover(c: Context) {
        if (running) return
        val job = Recovery.read(c) ?: return
        if (job.paused.isNotEmpty()) return
        val reason = Recovery.interrupted(c, job)
        if (reason.isNotEmpty()) Recovery.update(c) { it.copy(paused = reason) }
        else launch(c, job, true)
    }

    fun resume(c: Context) {
        if (running) return
        val job = Recovery.update(c) {
            it.copy(paused = "", attempts = 0, retryAt = 0, boot = Recovery.boot(c), started = System.currentTimeMillis())
        } ?: return
        launch(c, job, resume = true)
    }

    fun pause(c: Context, reason: String = "Paused") {
        Recovery.update(c) { it.copy(paused = reason) }
        status = "Pausing…"
    }

    fun cancel(c: Context) {
        val job = Recovery.update(c) { it.copy(cancelling = true, paused = "", retryAt = 0) } ?: return
        if (!running) launch(c, job)
    }

    private fun launch(c: Context, job: Batch, recovering: Boolean = false, resume: Boolean = false) {
        running = true
        completed.set(job.completed)
        transfers.reset()
        status = "Starting…"
        try {
            c.getSystemService(NotificationManager::class.java).cancel(3)
            c.startForegroundService(Intent(c, DownloadService::class.java)
                .putExtra("id", job.id).putExtra("recovering", recovering).putExtra("resume", resume))
        } catch (e: Exception) {
            running = false
            Recovery.update(c) { it.copy(paused = "Android blocked the start. Tap Resume to try again.") }
            status = ""
        }
    }
}
