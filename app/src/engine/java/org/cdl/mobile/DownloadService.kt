package org.cdl.mobile

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import kotlin.concurrent.thread

/** Called by Python on its event loop. Only the download worker starts another attempt. */
class BatchControl(private val context: Context, private val recovery: Boolean) {
    private var checkpoint = 0L
    var problem = ""
    fun issue(value: String) { if (value.isNotEmpty()) problem = value }

    fun shouldStop(): Boolean {
        val job = Recovery.read(context) ?: return true
        if (job.paused.isNotEmpty() || job.cancelling) return true
        val now = android.os.SystemClock.elapsedRealtime()
        if (job.completed != Engine.completed.get() && now - checkpoint >= 2000L) {
            Recovery.update(context) { it.copy(completed = Engine.completed.get()) }
            checkpoint = now
        }
        if (!Recovery.network(context, recovery && Recovery.policy(context).wifi)) {
            issue("offline")
            return true
        }
        return false
    }
}

class DownloadService : Service() {
    private var busy = false
    private val output by lazy { File(filesDir, "staging").apply { mkdirs() } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (busy) return START_REDELIVER_INTENT
        val job = Recovery.read(this)
        if (job == null || job.id != intent?.getStringExtra("id") || job.paused.isNotEmpty()) {
            Engine.running = false
            stopSelf()
            return START_NOT_STICKY
        }
        val restored = flags and START_FLAG_REDELIVERY != 0 || !Engine.running || intent.getBooleanExtra("recovering", false)
        busy = true
        Engine.running = true
        Engine.completed.set(job.completed)
        startForeground(1, Recovery.notice(this, "Preparing downloads…", true))
        thread(name = "Cyberdrop") {
            try {
                if (restored) {
                    val reason = Recovery.interrupted(this, job)
                    if (reason.isNotEmpty()) Engine.pause(this, reason)
                    else Recovery.update(this) { it.copy(attempts = it.attempts + 1) }
                }
                process(restored || intent.getBooleanExtra("resume", false))
            } catch (e: Exception) {
                val reason = if (storageError(e)) "Storage full. Free space and resume."
                    else "Interrupted. Tap Resume to try again."
                Engine.status = "Download interrupted.\n${e.message}"
                runCatching { Recovery.update(this) { it.copy(paused = it.paused.ifEmpty { reason }) } }
            } finally {
                mainExecutor.execute {
                    val pending = Recovery.read(this)
                    busy = false
                    Engine.running = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    if (pending != null) {
                        if (!Engine.status.startsWith("Download interrupted.")) Engine.status = ""
                        if (pending.paused != "Paused") Recovery.remind(this, pending.paused.ifEmpty { "Tap to resume" })
                    }
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun status(text: String) {
        if (Engine.status == text) return
        Engine.status = text
        getSystemService(NotificationManager::class.java).notify(1, Recovery.notice(this, text, true))
    }

    private fun process(recovering: Boolean) {
        var retry = recovering
        var log = ""
        while (true) {
            val job = Recovery.read(this) ?: return
            if (job.paused.isNotEmpty()) return
            if (job.exporting || job.cancelling) {
                status("Saving to Downloads/CDL…")
                val latest = Engine.transfers.snapshot().filter { it.complete }.map { it.path }.reversed()
                val count = exportDownloads(this, output, latest) ?: return
                val cancelled = Recovery.read(this)?.cancelling == true
                Recovery.update(this) { null }
                val unit = if (count == 1) "file" else "files"
                Engine.status = (if (cancelled) "Cancelled. " else "") + "Saved $count $unit to Downloads/CDL\n$log".trimEnd()
                return
            }
            val policy = Recovery.policy(this)
            val wifi = retry && policy.wifi
            val remaining = job.retryAt - System.currentTimeMillis()
            if (!Recovery.network(this, wifi) || remaining > 0) {
                if (!policy.automatic) {
                    Engine.pause(this, "Waiting for a connection. Tap Resume when ready.")
                    return
                }
                status(when {
                    remaining > 0 -> "Waiting to retry · attempt ${job.attempts} of ${policy.maximum}"
                    wifi -> "Waiting for Wi-Fi…"
                    else -> "Waiting for internet…"
                })
                Thread.sleep(1000)
                retry = true
                continue
            }
            status(if (retry) "Recovering downloads…" else "Finding files…")
            Engine.transfers.reset()
            val control = BatchControl(this, retry)
            try {
                val home = File(filesDir, "profile").apply { mkdirs() }
                if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
                log = Python.getInstance().getModule("bridge").callAttr(
                    "download", home.path, output.path, job.links.toTypedArray(), job.limits.toTypedArray(),
                    Engine.completed, Engine.transfers, applicationInfo.nativeLibraryDir, control
                ).toString()
            } catch (e: Exception) {
                if (storageError(e)) control.issue("storage")
                else if (control.problem.isEmpty() && !control.shouldStop()) throw e
            }
            Recovery.update(this) {
                val current = it.copy(completed = Engine.completed.get())
                when {
                    it.paused.isNotEmpty() || it.cancelling -> current
                    control.problem == "storage" -> current.copy(paused = "Storage full. Free space and resume.")
                    control.problem == "failed" -> current.copy(paused = "Engine stopped. Check the links and resume.")
                    control.problem.isEmpty() -> current.copy(exporting = true)
                    else -> current.retry(Recovery.policy(this), control.problem)
                }
            }
            retry = true
        }
    }

    private fun storageError(e: Exception) = listOf("ENOSPC", "no space left", "disk is full", "insufficient free space")
        .any { e.toString().contains(it, ignoreCase = true) }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Engine.pause(this, "Android ended the background session. Tap Resume.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
}

fun Batch.retry(policy: Policy, issue: String): Batch {
    if (!policy.automatic) return copy(paused = "Interrupted. Automatic recovery is off.")
    if (attempts >= policy.maximum) return copy(paused = "Recovery limit reached")
    val delay = when (issue) {
        "offline" -> 0L
        "limited" -> 300_000L
        else -> 15_000L
    }
    return copy(attempts = attempts + 1, retryAt = System.currentTimeMillis() +
        (delay shl attempts.coerceAtMost(6)).coerceAtMost(3_600_000L))
}
