package eu.kanade.tachiyomi.util.novel

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

/**
 * Prepares chapter HTML from novel sources and files for the text viewer.
 */
object NovelHtml {

    /**
     * Base url for chapters whose resources the app serves itself, like downloaded and local ones.
     * The viewer answers every request to it, so nothing under it reaches the network.
     */
    const val LOCAL_BASE_URL = "https://novel.local/"

    // The tags and attributes of Safelist.relaxed(), without its protocol rules: those resolve every
    // link against the base url with a regex, which takes seconds for a whole volume. Links are
    // checked in one pass afterwards instead, see dropUnsafeUrls.
    private val safelist = Safelist()
        .addTags(
            "a", "b", "blockquote", "br", "caption", "cite", "code", "col", "colgroup", "dd", "div", "dl",
            "dt", "em", "h1", "h2", "h3", "h4", "h5", "h6", "i", "img", "li", "ol", "p", "pre", "q", "small",
            "span", "strike", "strong", "sub", "sup", "table", "tbody", "td", "tfoot", "th", "thead", "tr",
            "u", "ul", "aside", "center", "figcaption", "figure", "hr", "rp", "rt", "ruby", "section", "font",
            "big", "s", "del", "ins", "mark", "abbr",
        )
        .addAttributes("a", "href", "title")
        .addAttributes("blockquote", "cite")
        .addAttributes("col", "span", "width")
        .addAttributes("colgroup", "span", "width")
        .addAttributes("img", "align", "alt", "height", "src", "title", "width")
        .addAttributes("ol", "start", "type")
        .addAttributes("q", "cite")
        .addAttributes("table", "summary", "width")
        .addAttributes("td", "abbr", "axis", "colspan", "rowspan", "width")
        .addAttributes("th", "abbr", "axis", "colspan", "rowspan", "scope", "width")
        .addAttributes("ul", "type")
        .addAttributes(":all", "id", "class", "lang", "dir", "title", "align")

    /**
     * Returns the body of [html] without scripts, styles or event handlers, keeping text formatting,
     * links and images. Relative links stay relative to [baseUrl].
     */
    fun sanitize(html: String, baseUrl: String): String {
        val document = Jsoup.parseBodyFragment(html, baseUrl)
        document.select("img").forEach(::normaliseImage)
        val clean = Cleaner(safelist).clean(document)
        clean.select("[href], [src], [cite]").forEach(::dropUnsafeUrls)
        clean.outputSettings().prettyPrint(false)
        return clean.body().html()
    }

    /**
     * The image urls [html] refers to, resolved against [baseUrl], in document order without
     * duplicates.
     */
    fun imageUrls(html: String, baseUrl: String): List<String> {
        return Jsoup.parseBodyFragment(html, baseUrl)
            .select("img")
            .map { it.absUrl("src").ifEmpty { it.attr("src") } }
            .filter { it.isNotBlank() && !it.startsWith("data:") }
            .distinct()
    }

    /**
     * Replaces the image urls in [html] with [replacement] of each one, for example to point them
     * at downloaded files.
     */
    fun replaceImageUrls(html: String, baseUrl: String, replacement: (String) -> String?): String {
        val document: Document = Jsoup.parseBodyFragment(html, baseUrl)
        document.select("img").forEach { img ->
            val url = img.absUrl("src").ifEmpty { img.attr("src") }
            replacement(url)?.let { img.attr("src", it) }
        }
        document.outputSettings().prettyPrint(false)
        return document.body().html()
    }

    /**
     * Lazy-loading pages keep the real image in a data attribute or a srcset, which the safelist
     * drops, and leave a placeholder in src.
     */
    private fun normaliseImage(img: Element) {
        val lazySrc = LAZY_SOURCE_ATTRIBUTES.firstNotNullOfOrNull { img.attr(it).takeIf(String::isNotBlank) }
            ?: img.attr("srcset").substringBefore(',').trim().substringBefore(' ').takeIf(String::isNotBlank)
        val src = img.attr("src")
        if (lazySrc != null && (src.isBlank() || src.startsWith("data:"))) {
            img.attr("src", lazySrc)
        }
        img.removeAttr("srcset")
    }

    /**
     * Keeps only relative links and web, mail and inline image urls, so nothing like `javascript:`
     * gets through.
     */
    private fun dropUnsafeUrls(element: Element) {
        for (attribute in URL_ATTRIBUTES) {
            val value = element.attr(attribute).trim()
            if (value.isEmpty()) continue
            val scheme = SCHEME.find(value)?.groupValues?.get(1)?.lowercase()
            val allowed = when (scheme) {
                null -> true
                "http", "https" -> true
                "mailto" -> attribute == "href"
                "data" -> element.tagName() == "img" && value.startsWith("data:image/", ignoreCase = true)
                else -> false
            }
            if (!allowed) element.removeAttr(attribute)
        }
    }

    private val URL_ATTRIBUTES = listOf("href", "src", "cite")

    // A scheme only counts before any path, query or fragment character
    private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")

    private val LAZY_SOURCE_ATTRIBUTES = listOf("data-src", "data-lazy-src", "data-original")
}
