package tachiyomi.source.local.io.novel

/**
 * Where a local chapter lives: a file in an entry's directory and, for a file split into several text
 * chapters, the chapter's index in it.
 *
 * Chapter URLs are `"<entry dir>/<file name>"`, or `"<entry dir>/<file name>#<index>"` for one of the text
 * chapters a book file (text EPUB, TXT, FB2) splits into. File names may contain `#` or end in `#<digits>`
 * themselves, so [parse] first looks for a file with the whole name and only then reads a suffix as an index.
 */
data class LocalChapterPath(
    val entryDir: String,
    val fileName: String,
    val index: Int?,
) {

    val url: String
        get() = if (index == null) "$entryDir/$fileName" else "$entryDir/$fileName#$index"

    companion object {

        private val indexSuffix = Regex("""^(.+)#(\d{1,9})$""")

        /**
         * Parses a chapter [url]; [fileExists] tells whether the entry has a file with the given name.
         */
        fun parse(url: String, fileExists: (String) -> Boolean): LocalChapterPath? {
            val entryDir = url.substringBefore('/', "").ifEmpty { return null }
            val rest = url.substringAfter('/')
            if (fileExists(rest)) return LocalChapterPath(entryDir, rest, null)
            val match = indexSuffix.matchEntire(rest) ?: return null
            val (fileName, index) = match.destructured
            return LocalChapterPath(entryDir, fileName, index.toInt()).takeIf { fileExists(fileName) }
        }
    }
}
