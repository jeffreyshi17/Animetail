package eu.kanade.tachiyomi.ui.reader.viewer.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.viewinterop.AndroidView
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.loader.TextPageLoader
import eu.kanade.tachiyomi.ui.reader.loader.TextResource
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.util.system.isNightMode
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.tail.TLMR

/**
 * Shows text chapters (novels) one at a time in a [TextWebView]. The position in a chapter is kept
 * in the chapter's progress, and reaching the end of the text marks it read.
 */
class TextViewer(val activity: ReaderActivity) : Viewer {

    private val readerPreferences = activity.appGraph.readerPreferences
    private val settingsViewModel = activity.settingsViewModel

    private var chapters: ViewerChapters? = null

    /**
     * The page of the chapter on screen. A text chapter has only this one.
     */
    private var currentPage: ReaderPage? = null

    private val webView = TextWebView(
        activity,
        object : TextWebView.Listener {
            override fun openResource(url: String): TextResource? {
                return (currentPage?.chapter?.pageLoader as? TextPageLoader)?.openResource(url)
            }

            override fun onTap(x: Float, y: Float) {
                activity.onViewerTap(Offset(x, y))
            }

            override fun onProgress(progress: Int, atEnd: Boolean) {
                val page = currentPage ?: return
                activity.viewModel.onTextProgress(page, progress, atEnd)
            }

            override fun onNextChapter() {
                activity.loadNextChapter()
            }

            override fun onPastEnd() {
                if (chapters?.nextChapter != null) activity.loadNextChapter()
            }

            override fun onPastStart() {
                if (chapters?.prevChapter != null) activity.loadPreviousChapter()
            }
        },
    )

    private val settings: TextSettings
        get() = settingsViewModel.text.value

    private val colors: TextColors
        get() = TextColors.of(settings.theme, activity.isNightMode())

    @Composable
    override fun Content(modifier: Modifier) {
        val settings by settingsViewModel.text.collectAsState()
        LaunchedEffect(settings) {
            val colors = TextColors.of(settings.theme, activity.isNightMode())
            webView.setBackgroundColor(colors.background or OPAQUE)
            webView.setStyle(TextDocument.css(settings, colors))
        }
        AndroidView(factory = { webView }, modifier = modifier)
    }

    override fun destroy() {
        webView.destroy()
    }

    override fun setChapters(chapters: ViewerChapters) {
        this.chapters = chapters
        val page = chapters.currChapter.pages?.firstOrNull() ?: return
        val footer = footer(chapters)
        if (page === currentPage) {
            // Only the chapters around this one changed, like the next one finishing loading
            webView.setFooter(footer)
            return
        }

        currentPage = page
        val chapter = page.chapter
        val loader = chapter.pageLoader as? TextPageLoader ?: return
        val dbChapter = chapter.chapter
        val progress = if (!dbChapter.read || readerPreferences.preserveReadingPosition.get()) {
            dbChapter.last_page_read.coerceIn(0, TextDocument.PROGRESS_MAX)
        } else {
            0
        }
        webView.setBackgroundColor(colors.background or OPAQUE)
        webView.show(
            document = TextDocument.build(page.text.orEmpty(), footer, settings, colors),
            baseUrl = loader.baseUrl,
            progress = progress,
        )
        activity.onPageSelected(page)
    }

    private fun footer(chapters: ViewerChapters): String {
        val next = chapters.nextChapter?.chapter?.name
        return TextDocument.footer(
            nextChapterLabel = next?.let { activity.stringResource(TLMR.strings.text_next_chapter, it) },
            endLabel = activity.stringResource(TLMR.strings.text_end_of_chapters),
        )
    }

    /**
     * A text chapter is a single page, already shown.
     */
    override fun moveToPage(page: ReaderPage) {}

    /**
     * Moves to [progress] of the chapter, a fraction of [TextDocument.PROGRESS_MAX].
     */
    fun seek(progress: Int) {
        webView.seek(progress)
    }

    override fun moveForward() {
        webView.page(forward = true)
    }

    override fun moveBackward() {
        webView.page(forward = false)
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}
