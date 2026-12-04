package tachiyomi.source.local.io.novel

import org.jsoup.nodes.Entities
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * A chapter of a plain text book.
 *
 * @param title the heading line the chapter starts with, or null for text before the first heading.
 */
data class TextChapter(
    val title: String?,
    val html: String,
)

/**
 * Reads plain text books: detects the encoding and splits the text into chapters on heading lines.
 */
object TextBook {

    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")
    private val GB18030: Charset = Charset.forName("GB18030")

    private val headingRegex = Regex(
        """^\s*(?:(?:chapter|prologue|epilogue|interlude|afterword|part)\b.*|第.{1,9}[章回节].*)$""",
        RegexOption.IGNORE_CASE,
    )

    // Longer lines are prose that happens to start with a heading word
    private const val MAX_HEADING_LENGTH = 80

    // Above this share of non-ASCII bytes, text that isn't UTF-8 is most likely a double-byte CJK encoding
    private const val CJK_HIGH_BYTE_RATIO = 0.3

    fun decode(bytes: ByteArray): String {
        val (charset, bomLength) = detectCharset(bytes)
        return String(bytes, bomLength, bytes.size - bomLength, charset)
    }

    /**
     * Returns the charset of [bytes] and the length of its byte order mark.
     */
    fun detectCharset(bytes: ByteArray): Pair<Charset, Int> {
        fun startsWith(vararg prefix: Int) =
            bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it].toByte() }

        return when {
            startsWith(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3
            startsWith(0xFF, 0xFE) -> Charsets.UTF_16LE to 2
            startsWith(0xFE, 0xFF) -> Charsets.UTF_16BE to 2
            decodesStrictly(bytes, Charsets.UTF_8) -> Charsets.UTF_8 to 0
            looksCjk(bytes) && decodesStrictly(bytes, GB18030) -> GB18030 to 0
            else -> WINDOWS_1252 to 0
        }
    }

    private fun decodesStrictly(bytes: ByteArray, charset: Charset): Boolean {
        return try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    private fun looksCjk(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        return bytes.count { it < 0 }.toDouble() / bytes.size >= CJK_HIGH_BYTE_RATIO
    }

    /**
     * Splits [text] into chapters at heading lines. Text before the first heading is a chapter of its own when
     * it isn't blank; text without headings is a single chapter.
     */
    fun split(text: String): List<TextChapter> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val chapters = mutableListOf<TextChapter>()
        var title: String? = null
        val body = mutableListOf<String>()

        fun flush() {
            if (title != null || body.any { it.isNotBlank() }) {
                chapters.add(TextChapter(title, toHtml(title, body)))
            }
            body.clear()
        }

        lines.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.length <= MAX_HEADING_LENGTH && headingRegex.matches(trimmed)) {
                flush()
                title = trimmed
            } else {
                body.add(line)
            }
        }
        flush()
        return chapters
    }

    /**
     * Paragraphs are blocks separated by blank lines, with hard-wrapped lines joined; text without blank lines
     * has a paragraph per line.
     */
    private fun toHtml(title: String?, lines: List<String>): String {
        val text = lines.joinToString("\n").trim('\n')
        val paragraphs = if (Regex("""\n[ \t]*\n""").containsMatchIn(text)) {
            text.split(Regex("""\n[ \t]*\n+""")).map { block -> block.lines().joinToString(" ") { it.trim() } }
        } else {
            text.lines()
        }
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return buildString {
            title?.let { append("<h2>").append(Entities.escape(it)).append("</h2>") }
            paragraphs.forEach { append("<p>").append(Entities.escape(it)).append("</p>") }
        }
    }
}
