package org.cdl.mobile

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.*

data class SavedFile(val name: String, val album: String, val bytes: Long, val time: Long, val uri: Uri)

// Only list files exported by this package. No access to other apps' downloads is needed.
fun savedFiles(context: Context): List<SavedFile> = buildList {
    val source = MediaStore.Downloads.EXTERNAL_CONTENT_URI
    val columns = arrayOf("_id", DISPLAY_NAME, RELATIVE_PATH, SIZE, DATE_ADDED)
    context.contentResolver.query(source, columns, "$OWNER_PACKAGE_NAME = ? AND $IS_PENDING = 0",
        arrayOf(context.packageName), "$DATE_ADDED DESC, _id DESC")?.use { rows ->
        while (rows.moveToNext()) {
            val path = rows.getString(2) ?: continue
            if (!path.startsWith("Download/CDL/")) continue
            add(SavedFile(rows.getString(1), path.removePrefix("Download/CDL/").trimEnd('/'),
                rows.getLong(3), rows.getLong(4) * 1000, ContentUris.withAppendedId(source, rows.getLong(0))))
        }
    }
}
