package org.cdl.mobile

import android.content.ContentResolver
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.*
import java.io.File
import java.nio.file.Files

// MediaStore publishes only finished copies. A failed copy stays in private staging.
fun exportDownloads(resolver: ContentResolver, root: File, latest: List<String>): Int {
    val files = root.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) && !it.name.endsWith(".cdl_hls") }
    // Publish the latest completions last so MediaStore preserves their order.
    val order = files.filter { it.isFile }.sortedBy { latest.indexOf(it.path) }
    var count = 0
    for (file in order) {
        if (!file.isFile || Files.isSymbolicLink(file.toPath()) ||
            file.name.endsWith(".part") || file.name.endsWith(".cdl_hls")) continue
        val album = file.parentFile!!.relativeTo(root).path
        val row = ContentValues().apply {
            put(DISPLAY_NAME, file.name)
            put(RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CDL/$album")
            put(IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { target ->
                file.inputStream().use { it.copyTo(target) }
            }
            check(resolver.update(uri, ContentValues().apply { put(IS_PENDING, 0) }, null, null) == 1)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        check(file.delete()) { "Could not remove exported copy from staging" }
        count++
    }
    return count
}
