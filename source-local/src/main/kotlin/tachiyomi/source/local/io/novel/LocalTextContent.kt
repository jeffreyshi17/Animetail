package tachiyomi.source.local.io.novel

import java.io.Closeable
import java.io.InputStream

/**
 * One text chapter from a local file. Images in [html] use relative resource paths.
 */
interface LocalTextContent : Closeable {

    /**
     * Body HTML of the chapter, without `<html>` or `<head>`, sanitized by [NovelHtml.sanitize].
     *
     * Resource references are relative, percent-encoded paths without a leading slash: serve them under the
     * root of a base URL (`https://host/`) and pass the percent-decoded request path to [openResource].
     */
    fun html(): String

    /**
     * Opens a resource that [html] references, such as an image, given its percent-decoded relative path.
     * Returns null when it's missing or the path leaves the book. Safe to call from several threads.
     */
    fun openResource(path: String): InputStream?
}

/**
 * Content already in memory, with resources read by [resources] (none by default).
 */
internal class StaticTextContent(
    private val html: String,
    private val resources: (String) -> InputStream? = { null },
) : LocalTextContent {

    override fun html(): String = html

    override fun openResource(path: String): InputStream? = resources(path)

    override fun close() {}
}
