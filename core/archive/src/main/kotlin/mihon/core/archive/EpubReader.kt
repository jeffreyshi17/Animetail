package mihon.core.archive

import org.jsoup.nodes.Document
import java.io.Closeable
import java.io.InputStream

/**
 * Wrapper over ArchiveReader to load files in epub format.
 */
class EpubReader(private val reader: ArchiveReader) : Closeable by reader {

    private val epub = EpubPackage(reader::getInputStream)

    /**
     * Returns an input stream for reading the contents of the specified zip file entry.
     */
    fun getInputStream(entryName: String): InputStream? {
        return reader.getInputStream(entryName)
    }

    /**
     * Returns the path of all the images found in the epub file.
     */
    fun getImagesFromPages(): List<String> {
        return epub.getImagesFromPages()
    }

    /**
     * Returns the path to the package document.
     */
    fun getPackageHref(): String {
        return epub.packageHref
    }

    /**
     * Returns the package document where all the files are listed.
     */
    fun getPackageDocument(ref: String): Document {
        return epub.getPackageDocument(ref)
    }

    /**
     * Whether this epub is a text book rather than a comic made of page images.
     */
    fun isTextBook(): Boolean {
        return epub.isTextBook()
    }

    /**
     * Returns the chapters of a text book, in reading order.
     */
    fun getChapters(): List<EpubChapter> {
        return epub.chapters
    }

    /**
     * Returns the body HTML of the chapter at [index] of [getChapters]. Images refer to resource paths that
     * [getResourceStream] opens.
     */
    fun getChapterHtml(index: Int): String {
        return epub.getChapterHtml(index)
    }

    /**
     * Opens a resource referenced by a chapter's HTML, such as an image, given its percent-decoded path.
     */
    fun getResourceStream(decodedPath: String): InputStream? {
        return epub.resourcePath(decodedPath)?.let(reader::getInputStream)
    }

    /**
     * Returns the zip path of the declared cover image, or else the first image of the book.
     */
    fun getCoverImage(): String? {
        return epub.getCoverImage() ?: epub.getImagesFromPages().firstOrNull()
    }
}
