package eu.kanade.tachiyomi.ui.reader.loader

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.download.manga.TextChapterFiles
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.novel.NovelHtml

/**
 * Loader for downloaded chapters of novel sources, from the chapter folder that
 * [TextChapterFiles] describes.
 */
internal class DownloadedTextPageLoader(
    private val chapter: ReaderChapter,
    private val chapterDir: UniFile,
) : PageLoader(), TextPageLoader {

    override var isLocal: Boolean = true

    override val baseUrl: String = NovelHtml.LOCAL_BASE_URL

    override suspend fun getPages(): List<ReaderPage> {
        val content = chapterDir.findFile(TextChapterFiles.CONTENT_FILE)
            ?: error("${TextChapterFiles.CONTENT_FILE} is missing from ${chapterDir.name}")
        val page = ReaderPage(0, chapter.chapter.url)
        page.text = content.openInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
        page.status = Page.State.READY
        return listOf(page)
    }

    override fun openResource(url: String): TextResource? {
        val path = LocalTextResources.path(url) ?: return null
        val segments = path.split('/')
        // Only files the download wrote, never anything outside the chapter folder
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val file = segments.fold<String, UniFile?>(chapterDir) { dir, name -> dir?.findFile(name) }
            ?.takeIf { it.isFile }
            ?: return null
        return TextResource(LocalTextResources.mimeType(path), file.openInputStream())
    }

    companion object {
        /**
         * Whether [chapterDir] holds a downloaded text chapter rather than page images.
         */
        fun isTextChapter(chapterDir: UniFile): Boolean {
            return chapterDir.isDirectory && chapterDir.findFile(TextChapterFiles.CONTENT_FILE) != null
        }
    }
}
