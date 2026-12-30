package saveit.core

import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

/** With the real release 2026.12.12, which is also the engine shipped in the app. */
class ReleaseCheckTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private val raw = File("../app/src/main/res/raw")
    private val engine = File(raw, "ytdlp").readBytes()
    private val key = File(raw, "ytdlp_key").readBytes()
    private val sums = resource("SHA2-256SUMS")
    private val signature = resource("SHA2-256SUMS.sig")
    private fun refused(block: () -> Unit) { assertThrows(UntrustedReleaseException::class.java) { block() } }

    @Test fun `real release is accepted`() = ReleaseCheck.verify(engine, "yt-dlp", sums, signature, key)

    @Test fun `anything changed is refused`() {
        val other = engine.copyOf().also { it[100] = (it[100] + 1).toByte() }
        refused { ReleaseCheck.verify(other, "yt-dlp", sums, signature, key) }
        refused { ReleaseCheck.verify(engine, "yt-dlp", sums + "\n".toByteArray(), signature, key) }
        refused { ReleaseCheck.verify(engine, "yt-dlp", sums, signature.copyOf().also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() }, key) }
        refused { ReleaseCheck.verify(engine, "yt-dlp", sums, ByteArray(0), key) }
        refused { ReleaseCheck.verify(engine, "yt-dlp", sums, signature, ByteArray(0)) }
        refused { ReleaseCheck.verify(engine, "missing", sums, signature, key) }
    }
}
