package eu.kanade.tachiyomi.ui.library.manga

import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/**
 * With novels in a tab of their own, each tab shows only its entries, and categories holding only
 * the other tab's entries don't show up as empty pages.
 */
class MangaLibraryContentTest {

    @ParameterizedTest
    @MethodSource("cases")
    fun `tabs split the library`(
        isNovelTab: Boolean,
        novelsInOwnTab: Boolean,
        expectedShown: List<String>,
        expectedHiddenCategories: Set<Long>,
    ) {
        val content = MangaLibraryContent.of(isNovelTab, novelsInOwnTab)
        val entries = mapOf(
            // Category 1 holds only manga, 2 only novels, 3 both and 4 nothing
            1L to listOf("manga A"),
            2L to listOf("novel B"),
            3L to listOf("manga C", "novel D"),
            4L to emptyList(),
        )
        val isNovel = { name: String -> name.startsWith("novel") }

        entries.values.flatten().filter { content.includes(isNovel(it)) } shouldBe expectedShown
        content.categoriesOfOtherTab(entries, isNovel) shouldBe expectedHiddenCategories
    }

    companion object {
        @JvmStatic
        fun cases() = listOf(
            Arguments.of(false, false, listOf("manga A", "novel B", "manga C", "novel D"), emptySet<Long>()),
            Arguments.of(false, true, listOf("manga A", "manga C"), setOf(2L)),
            Arguments.of(true, true, listOf("novel B", "novel D"), setOf(1L)),
        )
    }
}
