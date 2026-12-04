package eu.kanade.tachiyomi.ui.reader.viewer.text

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import eu.kanade.tachiyomi.ui.reader.loader.TextResource
import logcat.LogPriority
import org.json.JSONObject
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayInputStream

/**
 * The WebView a [TextViewer] shows a chapter in. JavaScript is on for the viewer's own script; the
 * chapter's HTML is sanitised before it gets here, and every request it makes is answered through
 * [Listener.openResource], so it can't reach the network or files on its own.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class TextWebView(
    context: Context,
    private val listener: Listener,
) : WebView(context) {

    interface Listener {
        fun openResource(url: String): TextResource?
        fun onTap(x: Float, y: Float)
        fun onProgress(progress: Int, atEnd: Boolean)
        fun onNextChapter()
        fun onPastEnd()
        fun onPastStart()
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (width > 0 && height > 0) listener.onTap(e.x / width, e.y / height)
                return false
            }
        },
    )

    /**
     * Progress to restore once the page has loaded.
     */
    private var pendingProgress: Int? = null

    init {
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = false
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        addJavascriptInterface(Bridge(), TextDocument.BRIDGE)
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // The chapter itself is loaded as data, and data: images need no network
                val scheme = request.url.scheme
                if (request.isForMainFrame || (scheme != "http" && scheme != "https")) return null
                val url = request.url.toString()
                val resource = try {
                    listener.openResource(url)
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Couldn't load $url" }
                    null
                }
                return if (resource != null) {
                    WebResourceResponse(resource.mimeType?.substringBefore(';'), null, resource.stream)
                } else {
                    WebResourceResponse(null, null, 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
            }

            // Links inside a chapter only jump within it; nothing navigates away from the chapter
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                request.url.fragment?.let { fragment ->
                    evaluateJavascript(
                        "var e=document.getElementById(${JSONObject.quote(fragment)});if(e)e.scrollIntoView();",
                        null,
                    )
                }
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pendingProgress?.let { restore(it) }
                pendingProgress = null
            }
        }
    }

    /**
     * Shows [document] and scrolls to [progress] once it has loaded.
     */
    fun show(document: String, baseUrl: String, progress: Int) {
        pendingProgress = progress
        loadDataWithBaseURL(baseUrl, document, "text/html", "utf-8", null)
    }

    private fun restore(progress: Int) {
        evaluateJavascript("window.readerRestore($progress)", null)
    }

    fun seek(progress: Int) {
        evaluateJavascript("window.readerSeek && window.readerSeek($progress)", null)
    }

    fun setStyle(css: String) {
        evaluateJavascript("window.readerSetStyle && window.readerSetStyle(${JSONObject.quote(css)})", null)
    }

    fun setFooter(html: String) {
        evaluateJavascript("window.readerSetFooter && window.readerSetFooter(${JSONObject.quote(html)})", null)
    }

    fun page(forward: Boolean) {
        evaluateJavascript("window.readerPage && window.readerPage($forward)", null)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    /**
     * Called by the page's script, on a background thread.
     */
    private inner class Bridge {
        @JavascriptInterface
        fun onProgress(progress: Int, atEnd: Boolean) {
            post { listener.onProgress(progress.coerceIn(0, TextDocument.PROGRESS_MAX), atEnd) }
        }

        @JavascriptInterface
        fun onNextChapter() {
            post { listener.onNextChapter() }
        }

        @JavascriptInterface
        fun onPastEnd() {
            post { listener.onPastEnd() }
        }

        @JavascriptInterface
        fun onPastStart() {
            post { listener.onPastStart() }
        }
    }
}
