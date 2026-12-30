package app.saveit

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The downloaded file is not a newer SaveIt signed with the same key. */
class UntrustedUpdateException(message: String) : IOException(message)

/** Finds and downloads new versions from the public releases page. Call it off the main thread. */
class Updater(private val context: Context, private val releases: String = RELEASES) {
    private val folder = File(context.cacheDir, "update")

    fun latestVersion(): String {
        // The web page, not api.github.com: the API answers only 60 requests an hour per internet connection.
        val connection = connect("$releases/latest").apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
        }
        try {
            val target = connection.getHeaderField("Location")
            return target?.let(VERSION_PAGE::find)?.groupValues?.get(1)
                ?: throw IOException("No version in answer ${connection.responseCode}")
        } finally {
            connection.disconnect()
        }
    }

    /** Returns the checked APK. If anything is wrong with it, it is deleted and an exception is thrown. */
    fun download(version: String, onProgress: (Float) -> Unit): File {
        folder.deleteRecursively()
        folder.mkdirs()
        val name = "SaveIt-$version-${Build.SUPPORTED_ABIS.first { it in ABIS }}.apk"
        val file = File(folder, name)
        try {
            fetch("$releases/download/v$version/$name", file, onProgress)
            verify(file)
            return file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun fetch(address: String, file: File, onProgress: (Float) -> Unit) {
        val connection = connect(address)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Answer ${connection.responseCode}")
            val size = connection.contentLengthLong
            if (size !in 1..MAX_SIZE) throw IOException("Unexpected size $size")
            var done = 0L
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(done.toFloat() / size)
                    }
                }
            }
            if (done != size) throw IOException("Got $done of $size bytes")
        } finally {
            connection.disconnect()
        }
    }

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        // Android's own value would tell the server which phone this is.
        setRequestProperty("User-Agent", "SaveIt")
        // Otherwise Android asks for a compressed answer and hides the size.
        setRequestProperty("Accept-Encoding", "identity")
    }

    // Android checks the key again when it installs, but would accept a different app. This does not.
    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures") // Android 10 reads the signers of a file only with the old flag.
    private fun verify(apk: File) {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val new = context.packageManager.getPackageArchiveInfo(apk.path, flags) ?: throw UntrustedUpdateException("Not an app")
        val own = context.packageManager.getPackageInfo(context.packageName, flags)
        if (new.packageName != own.packageName) throw UntrustedUpdateException("Another app: ${new.packageName}")
        if (new.longVersionCode <= own.longVersionCode) throw UntrustedUpdateException("Not newer: ${new.longVersionCode}")
        val signers = signers(new)
        if (signers.isEmpty()) throw UntrustedUpdateException("No readable signature")
        if (signers != signers(own)) throw UntrustedUpdateException("Another key")
    }

    private fun signers(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { signer ->
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()

    companion object {
        private const val RELEASES = "https://github.com/69Gamerss/saveit/releases"
        private const val MAX_SIZE = 200_000_000L
        private val ABIS = setOf("arm64-v8a", "armeabi-v7a")
        private val VERSION_PAGE = Regex("""/releases/tag/v(\d{1,6}(?:\.\d{1,6}){1,2})$""")

        fun isNewer(version: String, than: String): Boolean {
            val new = version.split('.').map(String::toInt)
            val old = than.split('.').map(String::toInt)
            for (i in 0 until maxOf(new.size, old.size)) {
                val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
                if (difference != 0) return difference > 0
            }
            return false
        }
    }
}
