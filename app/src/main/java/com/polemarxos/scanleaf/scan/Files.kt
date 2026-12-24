package com.polemarxos.scanleaf.scan

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

object Files {
    const val FOLDER = "ScanLeaf"

    /** Saves into Download/ScanLeaf and returns the name it got. */
    fun save(c: Context, f: File, name: String, mime: String): String {
        val r = c.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/$FOLDER")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("cannot save")
        try {
            (r.openOutputStream(u) ?: throw IOException("cannot save")).use { o -> f.inputStream().use { it.copyTo(o) } }
            r.update(u, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { r.delete(u, null, null); throw e }
        return name(c, u) ?: name
    }

    fun name(c: Context, u: Uri): String? = runCatching {
        c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/')
}
