package mihon.core.archive

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class EpubPackageTest {

    private fun book(files: Map<String, String>): EpubPackage {
        val bytes = files.mapValues { it.value.toByteArray() }
        return EpubPackage { path -> bytes[path]?.inputStream() }
    }

    private val container = """
        <?xml version="1.0"?>
        <container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>
    """.trimIndent()

    private fun opf(manifest: String, spine: String, metadata: String = "", spineAttrs: String = "") = """
        <?xml version="1.0"?>
        <package><metadata>$metadata</metadata><manifest>$manifest</manifest>
        <spine $spineAttrs>$spine</spine></package>
    """.trimIndent()

    private fun page(body: String) = "<html><head><title>t</title></head><body>$body</body></html>"

    private val prose = "The lantern keeper walked the long road home. ".repeat(10)

    private val epub3 = book(
        mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                manifest = """
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="cover" href="text/cover.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c1" href="text/one.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="text/two%20parts.xhtml" media-type="application/xhtml+xml"/>
                    <item id="img" href="images/cover art.jpg" media-type="image/jpeg" properties="cover-image"/>
                """,
                spine = """<itemref idref="cover"/><itemref idref="c1"/><itemref idref="c2"/>""",
            ),
            "OEBPS/nav.xhtml" to page(
                """
                <nav epub:type="landmarks"><ol><li><a href="text/two%20parts.xhtml">Wrong</a></li></ol></nav>
                <nav epub:type="toc"><ol>
                  <li><a href="text/one.xhtml">One</a></li>
                  <li><a href="text/two%20parts.xhtml">Two</a>
                    <ol><li><a href="text/two%20parts.xhtml#second">Two B</a></li></ol>
                  </li>
                </ol></nav>
                """,
            ),
            "OEBPS/text/cover.xhtml" to page("""<svg><image xlink:href="../images/cover%20art.jpg"/></svg>"""),
            "OEBPS/text/one.xhtml" to page(
                """<h1>One</h1><p>$prose</p><img src="../images/map.png"/><a href="two%20parts.xhtml#note">1</a>""",
            ),
            "OEBPS/text/two parts.xhtml" to page(
                """<div><p id="first">First half. $prose</p><h2 id="second">Second</h2><p>Second half. $prose</p></div>""",
            ),
        ),
    )

    @Test
    fun `EPUB3 nav gives the toc chapters and the first one opens the book`() {
        epub3.chapters shouldContainExactly listOf(
            EpubChapter("One", "OEBPS/text/cover.xhtml", null),
            EpubChapter("Two", "OEBPS/text/two parts.xhtml", null),
            EpubChapter("Two B", "OEBPS/text/two parts.xhtml", "second"),
        )
    }

    @Test
    fun `chapters that share a file are sliced at the anchor`() {
        val first = epub3.getChapterHtml(1)
        first shouldContain "First half."
        first shouldNotContain "Second half."
        first shouldNotContain "id=\"second\""

        val second = epub3.getChapterHtml(2)
        second shouldContain "Second half."
        second shouldContain "id=\"second\""
        second shouldNotContain "First half."
    }

    @Test
    fun `image references become encoded zip paths and links stay inside the chapter`() {
        val html = epub3.getChapterHtml(0)
        // The cover page before the first toc entry is kept, with its svg turned into an image
        html shouldContain "src=\"OEBPS/images/cover%20art.jpg\""
        html shouldContain "src=\"OEBPS/images/map.png\""
        html shouldContain "href=\"#note\""
        html shouldNotContain "Second half."
        epub3.resourcePath("OEBPS/images/cover art.jpg") shouldBe "OEBPS/images/cover art.jpg"
        epub3.resourcePath("OEBPS/../../secret") shouldBe null
    }

    @Test
    fun `declared cover image is found`() {
        epub3.getCoverImage() shouldBe "OEBPS/images/cover art.jpg"
    }

    @Test
    fun `EPUB2 NCX is used without a nav document`() {
        val epub2 = book(
            mapOf(
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf(
                    manifest = """
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="a" href="a.xhtml" media-type="application/xhtml+xml"/>
                        <item id="b" href="b.xhtml" media-type="application/xhtml+xml"/>
                    """,
                    spine = """<itemref idref="a"/><itemref idref="b"/>""",
                    spineAttrs = """toc="ncx"""",
                ),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0"?>
                    <ncx><navMap>
                      <navPoint id="p1"><navLabel><text>Prologue</text></navLabel><content src="a.xhtml"/>
                        <navPoint id="p2"><navLabel><text>Nested</text></navLabel><content src="b.xhtml"/></navPoint>
                      </navPoint>
                    </navMap></ncx>
                """.trimIndent(),
                "OEBPS/a.xhtml" to page("<p>Alpha $prose</p>"),
                "OEBPS/b.xhtml" to page("<p>Beta $prose</p>"),
            ),
        )

        epub2.chapters.map { it.title } shouldContainExactly listOf("Prologue", "Nested")
        epub2.getChapterHtml(0) shouldNotContain "Beta"
        epub2.getChapterHtml(1) shouldContain "Beta"
    }

    @Test
    fun `without a toc each spine item is a chapter titled by its heading`() {
        val noToc = book(
            mapOf(
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf(
                    manifest = """
                        <item id="a" href="a.xhtml" media-type="application/xhtml+xml"/>
                        <item id="b" href="b.xhtml" media-type="application/xhtml+xml"/>
                    """,
                    spine = """<itemref idref="a"/><itemref idref="b"/>""",
                ),
                "OEBPS/a.xhtml" to "<html><body><h2>Morning</h2><p>$prose</p></body></html>",
                "OEBPS/b.xhtml" to "<html><body><h2>Evening</h2><p>$prose</p></body></html>",
            ),
        )

        noToc.chapters.map { it.title } shouldContainExactly listOf("Morning", "Evening")
    }

    /**
     * A book of 5 files whose toc lists [listed] of them, like Project Gutenberg books that list only
     * their front and back matter.
     */
    private fun partlyListed(listed: List<Pair<String, String>>) = book(
        mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                manifest = """
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="front" href="front.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c1b" href="c1b.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="end" href="end.xhtml" media-type="application/xhtml+xml"/>
                """,
                spine = """<itemref idref="front"/><itemref idref="c1"/><itemref idref="c1b"/>""" +
                    """<itemref idref="c2"/><itemref idref="end"/>""",
                spineAttrs = """toc="ncx"""",
            ),
            "OEBPS/toc.ncx" to listed.joinToString("", "<?xml version=\"1.0\"?><ncx><navMap>", "</navMap></ncx>") {
                """<navPoint><navLabel><text>${it.first}</text></navLabel><content src="${it.second}"/></navPoint>"""
            },
            "OEBPS/front.xhtml" to page("<h1>Contents</h1><p>$prose</p>"),
            "OEBPS/c1.xhtml" to page("<div><h2>Chapter I</h2></div><p>One. $prose</p>"),
            // The rest of chapter I, split off for size
            "OEBPS/c1b.xhtml" to page("<p>One continued. $prose</p><h3>Not a chapter</h3>"),
            "OEBPS/c2.xhtml" to page("<h2>Chapter II</h2><p>Two. $prose</p>"),
            "OEBPS/end.xhtml" to page("<h2>The End</h2>"),
        ),
    )

    @Test
    fun `files the toc leaves out become chapters when they open with a heading`() {
        val book = partlyListed(listOf("Contents" to "front.xhtml", "One" to "c1.xhtml", "The End" to "end.xhtml"))

        book.chapters.map { it.title } shouldContainExactly listOf("Contents", "One", "Chapter II", "The End")
        book.getChapterHtml(1) shouldContain "One continued."
        book.getChapterHtml(1) shouldNotContain "Two."
    }

    @Test
    fun `every file a sparse toc leaves out becomes a chapter`() {
        val book = partlyListed(listOf("Contents" to "front.xhtml", "The End" to "end.xhtml"))

        book.chapters.map { it.title } shouldContainExactly listOf(
            "Contents",
            "Chapter I",
            "One continued. The lantern keeper walked the long road home.…",
            "Chapter II",
            "The End",
        )
        book.getChapterHtml(1) shouldNotContain "One continued."
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `text books are told apart from comics made of page images`(isText: Boolean) {
        val pages = (1..20).associate { i ->
            val body = if (isText && i % 3 != 0) "<p>$prose</p>" else """<img src="p$i.jpg"/>"""
            "OEBPS/p$i.xhtml" to page(body)
        }
        val epub = book(
            pages + mapOf(
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf(
                    manifest = (1..20).joinToString("") {
                        """<item id="p$it" href="p$it.xhtml" media-type="application/xhtml+xml"/>"""
                    },
                    spine = (1..20).joinToString("") { """<itemref idref="p$it"/>""" },
                ),
            ),
        )

        epub.isTextBook() shouldBe isText
    }
}
