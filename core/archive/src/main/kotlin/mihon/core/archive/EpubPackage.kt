package mihon.core.archive

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.parser.Parser
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A chapter of a text epub: the table of contents entry it starts at.
 *
 * @param title the entry's title.
 * @param path the zip path of the spine item the chapter starts in.
 * @param fragment the element id the chapter starts at within [path], or null for the start of the item.
 */
data class EpubChapter(
    val title: String,
    val path: String,
    val fragment: String?,
)

/**
 * Reads the structure and content of an epub from its zip entries, given by [open].
 *
 * Kept free of the archive library so it can be tested on the JVM.
 */
class EpubPackage(private val open: (String) -> InputStream?) {

    /**
     * Path separator used by this epub.
     */
    val pathSeparator: String = detectPathSeparator()

    val packageHref: String by lazy { findPackageHref() }

    val packageDocument: Document by lazy { getPackageDocument(packageHref) }

    private val basePath: String by lazy { getParentDirectory(packageHref) }

    /**
     * Zip paths of the spine's content documents, in reading order.
     */
    val spinePaths: List<String> by lazy {
        getPagesFromDocument(packageDocument).map { resolveZipPath(basePath, decode(it)) }
    }

    /**
     * The chapters of the book, in reading order. One per usable table of contents entry, or one per spine
     * item when there is no usable table of contents. Empty only when the spine is.
     */
    val chapters: List<EpubChapter> by lazy { computeChapters() }

    private val documentCache = mutableMapOf<String, Document?>()

    /**
     * Returns the package document where all the files are listed.
     */
    fun getPackageDocument(ref: String): Document {
        // An XML parse: the HTML parser nests self-closing manifest items and spine itemrefs into each other
        return open(ref)!!.use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
    }

    /**
     * Returns the path of all the images found in the epub file.
     */
    fun getImagesFromPages(): List<String> {
        val pages = getPagesFromDocument(packageDocument)
        val result = mutableListOf<String>()
        pages.forEach { page ->
            val entryPath = resolveZipPath(basePath, page)
            val document = open(entryPath)!!.use { Jsoup.parse(it, null, "") }
            val imageBasePath = getParentDirectory(entryPath)

            document.allElements.forEach {
                when (it.tagName()) {
                    "img" -> result.add(resolveZipPath(imageBasePath, it.attr("src")))
                    "image" -> result.add(resolveZipPath(imageBasePath, it.attr("xlink:href")))
                }
            }
        }
        return result
    }

    /**
     * Whether this epub is a text book (a novel) rather than a comic. A comic's spine pages are almost all
     * just an image, while a text book has pages of prose even when it also has illustrations.
     */
    fun isTextBook(): Boolean {
        var totalText = 0
        var textPages = 0
        spinePaths.forEach { path ->
            val length = loadDocument(path)?.body()?.text()?.count { !it.isWhitespace() } ?: 0
            totalText += length
            if (length >= TEXT_PAGE_MIN_CHARS) textPages++
        }
        return totalText >= TEXT_BOOK_MIN_CHARS && textPages >= spinePaths.size * TEXT_PAGE_MIN_RATIO
    }

    /**
     * Returns the zip path of the cover image the package declares, if any.
     */
    fun getCoverImage(): String? {
        val items = packageDocument.select("manifest > item")
        val item = items.firstOrNull { "cover-image" in it.attr("properties").split(' ') }
            ?: packageDocument.select("metadata > meta[name=cover]").firstOrNull()?.attr("content")
                ?.let { id -> items.firstOrNull { it.attr("id") == id } }
            ?: return null
        if (!item.attr("media-type").startsWith("image/")) return null
        return resolveZipPath(basePath, decode(item.attr("href")))
    }

