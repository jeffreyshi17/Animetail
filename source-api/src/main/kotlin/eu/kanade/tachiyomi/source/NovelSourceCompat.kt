package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.Page
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * Detects and calls [NovelSource] on a source across class loaders.
 *
 * Novel extensions bundle their own copy of `eu.kanade.tachiyomi.source.NovelSource` instead of
 * using the app's, and extensions are loaded child first, so their interface is a different class
 * and a plain `source is NovelSource` check fails. This matches the interface by name anywhere in
 * the class hierarchy, or a `fetchPageText(Page)` suspend method, and calls that method through
 * reflection the way compiled Kotlin calls a suspend function.
 *
 * Sources compiled against the app's [NovelSource] take the fast path.
 */
object NovelSourceCompat {

    private const val NOVEL_SOURCE_NAME = "eu.kanade.tachiyomi.source.NovelSource"
    private const val FETCH_PAGE_TEXT = "fetchPageText"

    // Per class, since the library and the source lists ask for every entry on every emission
    private val novelClassCache = ConcurrentHashMap<Class<*>, Boolean>()

    /**
     * Whether [source] provides text chapters.
     */
    fun isNovelSource(source: Any): Boolean {
        if (source is NovelSource) return source.isNovelSource
        return novelClassCache.getOrPut(source.javaClass) {
            source.javaClass.hasInterface(NOVEL_SOURCE_NAME) || source.javaClass.fetchPageTextMethod() != null
        }
    }

    /**
     * Fetches the text of [page] from [source], which must be a novel source.
     */
    suspend fun fetchPageText(source: Any, page: Page): String {
        if (source is NovelSource) return source.fetchPageText(page)

        val method = source.javaClass.fetchPageTextMethod()
            ?: throw UnsupportedOperationException("${source.javaClass.name} is not a novel source")
        val result = suspendCoroutineUninterceptedOrReturn<Any?> { continuation ->
            try {
                method.invoke(source, page, continuation)
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        }
        return result as String
    }

    /**
     * The compiled form of `suspend fun fetchPageText(page: Page): String`.
     */
    private fun Class<*>.fetchPageTextMethod(): Method? {
        return methods.firstOrNull { method ->
            method.name == FETCH_PAGE_TEXT &&
                method.parameterTypes.size == 2 &&
                Page::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                method.parameterTypes[1].name == "kotlin.coroutines.Continuation"
        }
    }

    private fun Class<*>.hasInterface(name: String): Boolean {
        var current: Class<*>? = this
        while (current != null) {
            if (current.interfaces.any { it.name == name || it.hasInterface(name) }) return true
            current = current.superclass
        }
        return false
    }
}
