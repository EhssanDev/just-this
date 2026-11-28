package dev.ehssan.libro

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

class Book(val id: String, var title: String, val pages: Int, var rtl: Boolean, var last: Int, val added: Long, var opened: Long, var marks: MutableList<Int> = ArrayList())

class ImportError(val code: String) : Exception(code)

/** The bookshelf: PDFs are copied into the app, metadata lives in one small JSON string. */
object Lib {
    private fun prefs(c: Context) = c.getSharedPreferences("lib", Context.MODE_PRIVATE)
    private fun booksDir(c: Context) = File(c.filesDir, "books").also { it.mkdirs() }
    private fun coversDir(c: Context) = File(c.filesDir, "covers").also { it.mkdirs() }
    fun pdf(c: Context, id: String) = File(booksDir(c), "$id.pdf")
    fun cover(c: Context, id: String) = File(coversDir(c), "$id.jpg")

    @Synchronized
    fun all(c: Context): MutableList<Book> {
        val out = ArrayList<Book>()
        try {
            val a = JSONArray(prefs(c).getString("books", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Book(o.getString("id"), o.getString("title"), o.getInt("pages"), o.optBoolean("rtl"), o.optInt("last"), o.optLong("added"), o.optLong("opened"), readMarks(o)))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun readMarks(o: JSONObject): MutableList<Int> {
        val out = ArrayList<Int>()
        val a = o.optJSONArray("marks") ?: return out
        for (i in 0 until a.length()) out.add(a.optInt(i))
        return out
    }

    @Synchronized
    private fun write(c: Context, l: List<Book>) {
        val a = JSONArray()
        for (b in l) a.put(JSONObject().put("id", b.id).put("title", b.title).put("pages", b.pages).put("rtl", b.rtl).put("last", b.last).put("added", b.added).put("opened", b.opened).put("marks", JSONArray(b.marks)))
        prefs(c).edit().putString("books", a.toString()).apply()
    }

    @Synchronized
    fun get(c: Context, id: String): Book? = all(c).firstOrNull { it.id == id }

    @Synchronized
    fun update(c: Context, id: String, fn: (Book) -> Unit) {
        val l = all(c)
        val b = l.firstOrNull { it.id == id } ?: return
        fn(b)
        write(c, l)
    }

    @Synchronized
    fun remove(c: Context, id: String) {
        write(c, all(c).filter { it.id != id })
        pdf(c, id).delete()
        cover(c, id).delete()
    }

    private val rng = SecureRandom()
    private fun rid() = (1..10).map { "abcdefghijklmnopqrstuvwxyz0123456789"[rng.nextInt(36)] }.joinToString("")

    /** Copies the PDF in, makes a cover, detects Arabic/Hebrew and adds it to the shelf. Call off the main thread. */
    fun import(c: Context, uri: Uri): Book {
        val id = rid()
        val f = pdf(c, id)
        var title = ""
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) title = it.getString(0) ?: ""
            }
        } catch (e: Exception) {
        }
        title = title.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "").replace('_', ' ').trim().ifEmpty { "Book" }
        try {
            c.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
        } catch (e: Exception) {
            f.delete()
            throw ImportError("read")
        }
        var pages = 0
        try {
            PdfDoc(f).use { d ->
                pages = d.count
                if (pages < 1) throw ImportError("bad")
                val w = 640
                val bmp = d.render(0, w, (w / d.aspect).toInt().coerceIn(200, 1200))
                cover(c, id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                bmp.recycle()
            }
        } catch (e: ImportError) {
            f.delete()
            throw e
        } catch (e: SecurityException) {
            f.delete()
            throw ImportError("password")
        } catch (e: Exception) {
            f.delete()
            throw ImportError("bad")
        }
        val now = System.currentTimeMillis()
        val b = Book(id, title, pages, detectRtl(c, f, title), 0, now, 0)
        synchronized(this) {
            val l = all(c)
            l.add(b)
            write(c, l)
        }
        return b
    }

    /** Looks at the text of the first pages (and the file name) to see if the book is Arabic/Hebrew. */
    private fun detectRtl(c: Context, f: File, title: String): Boolean {
        var rtl = 0
        var ltr = 0
        fun count(s: String) {
            for (ch in s) {
                val x = ch.code
                if (x in 0x0590..0x08FF || x in 0xFB1D..0xFDFF || x in 0xFE70..0xFEFF) rtl++
                else if (ch.isLetter() && x < 0x250) ltr++
            }
        }
        try {
            PDFBoxResourceLoader.init(c.applicationContext)
            PDDocument.load(f, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                val st = PDFTextStripper()
                st.startPage = 1
                st.endPage = minOf(doc.numberOfPages, 12)
                count(st.getText(doc))
            }
        } catch (e: Throwable) {
        }
        if (rtl + ltr >= 40) return rtl > ltr
        rtl = 0
        ltr = 0
        count(title)
        return rtl > ltr
    }
}
