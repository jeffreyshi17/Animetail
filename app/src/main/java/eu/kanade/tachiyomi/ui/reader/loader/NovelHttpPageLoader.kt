package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.NovelSourceCompat
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.novel.NovelHtml
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Loader for chapters of online novel sources. The chapter is the source's single page, whose text
 * comes from the source's `fetchPageText`; its images load through the source's client and headers.
 */
internal class NovelHttpPageLoader(
    private val chapter: ReaderChapter,
    private val source: HttpSource,
) : PageLoader(), TextPageLoader {

    override var isLocal: Boolean = false

    override var baseUrl: String = chapterUrl(source, chapter.chapter.url)
        private set

    override suspend fun getPages(): List<ReaderPage> {
        // Sources may resolve the chapter to the page's url themselves, and some return the text
        // right away
        val sourcePage = source.getPageList(chapter.chapter).firstOrNull()
            ?: error("${source.name} returned no page for ${chapter.chapter.url}")
        val page = ReaderPage(0, sourcePage.url, sourcePage.imageUrl)
        baseUrl = chapterUrl(source, sourcePage.url)
        val text = sourcePage.text ?: NovelSourceCompat.fetchPageText(source, page)
        page.text = NovelHtml.sanitize(text, baseUrl)
        page.status = Page.State.READY
        return listOf(page)
    }

    override fun openResource(url: String): TextResource? {
        if (url.toHttpUrlOrNull() == null) return null
        val response = source.client.newCall(GET(url, source.headers)).execute()
        if (!response.isSuccessful) {
            response.close()
            return null
        }
        return TextResource(response.body.contentType()?.toString(), response.body.byteStream())
    }

    companion object {
        /**
         * The absolute url of a chapter, as sources store relative ones.
         */
        fun chapterUrl(source: HttpSource, url: String): String {
            if (url.toHttpUrlOrNull() != null) return url
            val base = source.baseUrl.toHttpUrlOrNull() ?: return url
            return base.resolve(url)?.toString() ?: url
        }
    }
}
