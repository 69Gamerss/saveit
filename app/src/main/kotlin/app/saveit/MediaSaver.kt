package app.saveit

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import saveit.core.Choice

/** Puts finished files where they belong. Hidden ones stay in the app's own storage. */
class MediaSaver(private val context: Context) {
    private val hidden = File(context.filesDir, "hidden")

    fun save(file: File, choice: Choice, hide: Boolean): Uri {
        if (hide) {
            val target = File(hidden.apply { mkdirs() }, "${System.currentTimeMillis()} ${file.name}")
            if (!file.renameTo(target)) file.copyTo(target)
            return FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        }
        val (table, folder) = when (choice) {
            is Choice.Video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "Movies/"
            Choice.Audio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "Music/"
            Choice.Photo -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "Pictures/"
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(table, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, type(file, choice))
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder + context.getString(R.string.app_name))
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
        fun type(file: File, choice: Choice): String {
            val audio = choice is Choice.Audio
            return when (file.extension.lowercase()) {
                "mp4" -> if (audio) "audio/mp4" else "video/mp4"
                "m4a" -> "audio/mp4"
                "webm" -> if (audio) "audio/webm" else "video/webm"
                "mkv" -> "video/x-matroska"
                "mp3" -> "audio/mpeg"
                "jpg" -> "image/jpeg"
                "webp" -> "image/webp"
                "heic" -> "image/heic"
                "png" -> "image/png"
                else -> any(choice)
            }
        }

        fun any(choice: Choice) = when (choice) { is Choice.Video -> "video/*"; Choice.Audio -> "audio/*"; Choice.Photo -> "image/*" }
    }
}
