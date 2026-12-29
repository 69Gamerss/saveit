package videosaver.core

object Links {
    private val LINK = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The first web link in shared or pasted text. Apps like to put words around the link. */
    fun find(text: String): String? = LINK.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '…')
}
