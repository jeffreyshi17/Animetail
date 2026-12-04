package eu.kanade.tachiyomi.data.download.manga

import eu.kanade.tachiyomi.util.novel.NovelHtml
import java.util.Locale

/**
 * How a downloaded text (novel) chapter is laid out in its chapter folder: the chapter's HTML in
 * [CONTENT_FILE], and its images in [IMAGES_DIR], which the HTML links to by relative path so it
 * reads offline.
 */
object TextChapterFiles {

    const val CONTENT_FILE = "content.html"
    const val IMAGES_DIR = "images"

    /**
     * The name of the [index]th image, counting from 0.
     */
    fun imageName(index: Int, extension: String): String {
        return "%03d.%s".format(Locale.ENGLISH, index + 1, extension)
    }

    /**
     * The chapter's [html] with each image in [downloadedImages], from url to image name, pointing
     * at its downloaded file. Images that weren't downloaded keep their url.
     */
    fun localHtml(html: String, baseUrl: String, downloadedImages: Map<String, String>): String {
        return NovelHtml.replaceImageUrls(html, baseUrl) { url ->
            downloadedImages[url]?.let { "$IMAGES_DIR/$it" }
        }
    }
}
