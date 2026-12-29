package app.videosaver

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/** Puts finished files where they belong. Hidden ones stay in the app's own storage. */
class MediaSaver(private val context: Context) {
    private val hidden = File(context.noBackupFilesDir, "hidden")

    fun save(file: File, audio: Boolean, hide: Boolean): Uri {
        if (hide) {
            val target = File(hidden.apply { mkdirs() }, "${System.currentTimeMillis()} ${file.name}")
            if (!file.renameTo(target)) file.copyTo(target)
            return FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        }
        val table = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val resolver = context.contentResolver
        val uri = resolver.insert(table, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, type(file, audio))
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (audio) "Music/" else "Movies/") + context.getString(R.string.app_name))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("Gallery refused the file")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Gallery refused the file")).use { output -> file.inputStream().use { it.copyTo(output) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun delete(uri: Uri) { context.contentResolver.delete(uri, null, null) }

    companion object {
        fun type(file: File, audio: Boolean) = when (file.extension.lowercase()) {
            "mp4" -> if (audio) "audio/mp4" else "video/mp4"
            "m4a" -> "audio/mp4"
            "webm" -> if (audio) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            else -> if (audio) "audio/*" else "video/*"
        }
    }
}
