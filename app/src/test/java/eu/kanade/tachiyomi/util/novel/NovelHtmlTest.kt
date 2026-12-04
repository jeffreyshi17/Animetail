package eu.kanade.tachiyomi.util.novel

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

/**
 * Source HTML goes into a WebView with JavaScript on, so nothing executable may survive, while the
 * formatting and images a chapter needs must.
 */
class NovelHtmlTest {

    private val base = "https://example.org/book/1"

    @Test
    fun `scripts, styles and event handlers are dropped and text formatting kept`() {
        val html = """
            <script>alert(1)</script><style>p{}</style>
            <p onclick="steal()" id="p1"><em>One</em> <strong>two</strong></p>
            <ruby>漢<rt>kan</rt></ruby><a href="javascript:alert(2)">x</a>
        """.trimIndent()

        val clean = NovelHtml.sanitize(html, base)

        clean shouldNotContain "script"
        clean shouldNotContain "onclick"
        clean shouldNotContain "javascript:"
        clean shouldNotContain "p{}"
        clean shouldContain "<p id=\"p1\"><em>One</em> <strong>two</strong></p>"
        clean shouldContain "<rt>kan</rt>"
    }

    @Test
    fun `relative, data and lazy-loaded images survive`() {
        val html = """
            <img src="/img/a.jpg"><img src="data:image/png;base64,AAAA">
            <img src="data:image/gif;base64,R0" data-src="https://cdn.example.org/b.jpg">
        """.trimIndent()

        val clean = NovelHtml.sanitize(html, base)

        clean shouldContain "src=\"/img/a.jpg\""
        clean shouldContain "src=\"data:image/png;base64,AAAA\""
        clean shouldContain "src=\"https://cdn.example.org/b.jpg\""
    }

    @Test
    fun `image urls resolve against the chapter and repeat only once`() {
        val html = """<img src="/img/a.jpg"><img src="https://example.org/img/a.jpg"><img src="data:x">"""

        NovelHtml.imageUrls(html, base) shouldBe listOf("https://example.org/img/a.jpg")
    }
}
