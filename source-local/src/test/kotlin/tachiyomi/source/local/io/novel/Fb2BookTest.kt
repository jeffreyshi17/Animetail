package tachiyomi.source.local.io.novel

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.util.Base64

class Fb2BookTest {

    private val pixel = byteArrayOf(1, 2, 3, 4)
    private val pixelBase64 = Base64.getEncoder().encodeToString(pixel)

    private val fb2 = """
        <?xml version="1.0" encoding="UTF-8"?>
        <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
          <description>
            <title-info>
              <author><first-name>Ada</first-name><last-name>Brook</last-name></author>
              <book-title>The Quiet Harbor</book-title>
              <annotation><p>Boats and lighthouses.</p></annotation>
              <coverpage><image l:href="#cover.png"/></coverpage>
            </title-info>
          </description>
          <body>
            <section>
              <title><p>Chapter 1</p><p>Arrival</p></title>
              <p>The ferry was <emphasis>late</emphasis> and <strong>cold</strong>.</p>
              <empty-line/>
              <image l:href="#cover.png"/>
              <section><title><p>A scene</p></title><p>Nested text.</p></section>
            </section>
            <section>
              <title><p>Chapter 2</p></title>
              <p>Morning <a l:href="#n1" type="note">1</a>.</p>
            </section>
          </body>
          <body name="notes"><section id="n1"><p>A note.</p></section></body>
          <binary id="cover.png" content-type="image/png">$pixelBase64</binary>
        </FictionBook>
    """.trimIndent()

    private val book = Fb2Book.parse(fb2.byteInputStream())

    @Test
    fun `reads the book details and cover`() {
        book.title shouldBe "The Quiet Harbor"
        book.authors shouldContainExactly listOf("Ada Brook")
        book.annotation shouldBe "Boats and lighthouses."
        book.cover!!.toList() shouldBe pixel.toList()
    }

    @Test
    fun `top-level sections of the main body are chapters`() {
        book.chapters.map { it.title } shouldContainExactly listOf("Chapter 1 Arrival", "Chapter 2")
    }

    @Test
    fun `converts formatting, nested sections and images`() {
        val html = book.chapters[0].html
        html shouldContain "<h2>Chapter 1 Arrival</h2>"
        html shouldContain "<p>The ferry was <em>late</em> and <strong>cold</strong>.</p>"
        html shouldContain "<br>"
        html shouldContain "<img src=\"data:image/png;base64,$pixelBase64\">"
        html shouldContain "<h3>A scene</h3>"
        book.chapters[1].html shouldContain "<a href=\"#n1\">1</a>"
    }
}
