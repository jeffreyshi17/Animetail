package tachiyomi.source.local.io.novel

import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

class LocalChapterPathTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `parses chapter urls back to the file and index`(
        case: String,
        url: String,
        files: Set<String>,
        expected: LocalChapterPath?,
    ) {
        LocalChapterPath.parse(url) { it in files } shouldBe expected
        expected?.url shouldBe expected?.let { url }
    }

    companion object {
        @JvmStatic
        fun cases() = listOf(
            Arguments.of(
                "whole file",
                "Book/Vol 1.cbz",
                setOf("Vol 1.cbz"),
                LocalChapterPath("Book", "Vol 1.cbz", null),
            ),
            Arguments.of(
                "split file",
                "Book/Vol 1.epub#12",
                setOf("Vol 1.epub"),
                LocalChapterPath("Book", "Vol 1.epub", 12),
            ),
            Arguments.of(
                "file name ending in #digits",
                "Book/Issue #3",
                setOf("Issue #3"),
                LocalChapterPath("Book", "Issue #3", null),
            ),
            Arguments.of(
                "split file whose name has a #",
                "Book/Song #2.txt#0",
                setOf("Song #2.txt"),
                LocalChapterPath("Book", "Song #2.txt", 0),
            ),
            Arguments.of("missing file", "Book/Gone.epub#1", setOf("Other.epub"), null),
        )
    }
}
