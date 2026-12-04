package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.Page

/**
 * Marker interface for manga sources whose chapters are text (light novels, web novels) rather than
 * images.
 *
 * This is the novel extension contract used by Tsundoku and the NovelSourcery extensions: a novel
 * extension is a normal [eu.kanade.tachiyomi.source.online.HttpSource] that also implements this
 * interface. Each chapter is a single [Page] whose text is fetched with [fetchPageText], which
 * returns the chapter as HTML.
 *
 * Do not change this contract. Third-party extensions are compiled against it and usually bundle
 * their own copy of this interface, so use [NovelSourceCompat] to detect and call it.
 */
interface NovelSource {

    /**
     * Whether this source provides novel (text) content. Always true for implementations.
     */
    val isNovelSource: Boolean
        get() = true

    /**
     * Fetches the text content of a chapter page.
     *
     * @param page the page to fetch the text for. Its url is the chapter url.
     * @return the chapter content, usually HTML.
     */
    suspend fun fetchPageText(page: Page): String
}
