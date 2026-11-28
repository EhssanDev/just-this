package dev.ehssan.libro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File

/** Thin wrapper around PdfRenderer (which only allows one open page at a time). */
class PdfDoc(file: File) : Closeable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val r: PdfRenderer = try {
        PdfRenderer(pfd)
    } catch (e: Exception) {
        pfd.close()
        throw e
    }
    val count: Int = r.pageCount
    val aspect: Float

    init {
        val p = r.openPage(0)
        aspect = p.width.toFloat() / p.height.toFloat()
        p.close()
    }

    /** Renders page [i] centered on a white [w] x [h] bitmap, keeping the page's proportions. */
    @Synchronized
    fun render(i: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        val p = r.openPage(i)
        try {
            val pa = p.width.toFloat() / p.height.toFloat()
            var fw = w
            var fh = h
            if (w.toFloat() / h > pa) fw = (h * pa).toInt().coerceAtLeast(1) else fh = (w / pa).toInt().coerceAtLeast(1)
            if (fw == w && fh == h || (Math.abs(fw - w) <= 2 && Math.abs(fh - h) <= 2)) {
                p.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            } else {
                val tmp = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
                tmp.eraseColor(Color.WHITE)
                p.render(tmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                Canvas(out).drawBitmap(tmp, ((w - fw) / 2).toFloat(), ((h - fh) / 2).toFloat(), null)
                tmp.recycle()
            }
        } finally {
            p.close()
        }
        return out
    }

    @Synchronized
    override fun close() {
        try { r.close() } catch (e: Exception) { }
        try { pfd.close() } catch (e: Exception) { }
    }
}
