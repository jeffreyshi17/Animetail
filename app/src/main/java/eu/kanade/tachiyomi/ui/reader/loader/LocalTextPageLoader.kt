package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.novel.NovelHtml
import tachiyomi.source.local.io.novel.LocalTextContent
import java.io.ByteArrayInputStream

/**
 * Loader for text chapters of local files: EPUB, TXT, HTML and FB2 books.
 */
internal class LocalTextPageLoader(
    private val chapter: ReaderChapter,
    private val content: LocalTextContent,
) : PageLoader(), TextPageLoader {

    override var isLocal: Boolean = true

    override val baseUrl: String = NovelHtml.LOCAL_BASE_URL

    override suspend fun getPages(): List<ReaderPage> {
        val page = ReaderPage(0, chapter.chapter.url)
        page.text = NovelHtml.sanitize(content.html(), baseUrl)
        page.status = Page.State.READY
        return listOf(page)
    }

    override fun openResource(url: String): TextResource? {
        val path = LocalTextResources.path(url) ?: return null
        // The viewer reads on its own threads and may still be at it when the chapter is recycled,
        // which closes the book under it, so copy the resource out while it's open
        val bytes = synchronized(content) {
            if (isRecycled) return null
            content.openResource(path)?.use { it.readBytes() }
        } ?: return null
        return TextResource(LocalTextResources.mimeType(path), ByteArrayInputStream(bytes))
    }

    override fun recycle() {
        synchronized(content) {
            super.recycle()
            content.close()
        }
    }
}
