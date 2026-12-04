package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import mihon.core.archive.openFileDescriptor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Loader for PDF files, whose pages Android renders to images for the image viewers.
 */
internal class PdfPageLoader(file: UniFile, context: Context) : PageLoader() {

    private val descriptor = file.openFileDescriptor(context, "r")

    private val renderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }

    override var isLocal: Boolean = true

    override suspend fun getPages(): List<ReaderPage> {
        return (0..<renderer.pageCount).map { index ->
            ReaderPage(index).apply {
                stream = { ByteArrayInputStream(render(index)) }
                status = Page.State.READY
            }
        }
    }

    /**
     * Renders page [index] at twice its size in points, so text stays sharp when zoomed, on white
     * like paper, since PDF pages are transparent where nothing is drawn.
     */
    private fun render(index: Int): ByteArray = synchronized(renderer) {
        if (isRecycled) throw IOException("The PDF is closed")
        renderer.openPage(index).use { page ->
            val scale = min(RENDER_SCALE, MAX_WIDTH.toFloat() / page.width)
            val bitmap = Bitmap.createBitmap(
                (page.width * scale).roundToInt().coerceAtLeast(1),
                (page.height * scale).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                ByteArrayOutputStream().use { output ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
                    output.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    override fun recycle() {
        synchronized(renderer) {
            super.recycle()
            renderer.close()
            descriptor.close()
        }
    }

    private companion object {
        const val RENDER_SCALE = 2f
        const val MAX_WIDTH = 2400
        const val JPEG_QUALITY = 92
    }
}