    /**
     * Returns the body HTML of the chapter at [index] of [chapters]. Images refer to their zip paths,
     * percent-encoded and without a leading separator, so they resolve under any base URL root.
     */
    fun getChapterHtml(index: Int): String {
        val chapter = chapters[index]
        val next = chapters.getOrNull(index + 1)
        val startIndex = spinePaths.indexOf(chapter.path)
        val endIndex = next?.let { spinePaths.indexOf(it.path) } ?: spinePaths.size

        return buildString {
            for (i in startIndex..minOf(endIndex, spinePaths.lastIndex)) {
                val path = spinePaths[i]
                val isEnd = i == endIndex
                // The next chapter starts at the top of this item: nothing of it belongs here
                if (isEnd && next?.fragment == null) break

                val body = loadDocument(path)?.clone()?.body() ?: continue
                if (i == startIndex && chapter.fragment != null) {
                    val start: Element? = body.getElementById(chapter.fragment)
                    start?.let { removeBefore(it, body) }
                }
                if (isEnd) {
                    // A missing end anchor leaves the whole item to the next chapter
                    val end: Element = body.getElementById(next!!.fragment!!) ?: break
                    removeFrom(end, body)
                }
                rewriteReferences(body, path)
                append(body.html())
            }
        }
    }

    private fun computeChapters(): List<EpubChapter> {
        val toc = runCatching { parseNav() }.getOrNull().orEmpty()
            .ifEmpty { runCatching { parseNcx() }.getOrNull().orEmpty() }

        val chapters = mutableListOf<EpubChapter>()
        var lastPosition = -1 to -1
        toc.forEach { entry ->
            val spineIndex = spinePaths.indexOf(entry.path)
            if (spineIndex < 0) return@forEach
            val position = spineIndex to (entry.fragment?.let { fragmentOrder(entry.path, it) } ?: 0)
            // Entries that point backwards or at the same spot would duplicate content
            if (compareValuesBy(position, lastPosition, { it.first }, { it.second }) <= 0) return@forEach
            lastPosition = position
            chapters.add(entry)
        }

        if (chapters.isEmpty()) {
            return spinePaths.mapIndexed { i, path -> EpubChapter(spineTitle(path) ?: "${i + 1}", path, null) }
        }
        val listed = chapters.mapTo(HashSet()) { it.path }
        // Whatever comes before the first entry (cover, title page) opens the first chapter
        chapters[0] = chapters[0].copy(path = spinePaths.first(), fragment = null)
        return withUnlistedChapters(chapters, listed)
    }

    /**
     * Adds the spine items the toc leaves out but that open with a heading, as chapters of their
     * own. Some books only list their front and back matter, which would otherwise make the whole
     * story one chapter. Files without a heading, like the parts of a chapter split for size, stay
     * with the chapter before them, and so does everything before the first listed file. When the
     * toc lists fewer than half the files, its gaps are the book itself rather than split chapters,
     * so every file there becomes a chapter, titled by the text it opens with.
     */
    private fun withUnlistedChapters(chapters: List<EpubChapter>, listed: Set<String>): List<EpubChapter> {
        val firstListed = spinePaths.indexOfFirst { it in listed }
        val isSparse = listed.size * 2 < spinePaths.size
        val unlisted = spinePaths.drop(firstListed + 1)
            .filter { it !in listed }
            .mapNotNull { path ->
                val title = openingHeading(path) ?: if (isSparse) openingText(path) else null
                title?.let { EpubChapter(it, path, null) }
            }
        if (unlisted.isEmpty()) return chapters
        return (chapters + unlisted).sortedWith(
            compareBy(
                { spinePaths.indexOf(it.path) },
                { chapter -> chapter.fragment?.let { fragmentOrder(chapter.path, it) } ?: 0 },
            ),
        )
    }

    /**
     * The first text in [path], shortened to a chapter title.
     */
    private fun openingText(path: String): String? {
        val body = loadDocument(path)?.body() ?: return null
        val text = body.allElements.firstOrNull { it.ownText().isNotBlank() }?.text()?.trim() ?: return null
        return if (text.length <= MAX_TITLE_LENGTH) text else text.take(MAX_TITLE_LENGTH).trimEnd() + "…"
    }

    /**
     * The text of the heading [path] opens with, before any paragraph of text.
     */
    private fun openingHeading(path: String): String? {
        val body = loadDocument(path)?.body() ?: return null
        for (element in body.allElements) {
            when (element.normalName()) {
                "h1", "h2", "h3" -> return element.text().trim().ifEmpty { null }
                "p" -> if (element.text().isNotBlank()) return null
            }
        }
        return null
    }

