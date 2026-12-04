package tachiyomi.source.local.io.novel

import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

class NovelHtmlTest {

    @Test
    fun `keeps formatting, relative images and anchors but drops scripts and handlers`() {
        val html = NovelHtml.sanitize(
            """
            <h2 id="c1" style="color:red">Title</h2>
            <p onclick="x()">A <em>b</em> <ruby>漢<rt>kan</rt></ruby></p>
            <img src="OEBPS/images/a%20b.jpg" alt="map"><img src="data:image/png;base64,AAAA">
            <a href="#note">1</a><a href="javascript:alert(1)">bad</a>
            <script>alert(1)</script><style>p{}</style><hr>
            """.trimIndent(),
        )

        html shouldContain "<h2 id=\"c1\">Title</h2>"
        html shouldContain "<em>b</em>"
        html shouldContain "<rt>kan</rt>"
        html shouldContain "src=\"OEBPS/images/a%20b.jpg\""
        html shouldContain "src=\"data:image/png;base64,AAAA\""
        html shouldContain "href=\"#note\""
        html shouldContain "<hr>"
        html shouldNotContain "script"
        html shouldNotContain "onclick"
        html shouldNotContain "style"
        html shouldNotContain "javascript"
    }
}
