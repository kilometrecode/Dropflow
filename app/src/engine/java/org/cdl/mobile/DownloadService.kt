package org.cdl.mobile

import android.app.*
import android.content.Intent
import android.os.IBinder
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import kotlin.concurrent.thread

class DownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Engine.running) {
            Engine.status = "A batch is already running. Try again when it finishes."
            return START_NOT_STICKY
        }
        val links = requireNotNull(intent?.getStringArrayListExtra("links"))
        val limits = DownloadLimits.arguments(this)
        val channel = NotificationChannel("batch", "Downloads", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, channel.id)
            .setSmallIcon(R.drawable.download).setContentTitle("Dropflow is downloading")
            .setContentIntent(open).setOngoing(true).build())
        if (intent?.getBooleanExtra("fromQueue", false) == true) DownloadQueue.remove(this, links)
        Engine.completed.set(0)
        Engine.transfers.reset()
        Engine.running = true
        Engine.status = "Processing ${links.size} link(s)…"
        thread(name = "Cyberdrop") {
            try {
                val home = File(filesDir, "profile").apply { mkdirs() }
                val output = File(filesDir, "staging").apply { mkdirs() }
                if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
                val log = Python.getInstance().getModule("bridge").callAttr(
                    "download", home.path, output.path, links.toTypedArray(), limits, Engine.completed, Engine.transfers,
                    applicationInfo.nativeLibraryDir
                ).toString()
                Engine.status = "Saving to Downloads/CDL…"
                val latest = Engine.transfers.snapshot().filter { it.complete }.map { it.path }.reversed()
                val count = exportDownloads(contentResolver, output, latest)
                val unit = if (count == 1) "file" else "files"
                Engine.status = "Saved $count $unit to Downloads/CDL\n$log"
            } catch (e: Exception) {
                Engine.status = "Download failed.\n${e.message}"
            } finally {
                mainExecutor.execute {
                    Engine.running = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Engine.status = "Android ended the background session."
        stopSelf()
    }
}
