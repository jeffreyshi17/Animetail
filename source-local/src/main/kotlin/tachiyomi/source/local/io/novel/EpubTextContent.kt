package tachiyomi.source.local.io.novel

import mihon.core.archive.EpubReader
import java.io.InputStream

/**
 * A chapter of a text EPUB. Owns [reader] and closes it.
 */
internal class EpubTextContent(
    private val reader: EpubReader,
    private val index: Int,
) : LocalTextContent {

    override fun html(): String = NovelHtml.sanitize(reader.getChapterHtml(index))

    override fun openResource(path: String): InputStream? = reader.getResourceStream(path)

    override fun close() {
        reader.close()
    }
}
