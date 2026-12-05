package com.omnikey.keyboard.media

import android.content.ClipDescription
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Sends GIFs and stickers into apps that accept images (WhatsApp, Messages, Discord…). */
object MediaCommitter {

    fun supports(editorInfo: EditorInfo?, mime: String): Boolean {
        val types = editorInfo?.let { EditorInfoCompat.getContentMimeTypes(it) } ?: return false
        return types.any { ClipDescription.compareMimeTypes(mime, it) }
    }

    /** Returns true if the image was sent; false means the app does not take images. */
    fun commit(context: Context, ic: InputConnection?, editorInfo: EditorInfo?, file: File, mime: String, link: String?): Boolean {
        if (ic == null || editorInfo == null || !supports(editorInfo, mime)) return false
        val uri = FileProvider.getUriForFile(context, context.packageName + ".media", file)
        val info = InputContentInfoCompat(
            uri,
            ClipDescription(file.name, arrayOf(mime)),
            link?.let { Uri.parse(it) }
        )
        val flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
        return InputConnectionCompat.commitContent(ic, editorInfo, info, flags, null)
    }

    suspend fun download(context: Context, url: String, ext: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "media").apply { mkdirs() }
        // Keep the cache small
        dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(40)?.forEach { it.delete() }
        val out = File(dir, "omnikey_${url.hashCode().toUInt()}.$ext")
        if (out.exists() && out.length() > 0) return@withContext out
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
        } finally { conn.disconnect() }
        out
    }

    fun mimeFor(file: File) = when (file.extension.lowercase()) {
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "image/png"
    }
}
