package tachiyomi.source.local.io.novel

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.InputStream
import java.util.Base64

/**
 * A FictionBook 2 book.
 *
 * @param cover the cover image's bytes, if the book has one.
 */
class Fb2Book(
    val title: String?,
    val authors: List<String>,
    val annotation: String?,
    val cover: ByteArray?,
    val chapters: List<TextChapter>,
) {

    companion object {

        fun parse(stream: InputStream): Fb2Book {
            // The XML declaration names the encoding, often windows-1251
            val document = Jsoup.parse(stream, null, "", Parser.xmlParser())
            return Fb2Parser(document).parse()
        }
    }
}

private class Fb2Parser(private val document: Document) {

    private val binaries = document.select("binary[id]").associateBy { it.attr("id") }

    fun parse(): Fb2Book {
        val titleInfo = document.selectFirst("description > title-info")
        val authors = titleInfo?.select("> author").orEmpty().mapNotNull { author ->
            listOf("first-name", "middle-name", "last-name")
                .mapNotNull { author.selectFirst("> $it")?.text()?.trim()?.ifEmpty { null } }
                .ifEmpty { listOfNotNull(author.selectFirst("> nickname")?.text()?.trim()?.ifEmpty { null }) }
                .joinToString(" ")
                .ifEmpty { null }
        }
        val cover = titleInfo?.selectFirst("coverpage image")
            ?.let { binaries[href(it).removePrefix("#")] }
            ?.let { runCatching { Base64.getMimeDecoder().decode(it.text()) }.getOrNull() }

        // The first body is the book; later ones hold notes and comments
        val body = document.select("FictionBook > body").firstOrNull { it.attr("name").isEmpty() }
            ?: document.selectFirst("body")
        val sections = body?.children()?.filter { it.tagName() == "section" }.orEmpty()
        val chapters = if (sections.isEmpty()) {
            listOfNotNull(body?.let { TextChapter(titleOf(it), convertChildren(it, 2)) })
        } else {
            sections.map { TextChapter(titleOf(it), convertChildren(it, 2)) }
        }

        return Fb2Book(
            title = titleInfo?.selectFirst("> book-title")?.text()?.trim()?.ifEmpty { null },
            authors = authors,
            annotation = titleInfo?.selectFirst("> annotation")?.select("p")?.joinToString("\n\n") { it.text() }
                ?.ifEmpty { null },
            cover = cover,
            chapters = chapters,
        )
    }

    private fun titleOf(element: Element): String? {
        return element.children().firstOrNull { it.tagName() == "title" }
            ?.select("p")?.joinToString(" ") { it.text().trim() }
            ?.ifEmpty { null }
    }

    private fun convertChildren(element: Element, depth: Int): String {
        val out = Element("div")
        element.childNodes().forEach { convert(it, out, depth) }
        return out.html()
    }

    private fun convert(node: Node, out: Element, depth: Int) {
        if (node is TextNode) {
            out.appendText(node.text())
            return
        }
        if (node !is Element) return

        val target = when (node.tagName()) {
            "title", "subtitle" -> {
                val level = if (node.tagName() == "title") depth else depth + 1
                // Title paragraphs are lines of one heading
                val text = node.select("p").map { it.text().trim() }.ifEmpty { listOf(node.text().trim()) }
                out.appendElement("h${level.coerceAtMost(6)}").text(text.joinToString(" "))
                return
            }

            "section" -> {
                node.childNodes().forEach { convert(it, out, depth + 1) }
                return
            }

            "p", "v", "text-author" -> Element("p")

            "emphasis" -> Element("em")

            "strong" -> Element("strong")

            "strikethrough" -> Element("s")

            "sub", "sup", "code" -> Element(node.tagName())

            "empty-line" -> {
                out.appendElement("br")
                return
            }

            "epigraph", "cite" -> Element("blockquote")

            "poem", "stanza" -> Element("div")

            "a" -> {
                val link = Element("a")
                val destination = href(node)
                if (destination.startsWith("#") || destination.contains("://")) link.attr("href", destination)
                link
            }

            "image" -> {
                val binary = binaries[href(node).removePrefix("#")]
                if (binary != null) {
                    val type = binary.attr("content-type").ifEmpty { "image/jpeg" }
                    val data = binary.text().filterNot { it.isWhitespace() }
                    out.appendElement("img").attr("src", "data:$type;base64,$data")
                }
                return
            }

            // Metadata, binaries and unknown wrappers: keep only the text of the wrappers
            "binary", "description" -> return

            else -> {
                node.childNodes().forEach { convert(it, out, depth) }
                return
            }
        }
        if (node.hasAttr("id")) target.attr("id", node.attr("id"))
        node.childNodes().forEach { convert(it, target, depth) }
        out.appendChild(target)
    }

    private fun href(element: Element): String {
        return element.attributes().firstOrNull { it.key == "href" || it.key.endsWith(":href") }?.value.orEmpty()
    }
}
