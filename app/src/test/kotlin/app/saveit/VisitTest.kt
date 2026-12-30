package app.saveit

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import saveit.core.Failure

class VisitTest {
    private class Answer(url: String, val code: Int, val headers: Map<String, String>) : HttpURLConnection(URL(url)) {
        val sent = mutableMapOf<String, String>()
        override fun setRequestProperty(key: String, value: String) { sent[key] = value }
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = headers[name]
        override fun getHeaderFields() = headers.mapValues { listOf(it.value) }
        override fun getInputStream() = "page".byteInputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    private val asked = mutableListOf<Answer>()
    private fun visit(answers: Map<String, Pair<Int, Map<String, String>>>) = Visit("session=SECRET") { url ->
        val (code, headers) = answers.getValue(url)
        Answer(url, code, headers).also(asked::add)
    }

    @Test fun `cookies stay at home when the site redirects elsewhere`() {
        val visit = visit(mapOf(
            "https://www.pornhub.com/a" to (302 to mapOf("Location" to "https://evil.net/b", "set-cookie" to "x=1; path=/")),
            "https://evil.net/b" to (302 to mapOf("Location" to "https://www.pornhub.com/c", "set-cookie" to "session=PLANTED")),
            "https://www.pornhub.com/c" to (200 to emptyMap()),
        ))
        assertEquals("page", visit.page("https://www.pornhub.com/a"))
        assertEquals(listOf("session=SECRET", null, "session=SECRET; x=1"), asked.map { it.sent["Cookie"] })
        assertEquals("https://www.pornhub.com/c", visit.arrived)
    }

    @Test fun `never continues without encryption or forever`() {
        val home = "https://www.pornhub.com/a"
        assertThrows(IOException::class.java) { visit(mapOf(home to (301 to mapOf("Location" to "http://www.pornhub.com/a")))).page(home) }
        assertNull(asked.find { it.url.protocol == "http" })
        assertThrows(IOException::class.java) { visit(mapOf(home to (301 to mapOf("Location" to "/a")))).page(home) }
    }

    @Test fun `turned away once is tried again, twice is a block`() {
        val codes = ArrayDeque(listOf(403, 200, 429, 403))
        fun visit() = Visit(null, pause = 0) { Answer(it, codes.removeFirst(), emptyMap()) }
        assertEquals("page", visit().page("https://www.pornhub.com/a"))
        assertEquals(Failure.BLOCKED, assertThrows(EngineException::class.java) { visit().page("https://www.pornhub.com/a") }.failure)
        assertEquals(0, codes.size)
    }
}
