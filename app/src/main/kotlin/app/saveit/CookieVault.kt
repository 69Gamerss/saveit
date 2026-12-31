package app.saveit

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.net.URI
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Site(val label: String, val domain: String, val signIn: String,
    /** Cookie that exists only after signing in, where known. */
    val proof: String?) {
    INSTAGRAM("Instagram", "instagram.com", "https://www.instagram.com/accounts/login/", "sessionid"),
    FACEBOOK("Facebook", "facebook.com", "https://m.facebook.com/login/", "c_user"),
    TIKTOK("TikTok", "tiktok.com", "https://www.tiktok.com/login", "sessionid"),
    PORNHUB("Pornhub", "pornhub.com", "https://www.pornhub.com/login", null);

    companion object {
        fun of(url: String): Site? {
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return null
            return entries.find { host == it.domain || host.endsWith(".${it.domain}") }
        }
    }
}

interface Sealer { fun seal(data: ByteArray): ByteArray; fun open(data: ByteArray): ByteArray }

/** The key never leaves the phone's key store. */
class KeystoreSealer : Sealer {
    private val key: SecretKey by lazy {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(NAME, null) as SecretKey?
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
    }

    override fun seal(data: ByteArray): ByteArray = Cipher.getInstance(MODE).run { init(Cipher.ENCRYPT_MODE, key); iv + doFinal(data) }
    override fun open(data: ByteArray): ByteArray = Cipher.getInstance(MODE).run {
        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12)); doFinal(data, 12, data.size - 12)
    }

    private companion object { const val NAME = "cookies"; const val MODE = "AES/GCM/NoPadding" }
}

/** Sign-ins, one encrypted file per site. A cookie is as good as a password: never log one. */
class CookieVault(private val context: Context, private val sealer: Sealer = KeystoreSealer()) {
    private fun file(site: Site) = File(File(context.noBackupFilesDir, "signins").apply { mkdirs() }, site.name)

    fun signedIn(site: Site) = file(site).exists()
    @Synchronized fun save(site: Site, header: String) = file(site).writeBytes(sealer.seal(header.toByteArray()))
    @Synchronized fun forget(site: Site) { file(site).delete() }

    @Synchronized fun header(site: Site): String? = file(site).takeIf(File::exists)?.let {
        try { sealer.open(it.readBytes()).decodeToString() } catch (_: GeneralSecurityException) {
            Log.w("SaveIt", "Sign-in for ${site.label} cannot be read any more")
            it.delete()
            null
        }
    }

    /** Readable copy for one run of the engine, for this link's site only. The caller deletes it. */
    fun export(url: String): File? {
        val site = Site.of(url) ?: return null
        val header = header(site) ?: return null
        return File.createTempFile("session", null, context.cacheDir).apply { writeText(netscape(site, header)) }
    }

    fun deleteLeftovers() { context.cacheDir.listFiles { file -> file.name.startsWith("session") }?.forEach(File::delete) }

    companion object {
        fun netscape(site: Site, header: String) = buildString {
            append("# Netscape HTTP Cookie File\n")
            header.split(';').map(String::trim).filter { '=' in it && it.none { c -> c == '\t' || c == '\n' || c == '\r' } }.forEach {
                append(".${site.domain}\tTRUE\t/\tTRUE\t0\t${it.substringBefore('=')}\t${it.substringAfter('=')}\n")
            }
        }
    }
}
