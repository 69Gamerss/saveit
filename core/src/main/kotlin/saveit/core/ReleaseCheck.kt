package saveit.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import org.bouncycastle.openpgp.PGPException
import org.bouncycastle.openpgp.PGPSignatureList
import org.bouncycastle.openpgp.PGPUtil
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory
import org.bouncycastle.openpgp.bc.BcPGPPublicKeyRingCollection
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider

class UntrustedReleaseException(message: String) : IOException(message)

/** Accepts a yt-dlp file only when its checksum list is signed with the key shipped in this app. */
object ReleaseCheck {
    fun verify(file: ByteArray, name: String, sums: ByteArray, signature: ByteArray, key: ByteArray) {
        if (!signed(sums, signature, key)) throw UntrustedReleaseException("Checksum list is not signed by yt-dlp")
        val expected = sums.decodeToString().lineSequence().map { it.trim().split(Regex("""\s+\*?"""), limit = 2) }
            .firstOrNull { it.size == 2 && it[1] == name }?.first() ?: throw UntrustedReleaseException("$name is not in the list")
        val actual = MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }
        if (!actual.equals(expected, ignoreCase = true)) throw UntrustedReleaseException("Checksum does not match")
    }

    private fun signed(data: ByteArray, signature: ByteArray, key: ByteArray): Boolean = try {
        val keys = BcPGPPublicKeyRingCollection(PGPUtil.getDecoderStream(ByteArrayInputStream(key)))
        val signatures = BcPGPObjectFactory(PGPUtil.getDecoderStream(ByteArrayInputStream(signature))).nextObject() as? PGPSignatureList
        signatures != null && signatures.any { one ->
            val signer = keys.getPublicKey(one.keyID) ?: return@any false
            one.init(BcPGPContentVerifierBuilderProvider(), signer)
            one.update(data)
            one.verify()
        }
    } catch (_: PGPException) { false } catch (_: IOException) { false } catch (_: RuntimeException) { false }
}
