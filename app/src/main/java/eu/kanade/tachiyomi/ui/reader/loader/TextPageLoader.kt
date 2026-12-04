package eu.kanade.tachiyomi.ui.reader.loader

import android.net.Uri
import android.webkit.MimeTypeMap
import eu.kanade.tachiyomi.util.novel.NovelHtml
import java.io.InputStream

/**
 * A [PageLoader] for text chapters (novels). The chapter is a single page whose [Page.text][eu.kanade.tachiyomi.source.model.Page.text]
 * is set by [PageLoader.getPages] to the chapter's sanitised body HTML, which the text viewer renders.
 */
interface TextPageLoader {

    /**
     * The url relative links and images in the chapter's HTML resolve against.
     */
    val baseUrl: String

    /**
     * Opens a resource the chapter's HTML refers to, such as an image, or null when there is none.
     * Called off the main thread.
     */
    fun openResource(url: String): TextResource?
}

/**
 * A resource served to the text viewer.
 */
class TextResource(
    val mimeType: String?,
    val stream: InputStream,
)

/**
 * Resources of downloaded and local chapters, which the viewer serves under
 * [NovelHtml.LOCAL_BASE_URL][eu.kanade.tachiyomi.util.novel.NovelHtml.LOCAL_BASE_URL].
 */
object LocalTextResources {

    /**
     * The path of a resource under the local base url, or null for any other url.
     */
    fun path(url: String): String? {
        if (!url.startsWith(NovelHtml.LOCAL_BASE_URL)) return null
        val path = url.removePrefix(NovelHtml.LOCAL_BASE_URL).substringBefore('#').substringBefore('?')
        return Uri.decode(path).takeIf { it.isNotEmpty() }
    }

    fun mimeType(path: String): String? {
        val extension = path.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }
}
