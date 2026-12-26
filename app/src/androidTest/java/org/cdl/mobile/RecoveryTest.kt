package org.cdl.mobile

import android.app.Instrumentation
import android.content.Intent
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Only called in the isolated test package. No remote media or user files. */
fun Instrumentation.verifyRecovery() {
    val c = targetContext
    check(c.packageName.endsWith(".mediatest"))
    val root = File(c.filesDir, "staging")
    val later = "https://example.org/later.jpg"
    fun await(label: String, test: () -> Boolean) {
        repeat(300) {
            if (test()) return
            Thread.sleep(100)
        }
        error("$label: ${Engine.status} ${Recovery.read(c)?.paused}")
    }
    val sample = kotlin.random.Random.nextBytes(4 * 1024 * 1024)
    val resumed = AtomicInteger()
    val name = "dropflow-test-${System.nanoTime()}.mp4"
    ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        client.use {
                            val reader = it.getInputStream().bufferedReader()
                            val method = reader.readLine().substringBefore(' ')
                            val headers = generateSequence { reader.readLine() }.takeWhile { s -> s.isNotEmpty() }.toList()
                            val offset = headers.find { h -> h.startsWith("Range:", true) }
                                ?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
                            val response = if (offset == 0) "200 OK" else {
                                resumed.set(offset)
                                "206 Partial Content\r\nContent-Range: bytes $offset-${sample.lastIndex}/${sample.size}"
                            }
                            val out = it.getOutputStream()
                            out.write(("HTTP/1.1 $response\r\nContent-Type: video/mp4\r\n" +
                                "Accept-Ranges: bytes\r\nContent-Length: ${sample.size - offset}\r\nConnection: close\r\n\r\n").toByteArray())
                            if (method == "GET") for (i in offset until sample.size step 32768) {
                                out.write(sample, i, minOf(32768, sample.size - i))
                                Thread.sleep(35)
                            }
                        }
                    }
                }
            }
        }
        val url = "http://127.0.0.1:${server.localPort}/$name"
        val job = Batch(listOf(url), DownloadLimits.arguments(c).toList(), Recovery.boot(c))
        check(Batch.decode(job.encode()) == job)
        check(job.copy(attempts = 5).retry(Policy(), "offline").paused.isNotEmpty())
        check(job.retry(Policy(), "limited").retryAt > System.currentTimeMillis())
        check(job.retry(Policy(automatic = false), "offline").paused.isNotEmpty())
        val activity = startActivitySync(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        runOnMainSync {
            DownloadQueue.add(c, Intent().putExtra(Intent.EXTRA_TEXT, later))
            Engine.start(c, arrayListOf(url), false)
        }
        await("first transfer") { Engine.transfers.snapshot().any { it.received > 100000 } }
        runOnMainSync { Engine.pause(c) }
        await("pause") { !Engine.running }
        check(Recovery.read(c)?.paused == "Paused")
        check(root.walk().any { it.name.endsWith(".part") && it.length() > 0 })
        runOnMainSync { Engine.recover(c) }
        check(!Engine.running)
        runOnMainSync { Engine.resume(c) }
        await("resume") { !Engine.running }
        check(Recovery.read(c) == null) { "Resume: ${Recovery.read(c)?.paused} ${Engine.status}" }
        check(resumed.get() > 0) { "Missing Range request: ${Engine.status}" }
        val file = savedFiles(c).single { it.name == name }
        check(c.contentResolver.openInputStream(file.uri)!!.use { it.readBytes() }.contentEquals(sample))
        // Simulate a kill between publishing and removing the staged copy.
        val staged = File(root, name).apply { writeBytes(sample) }
        val journal = c.getSharedPreferences("export", 0)
        check(journal.edit().putString("uri", file.uri.toString()).putString("path", name).commit())
        reconcileExport(c, root)
        check(!staged.exists() && savedFiles(c).count { it.name == name } == 1)
        c.contentResolver.delete(file.uri, null, null)

        // Simulate process death during an incomplete MediaStore copy.
        staged.writeBytes(sample)
        val values = android.content.ContentValues().apply {
            put("_display_name", name)
            put("relative_path", "Download/CDL/")
            put("is_pending", 1)
        }
        val pending = checkNotNull(c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        check(journal.edit().putString("uri", pending.toString()).putString("path", name).commit())
        check(exportDownloads(c, root, emptyList()) == 1)
        val recovered = savedFiles(c).single { it.name == name }
        check(c.contentResolver.openInputStream(recovered.uri)!!.use { it.readBytes() }.contentEquals(sample))
        c.contentResolver.delete(recovered.uri, null, null)
        check(Recovery.interrupted(c, job.copy(boot = -2)) == "Phone restarted")
        check(Recovery.interrupted(c, job.copy(attempts = 5)) == "Recovery limit reached")
        runOnMainSync {
            DownloadQueue.begin(c, job.copy(links = listOf(url.replace(name, "cancel-$name"))), false)
            Engine.recover(c)
        }
        await("recover") { Engine.transfers.snapshot().any { it.received > 100000 } }
        check(Recovery.read(c)?.attempts == 1)
        runOnMainSync { Engine.cancel(c) }
        await("cancel") { !Engine.running }
        check(Recovery.read(c) == null)
        check(DownloadQueue.read(c) == listOf(later))
        clearPartialFiles(root)
        check(root.walk().none { it.name.endsWith(".part") })
        runOnMainSync { activity.finish() }
    }
}