    /**
     * Position of the element with id [fragment] within [path], so entries in one file keep their order.
     */
    private fun fragmentOrder(path: String, fragment: String): Int {
        val document = loadDocument(path) ?: return 0
        val element = document.getElementById(fragment) ?: return 0
        return document.body().allElements.indexOf(element).coerceAtLeast(0)
    }

    private fun parseNav(): List<EpubChapter> {
        val item = packageDocument.select("manifest > item").firstOrNull { "nav" in it.attr("properties").split(' ') }
            ?: return emptyList()
        val navPath = resolveZipPath(basePath, decode(item.attr("href")))
        val document = open(navPath)?.use { Jsoup.parse(it, null, "") } ?: return emptyList()
        val nav = document.select("nav").firstOrNull { "toc" in it.attr("epub:type").split(' ') }
            ?: document.selectFirst("nav")
            ?: return emptyList()
        val navBase = getParentDirectory(navPath)
        return nav.select("a[href]").mapNotNull { link -> tocEntry(link.text(), link.attr("href"), navBase) }
    }

    private fun parseNcx(): List<EpubChapter> {
        val items = packageDocument.select("manifest > item")
        val tocId = packageDocument.selectFirst("spine")?.attr("toc").orEmpty()
        val item = items.firstOrNull { tocId.isNotEmpty() && it.attr("id") == tocId }
            ?: items.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
            ?: return emptyList()
        val ncxPath = resolveZipPath(basePath, decode(item.attr("href")))
        val document = open(ncxPath)?.use { Jsoup.parse(it, null, "", Parser.xmlParser()) } ?: return emptyList()
        val ncxBase = getParentDirectory(ncxPath)
        // Depth-first document order is reading order for nested navPoints
        return document.select("navPoint").mapNotNull { point ->
            val title = point.selectFirst("> navLabel > text")?.text().orEmpty()
            val src = point.selectFirst("> content")?.attr("src") ?: return@mapNotNull null
            tocEntry(title, src, ncxBase)
        }
    }

    private fun tocEntry(title: String, href: String, base: String): EpubChapter? {
        if (href.isBlank() || href.contains("://")) return null
        val file = href.substringBefore('#')
        val fragment = href.substringAfter('#', "").ifEmpty { null }?.let(::decode)
        val path = resolveZipPath(base, decode(file))
        return EpubChapter(
            title.trim().ifEmpty {
                spineTitle(path) ?: path.substringAfterLast(pathSeparator)
            },
            path,
            fragment,
        )
    }

    private fun spineTitle(path: String): String? {
        val document = loadDocument(path) ?: return null
        return document.title().trim().ifEmpty { null }
            ?: document.body().selectFirst("h1, h2, h3")?.text()?.trim()?.ifEmpty { null }
    }

    private fun loadDocument(path: String): Document? = documentCache.getOrPut(path) {
        open(path)?.use { parseContentDocument(it) }
    }

    /**
     * Parses an XHTML content document as XML, so self-closing elements such as empty anchors don't swallow
     * what follows them, then hands its body to an HTML document. Falls back to the HTML parser for content
     * that isn't well-formed enough to have a body.
     */
    private fun parseContentDocument(stream: InputStream): Document {
        val bytes = stream.readBytes()
        val xml = Jsoup.parse(bytes.inputStream(), null, "", Parser.xmlParser())
        val xmlBody: Element = xml.selectFirst("body") ?: return Jsoup.parse(bytes.inputStream(), null, "")
        xml.outputSettings().syntax(Document.OutputSettings.Syntax.html).prettyPrint(false)
        return Document.createShell("").apply {
            title(xml.selectFirst("title")?.text().orEmpty())
            body().html(xmlBody.html())
        }
    }

