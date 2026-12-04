package tachiyomi.source.local.io

import com.hippo.unifile.UniFile
import tachiyomi.core.common.storage.extension
import tachiyomi.source.local.io.ArchiveManga.isSupported as isArchiveSupported

sealed interface Format {
    data class Directory(val file: UniFile) : Format
    data class Archive(val file: UniFile) : Format
    data class Epub(val file: UniFile) : Format
    data class Pdf(val file: UniFile) : Format

    /**
     * A plain text book.
     */
    data class Text(val file: UniFile) : Format
    data class Html(val file: UniFile) : Format
    data class Fb2(val file: UniFile) : Format

    class UnknownFormatException : Exception()

    companion object {

        private val HTML_EXTENSIONS = listOf("html", "htm", "xhtml")

        fun valueOf(file: UniFile) = when {
            file.isDirectory -> Directory(file)
            file.extension.equals("epub", true) -> Epub(file)
            file.extension.equals("pdf", true) -> Pdf(file)
            file.extension.equals("txt", true) -> Text(file)
            HTML_EXTENSIONS.any { file.extension.equals(it, true) } -> Html(file)
            file.extension.equals("fb2", true) -> Fb2(file)
            isArchiveSupported(file) -> Archive(file)
            else -> throw UnknownFormatException()
        }

        fun isSupported(file: UniFile): Boolean {
            return try {
                valueOf(file)
                true
            } catch (_: UnknownFormatException) {
                false
            }
        }
    }
}
