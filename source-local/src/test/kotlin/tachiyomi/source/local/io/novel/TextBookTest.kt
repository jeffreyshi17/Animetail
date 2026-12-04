package tachiyomi.source.local.io.novel

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.charset.Charset

class TextBookTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("encodings")
    fun `decodes the text in its encoding`(case: String, bytes: ByteArray, charset: String) {
        TextBook.detectCharset(bytes).first shouldBe Charset.forName(charset)
        TextBook.decode(bytes) shouldBe TEXT
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("splits")
    fun `splits chapters on heading lines`(case: String, text: String, titles: List<String?>) {
        TextBook.split(text).map { it.title } shouldContainExactly titles
    }

    @org.junit.jupiter.api.Test
    fun `paragraphs join hard-wrapped lines and are escaped`() {
        val html = TextBook.split("Chapter 1\n\nA long line\nwrapped here.\n\nSmall <b> & big.\n").single().html
        html shouldBe "<h2>Chapter 1</h2><p>A long line wrapped here.</p><p>Small &lt;b&gt; &amp; big.</p>"
    }

    @org.junit.jupiter.api.Test
    fun `text without blank lines has a paragraph per line`() {
        val html = TextBook.split("Line one.\nLine two.").single().html
        html shouldContain "<p>Line one.</p><p>Line two.</p>"
    }

    companion object {
        private const val TEXT = "Café crème, naïve résumé"

        @JvmStatic
        fun encodings() = listOf(
            Arguments.of(
                "UTF-8 BOM",
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + TEXT.toByteArray(),
                "UTF-8",
            ),
            Arguments.of(
                "UTF-16LE BOM",
                byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + TEXT.toByteArray(Charsets.UTF_16LE),
                "UTF-16LE",
            ),
            Arguments.of(
                "UTF-16BE BOM",
                byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + TEXT.toByteArray(Charsets.UTF_16BE),
                "UTF-16BE",
            ),
            Arguments.of("plain UTF-8", TEXT.toByteArray(), "UTF-8"),
            Arguments.of("windows-1252", TEXT.toByteArray(Charset.forName("windows-1252")), "windows-1252"),
        )

        @JvmStatic
        fun splits() = listOf(
            Arguments.of("no headings is one chapter", "Just a story.\nThe end.", listOf(null)),
            Arguments.of(
                "text before the first heading is kept",
                "A foreword.\n\nChapter 1: Rain\nWet.\n\nCHAPTER 2\nDry.\nEpilogue\nDone.",
                listOf(null, "Chapter 1: Rain", "CHAPTER 2", "Epilogue"),
            ),
            Arguments.of(
                "blank lead-in is dropped",
                "\n\n  \nPrologue\nStart.\nChapter One\nGo.",
                listOf("Prologue", "Chapter One"),
            ),
            Arguments.of(
                "prose that starts with a heading word stays prose",
                "Chapter 1\n" + "Part of the reason the garden grew was the rain that fell all spring long " +
                    "and the care of the old gardener.",
                listOf("Chapter 1"),
            ),
            Arguments.of("CJK headings", "第一章 開始\n本文。\n第二章 終わり\n本文。", listOf("第一章 開始", "第二章 終わり")),
        )
    }
}