    /**
     * Points images at their zip paths and keeps only in-chapter links, since other files aren't reachable.
     */
    private fun rewriteReferences(body: Element, documentPath: String) {
        val base = getParentDirectory(documentPath)
        // Inline SVG wrappers around a single image become plain images the reader can scale
        body.select("svg").forEach { svg ->
            val image = svg.selectFirst("image") ?: return@forEach
            val href = image.attr("xlink:href").ifEmpty { image.attr("href") }
            svg.replaceWith(Element("img").attr("src", href))
        }
        body.select("img[src]").forEach { img ->
            val src = img.attr("src")
            if (src.contains("://") || src.startsWith("data:")) return@forEach
            img.attr("src", encodePath(resolveZipPath(base, decode(src.substringBefore('#')))))
        }
        body.select("a[href]").forEach { link ->
            val href = link.attr("href")
            if (href.contains("://") || href.startsWith("mailto:")) return@forEach
            val fragment = href.substringAfter('#', "")
            if (fragment.isNotEmpty()) link.attr("href", "#$fragment") else link.removeAttr("href")
        }
    }

    private fun encodePath(path: String): String {
        return path.split(pathSeparator).joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }

    /**
     * Returns all the pages from the epub.
     */
    private fun getPagesFromDocument(document: Document): List<String> {
        val pages = document.select("manifest > item")
            .filter { node -> "application/xhtml+xml" == node.attr("media-type") }
            .associateBy { it.attr("id") }

        val spine = document.select("spine > itemref").map { it.attr("idref") }
        return spine.mapNotNull { pages[it] }.map { it.attr("href") }
    }

    private fun findPackageHref(): String {
        val meta = open(resolveZipPath("META-INF", "container.xml"))
        if (meta != null) {
            val metaDoc = meta.use { Jsoup.parse(it, null, "") }
            val path = metaDoc.getElementsByTag("rootfile").first()?.attr("full-path")
            if (path != null) {
                return path
            }
        }
        return resolveZipPath("OEBPS", "content.opf")
    }

    /**
     * Returns the path separator used by the epub file.
     */
    private fun detectPathSeparator(): String {
        val meta = open("META-INF\\container.xml")
        return if (meta != null) {
            meta.close()
            "\\"
        } else {
            "/"
        }
    }

    /**
     * Resolves a zip path from base and relative components and a path separator.
     */
    fun resolveZipPath(basePath: String, relativePath: String): String {
        if (relativePath.startsWith(pathSeparator)) {
            // Path is absolute, so return as-is.
            return relativePath
        }

        var fixedBasePath = basePath.replace(pathSeparator, File.separator)
        if (!fixedBasePath.startsWith(File.separator)) {
            fixedBasePath = "${File.separator}$fixedBasePath"
        }

        val fixedRelativePath = relativePath.replace(pathSeparator, File.separator)
        val resolvedPath = File(fixedBasePath, fixedRelativePath).canonicalPath
        return resolvedPath.replace(File.separator, pathSeparator).substring(1)
    }

    /**
     * Gets the parent directory of a path.
     */
    fun getParentDirectory(path: String): String {
        val separatorIndex = path.lastIndexOf(pathSeparator)
        return if (separatorIndex >= 0) {
            path.substring(0, separatorIndex)
        } else {
            ""
        }
    }

    /**
     * Turns a resource path from [getChapterHtml], already percent-decoded, back into a zip entry path. Returns
     * null for paths that leave the book.
     */
    fun resourcePath(decodedPath: String): String? {
        val parts = decodedPath.split('/', '\\').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString(pathSeparator)
    }

    companion object {
        private const val TEXT_PAGE_MIN_CHARS = 200
        private const val TEXT_BOOK_MIN_CHARS = 2000
        private const val TEXT_PAGE_MIN_RATIO = 0.15
        private const val MAX_TITLE_LENGTH = 60

        private fun decode(value: String): String {
            return runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
        }

        /**
         * Removes everything before [element] in document order, except its ancestors.
         */
        internal fun removeBefore(element: Element, root: Element) {
            var current: Node = element
            while (current !== root) {
                val parent = current.parent() ?: break
                parent.childNodes().take(current.siblingIndex()).forEach(Node::remove)
                current = parent
            }
        }

        /**
         * Removes [element] and everything after it in document order, except its ancestors.
         */
        internal fun removeFrom(element: Element, root: Element) {
            var current: Node = element
            var removeSelf = true
            while (current !== root) {
                val parent = current.parent() ?: break
                val from = if (removeSelf) current.siblingIndex() else current.siblingIndex() + 1
                parent.childNodes().drop(from).forEach(Node::remove)
                removeSelf = false
                current = parent
            }
        }
    }
}
