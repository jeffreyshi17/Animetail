package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import okhttp3.Response
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException

/**
 * Novel extensions bundle their own copy of [NovelSource], so the app has to recognise and call it
 * without a cast. These cover the shapes real extensions come in.
 */
class NovelSourceCompatTest {

    @Test
    fun `source compiled against the app's interface takes the fast path`() = runBlocking {
        val source = AppNovelSource()

        NovelSourceCompat.isNovelSource(source) shouldBe true
        NovelSourceCompat.fetchPageText(source, Page(0, "/chapter/1")) shouldBe "<p>/chapter/1</p>"
    }

    @Test
    fun `image source is not a novel source`() {
        val source = ImageSource()

        NovelSourceCompat.isNovelSource(source) shouldBe false
        shouldThrow<UnsupportedOperationException> {
            runBlocking { NovelSourceCompat.fetchPageText(source, Page(0)) }
        }
    }

    @Test
    fun `source with its own copy of the interface is detected and called`() = runBlocking {
        // Loads the interface and the source again in a separate class loader, the way an extension
        // apk brings its own NovelSource
        val loader = ChildFirstClassLoader(
            names = setOf(NovelSource::class.java.name, BundledNovelSource::class.java.name),
            parent = javaClass.classLoader,
        )
        val source = loader.loadClass(BundledNovelSource::class.java.name).getDeclaredConstructor().newInstance()

        (source is NovelSource) shouldBe false
        NovelSourceCompat.isNovelSource(source) shouldBe true
        NovelSourceCompat.fetchPageText(source, Page(0, "/bundled")) shouldBe "bundled /bundled"
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `source with only the method is detected and its result or failure comes through`(
        fail: Boolean,
    ) = runBlocking {
        val source = MethodOnlySource(fail)

        NovelSourceCompat.isNovelSource(source) shouldBe true
        if (fail) {
            shouldThrow<IOException> { NovelSourceCompat.fetchPageText(source, Page(0, "/x")) }
        } else {
            NovelSourceCompat.fetchPageText(source, Page(0, "/x")) shouldBe "suspended /x"
        }
    }

    @Test
    fun `http source short-circuits the page list for novel sources`() = runBlocking {
        val chapter = SChapter.create().apply { url = "/book/1" }

        val pages = AppNovelSource().getPageList(chapter)

        pages.map { it.index to it.url } shouldBe listOf(0 to "/book/1")
    }

    private class AppNovelSource : TestHttpSource(), NovelSource {
        override suspend fun fetchPageText(page: Page) = "<p>${page.url}</p>"
    }

    private class ImageSource : TestHttpSource()

    /**
     * Has the novel method, but no interface the app can see.
     */
    class MethodOnlySource(private val fail: Boolean) {
        @Suppress("unused")
        suspend fun fetchPageText(page: Page): String {
            // Really suspend, so the reflective call has to resume through the continuation
            return withContext(Dispatchers.IO) {
                yield()
                if (fail) throw IOException("offline")
                "suspended ${page.url}"
            }
        }
    }

    /**
     * Loads [names] itself instead of asking [parent] first.
     */
    private class ChildFirstClassLoader(
        private val names: Set<String>,
        parent: ClassLoader,
    ) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name !in names) return super.loadClass(name, resolve)
            synchronized(this) {
                findLoadedClass(name)?.let { return it }
                val bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")!!.use { it.readBytes() }
                return defineClass(name, bytes, 0, bytes.size)
            }
        }
    }
}

/**
 * A source as an extension would ship it. Public and top level so the test can load it again in
 * another class loader.
 */
class BundledNovelSource : NovelSource {
    override suspend fun fetchPageText(page: Page) = "bundled ${page.url}"
}

/**
 * An [HttpSource] with no network behind it.
 */
abstract class TestHttpSource : HttpSource() {
    override val name = "Test"
    override val lang = "en"
    override val baseUrl = "https://example.org"
    override val supportsLatest = false

    override fun popularMangaRequest(page: Int) = throw UnsupportedOperationException()
    override fun popularMangaParse(response: Response) = throw UnsupportedOperationException()
    override fun searchMangaRequest(
        page: Int,
        query: String,
        filters: FilterList,
    ) = throw UnsupportedOperationException()
    override fun searchMangaParse(response: Response) = throw UnsupportedOperationException()
    override fun latestUpdatesRequest(page: Int) = throw UnsupportedOperationException()
    override fun latestUpdatesParse(response: Response) = throw UnsupportedOperationException()
    override fun mangaDetailsParse(response: Response) = throw UnsupportedOperationException()
    override fun chapterListParse(response: Response) = throw UnsupportedOperationException()
    override fun chapterPageParse(response: Response) = throw UnsupportedOperationException()
    override fun pageListParse(response: Response) = throw UnsupportedOperationException()
    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()
}
