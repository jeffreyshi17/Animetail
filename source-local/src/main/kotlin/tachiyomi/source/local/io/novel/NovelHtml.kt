package tachiyomi.source.local.io.novel

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

/**
 * Cleans chapter HTML from local files before the reader shows it.
 */
object NovelHtml {

    // Relative links are tested against this base and kept relative
    private const val BASE_URI = "https://local.invalid/"

    private val safelist = Safelist.relaxed()
        .addTags(
            "abbr", "article", "aside", "bdi", "bdo", "del", "figcaption", "figure", "hr", "ins", "mark",
            "rp", "rt", "ruby", "s", "section", "small", "big", "time", "wbr",
        )
        .addAttributes(":all", "id", "class", "lang", "dir", "title")
        .addProtocols("img", "src", "data")
        .removeProtocols("a", "href", "ftp")
        .preserveRelativeLinks(true)

    /**
     * Keeps text formatting, headings, lists, tables, images, links, ruby and the like; drops scripts, styles
     * and event handlers.
     */
    fun sanitize(bodyHtml: String): String {
        val dirty = Jsoup.parseBodyFragment(bodyHtml, BASE_URI)
        val clean = Cleaner(safelist).clean(dirty)
        clean.outputSettings().prettyPrint(false).syntax(Document.OutputSettings.Syntax.html)
        return clean.body().html()
    }
}
