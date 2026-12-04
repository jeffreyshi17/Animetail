package eu.kanade.tachiyomi.data.download.manga

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * A downloaded text chapter must read offline: its HTML points at the images saved next to it.
 */
class TextChapterFilesTest {

    @Test
    fun `downloaded images are linked by relative path and the rest keep their url`() {
        val html = """<p>a</p><img src="/i/1.png"><img src="https://cdn.example.org/2.jpg">"""

        val local = TextChapterFiles.localHtml(
            html = html,
            baseUrl = "https://example.org/book/1",
            downloadedImages = mapOf("https://example.org/i/1.png" to TextChapterFiles.imageName(0, "png")),
        )

        local shouldBe """<p>a</p><img src="images/001.png"><img src="https://cdn.example.org/2.jpg">"""
    }

    @Test
    fun `image names keep their order`() {
        (0..<3).map { TextChapterFiles.imageName(it * 50, "jpg") } shouldBe
            listOf("001.jpg", "051.jpg", "101.jpg")
    }
}
