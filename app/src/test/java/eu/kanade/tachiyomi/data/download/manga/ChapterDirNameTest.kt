package eu.kanade.tachiyomi.data.download.manga

import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.NovelSource
import eu.kanade.tachiyomi.source.model.Page
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.service.LibraryPreferences

/**
 * Books repeat chapter titles like "Interlude". Two chapters downloading to one folder take each
 * other's place, and one fails when the other moves the shared temporary folder into place.
 */
class ChapterDirNameTest {

    private val libraryPreferences = mockk<LibraryPreferences> {
        every { enableChapterNameHash.get() } returns false
        every { disallowNonAsciiFilenames.get() } returns false
    }
    private val provider = MangaDownloadProvider(mockk(), mockk(), libraryPreferences, mockk())

    private class ImageSource : MangaSource {
        override val id = 1L
        override val name = "Images"
    }

    private class TextSource : MangaSource, NovelSource {
        override val id = 2L
        override val name = "Text"
        override suspend fun fetchPageText(page: Page) = ""
    }

    private fun dirNames(source: MangaSource) = listOf("/book/1#page08", "/book/1#page13").map {
        provider.getChapterDirName("Vol. 12 - Interlude", null, it, source)
    }

    @Test
    fun `text chapters with the same title get folders of their own`() {
        val (first, second) = dirNames(TextSource())

        first shouldNotBe second
    }

    @Test
    fun `image chapters keep the folder name the setting gives them`() {
        val (first, second) = dirNames(ImageSource())

        first shouldBe "Vol. 12 - Interlude"
        second shouldBe first
    }
}
