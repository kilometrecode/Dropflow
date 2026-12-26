package org.cdl.mobile

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.*
import java.io.File
import java.nio.file.Files

private fun File.segmentFolder() = name.endsWith(".cdl_hls") || name.endsWith(".cdl_hsl")

fun clearPartialFiles(root: File) {
    if (!root.isDirectory || Files.isSymbolicLink(root.toPath())) return
    root.walkBottomUp().onEnter { !Files.isSymbolicLink(it.toPath()) }.forEach {
        if (Files.isSymbolicLink(it.toPath())) return@forEach
        if (it.isDirectory && it.segmentFolder()) {
            Files.walk(it.toPath()).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        } else if (it.isFile && it.name.endsWith(".part")) check(it.delete())
    }
}

/** A published row can survive process death before its private copy is removed. */
internal fun reconcileExport(context: Context, root: File) {
    val journal = context.getSharedPreferences("export", Context.MODE_PRIVATE)
    val uri = Uri.parse(journal.getString("uri", null) ?: return)
    val file = File(root, checkNotNull(journal.getString("path", null)))
    check(file.canonicalPath.startsWith(root.canonicalPath + File.separator))
    val resolver = context.contentResolver
    val pending = checkNotNull(resolver.query(uri, arrayOf(IS_PENDING), null, null, null)).use {
        if (it.moveToFirst()) it.getInt(0) else null
    }
    when (pending) {
        0 -> Files.deleteIfExists(file.toPath())
        1 -> resolver.delete(uri, null, null)
    }
    check(journal.edit().clear().commit())
}

// Null means the user paused. Only finished copies are visible in Downloads.
fun exportDownloads(context: Context, root: File, latest: List<String>): Int? {
    val resolver = context.contentResolver
    val journal = context.getSharedPreferences("export", Context.MODE_PRIVATE)
    reconcileExport(context, root)
    val files = root.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) && !it.segmentFolder() }
        .onFail { _, error -> throw error }
    val order = files.filter { it.isFile }.sortedBy { latest.indexOf(it.path) }
    var count = 0
    for (file in order) {
        if (Files.isSymbolicLink(file.toPath()) || file.name.endsWith(".part") || file.segmentFolder()) continue
        if (!Recovery.read(context)?.paused.isNullOrEmpty()) return null
        val album = file.parentFile!!.relativeTo(root).path
        val row = ContentValues().apply {
            put(DISPLAY_NAME, file.name)
            put(RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CDL/$album")
            put(IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row))
        try {
            check(journal.edit().putString("uri", uri.toString())
                .putString("path", file.relativeTo(root).path).commit())
            checkNotNull(resolver.openOutputStream(uri)).use { target ->
                file.inputStream().use { source ->
                    val buffer = ByteArray(256 * 1024)
                    var lastCheck = System.nanoTime()
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        target.write(buffer, 0, n)
                        if (System.nanoTime() - lastCheck > 400_000_000L) {
                            if (!Recovery.read(context)?.paused.isNullOrEmpty()) return null
                            lastCheck = System.nanoTime()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        check(resolver.update(uri, ContentValues().apply { put(IS_PENDING, 0) }, null, null) == 1)
        check(file.delete()) { "Could not remove exported copy from staging" }
        check(journal.edit().clear().commit())
        count++
    }
    return count
}
