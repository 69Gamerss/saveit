package app.saveit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small pictures to choose from. In memory only, so nothing of them stays on the phone. */
internal object Pictures {
    private const val WIDE = 240
    private val kept = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().byteCount
    }
    private val few = Dispatchers.IO.limitedParallelism(4)

    fun ready(address: String): ImageBitmap? = kept[address]
    fun keep(address: String, picture: ImageBitmap) { kept.put(address, picture) }

    /** Null when it cannot be had. The choice works without it. */
    suspend fun load(address: String): ImageBitmap? = ready(address) ?: withContext(few) {
        try {
            // The picture servers need no sign-in, so they get none.
            val file = Visit(null, site = Site.INSTAGRAM).open(address, BrowseActivity.HOME).inputStream.use { it.readBytes() }
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(file, 0, file.size, size)
            val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, size.outWidth / WIDE); inPreferredConfig = Bitmap.Config.RGB_565 }
            BitmapFactory.decodeByteArray(file, 0, file.size, options)?.asImageBitmap()?.also { keep(address, it) }
        } catch (_: IOException) { null } catch (_: EngineException) { null }
    }
}
