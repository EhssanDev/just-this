package dev.ehssan.libro

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** A book standing on the shelf: cover, spine shade on the correct side, reading progress. */
class BookCover(c: android.content.Context, private val b: Book, private val bmp: Bitmap?) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()

    override fun onDraw(cv: Canvas) {
        val d = context.dpf(1f)
        val w = width.toFloat() - 3 * d
        val h = height.toFloat() - 2 * d
        val r = 3 * d
        p.shader = null
        p.color = Color.argb(90, 0, 0, 0)
        cv.drawRoundRect(RectF(3 * d, 2 * d, w + 3 * d, h + 2 * d), r, r, p)
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)
        cv.save()
        cv.clipPath(clip)
        if (bmp != null) {
            val s = maxOf(w / bmp.width, h / bmp.height)
            val sw = bmp.width * s
            val sh = bmp.height * s
            val l = (w - sw) / 2f
            val t = (h - sh) / 2f
            cv.drawBitmap(bmp, null, RectF(l, t, l + sw, t + sh), p)
        } else {
            p.color = Color.HSVToColor(floatArrayOf((b.title.hashCode() and 0x7fffffff) % 360f, 0.45f, 0.45f))
            cv.drawRect(0f, 0f, w, h, p)
            tp.color = Color.WHITE
            tp.textSize = 15 * d
            tp.typeface = Typeface.create("serif", Typeface.BOLD)
            val sl = StaticLayout.Builder.obtain(b.title, 0, b.title.length, tp, (w - 24 * d).toInt()).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(6).build()
            cv.save()
            cv.translate(12 * d, (h - sl.height) / 2f)
            sl.draw(cv)
            cv.restore()
        }
        // spine: left for normal books, right for Arabic books
        val sx0 = if (b.rtl) w else 0f
        val sx1 = if (b.rtl) w - 16 * d else 16 * d
        p.shader = LinearGradient(sx0, 0f, sx1, 0f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, p)
        p.shader = LinearGradient(0f, 0f, w, h, Color.argb(40, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, p)
        p.shader = null
        if (b.last > 0) {
            p.color = Color.argb(150, 0, 0, 0)
            cv.drawRect(0f, h - 5 * d, w, h, p)
            p.color = Color.rgb(232, 184, 75)
            cv.drawRect(0f, h - 5 * d, w * (b.last + 1f) / b.pages, h, p)
        }
        cv.restore()
    }
}

class MainActivity : Activity() {
    override fun attachBaseContext(b: android.content.Context) {
        super.attachBaseContext(Lang.wrap(b))
    }

    private val cream = Color.rgb(245, 233, 211)
    private val muted = Color.rgb(176, 156, 128)
    private val gold = Color.rgb(232, 184, 75)

    private lateinit var col: LinearLayout
    private lateinit var shelf: LinearLayout
    private lateinit var countTv: TextView
    private lateinit var busy: ProgressBar
    private var importing = 0
    private val covers = HashMap<String, Bitmap?>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(61, 46, 33), Color.rgb(35, 26, 18)))
        col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(10), dp(16), dp(10))
        val tx = LinearLayout(this)
        tx.orientation = LinearLayout.VERTICAL
        val title = TextView(this)
        title.text = getString(R.string.app_name)
        title.setTextColor(cream)
        title.textSize = 30f
        title.typeface = Typeface.create("serif", Typeface.BOLD)
        tx.addView(title)
        countTv = TextView(this)
        countTv.setTextColor(muted)
        countTv.textSize = 13f
        tx.addView(countTv)
        head.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        val globe = TextView(this)
        globe.text = "🌐"
        globe.textSize = 22f
        globe.setPadding(dp(12), dp(8), dp(12), dp(8))
        globe.setOnClickListener { pickLanguage() }
        head.addView(globe)
        val add = TextView(this)
        add.text = getString(R.string.add_pdf)
        add.setTextColor(Color.rgb(40, 28, 14))
        add.textSize = 15f
        add.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        add.setPadding(dp(18), dp(10), dp(18), dp(10))
        add.background = GradientDrawable().also { it.setColor(gold); it.cornerRadius = dp(22).toFloat() }
        add.setOnClickListener { pick() }
        head.addView(add)
        col.addView(head)

        val sc = ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        shelf = LinearLayout(this)
        shelf.orientation = LinearLayout.VERTICAL
        sc.addView(shelf, FrameLayout.LayoutParams(-1, -2))
        col.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))

        busy = ProgressBar(this)
        busy.visibility = View.GONE
        root.addView(busy, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))

        root.setOnApplyWindowInsetsListener { _, ins ->
            val i = Ui.insets(ins)
            col.setPadding(i[0], i[1], i[2], i[3])
            ins
        }
        setContentView(root)
        handleIntent(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        handleIntent(i)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW && i.data != null) {
            val u = i.data!!
            i.data = null
            importAll(listOf(u), true)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(i, 7)
        } catch (e: Exception) {
            toast(getString(R.string.import_fail))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        if (rc != 7 || res != RESULT_OK || d == null) return
        val l = ArrayList<Uri>()
        val cd = d.clipData
        if (cd != null) for (k in 0 until cd.itemCount) l.add(cd.getItemAt(k).uri) else d.data?.let { l.add(it) }
        if (l.isNotEmpty()) importAll(l, false)
    }

    private fun importAll(uris: List<Uri>, open: Boolean) {
        importing += uris.size
        busy.visibility = View.VISIBLE
        Thread {
            var first: Book? = null
            for (u in uris) {
                try {
                    val b = Lib.import(applicationContext, u)
                    if (first == null) first = b
                } catch (e: ImportError) {
                    runOnUiThread { toast(getString(if (e.code == "password") R.string.import_pw else R.string.import_fail)) }
                } catch (e: Exception) {
                    runOnUiThread { toast(getString(R.string.import_fail)) }
                }
                runOnUiThread {
                    importing--
                    if (importing <= 0) busy.visibility = View.GONE
                    refresh()
                }
            }
            val f = first
            if (open && f != null) runOnUiThread { openBook(f) }
        }.start()
    }

    private fun openBook(b: Book) {
        startActivity(Intent(this, ReaderActivity::class.java).putExtra("id", b.id))
    }

    private fun cover(id: String): Bitmap? = covers.getOrPut(id) {
        try {
            BitmapFactory.decodeFile(Lib.cover(this, id).path)
        } catch (e: Exception) {
            null
        }
    }

    private fun refresh() {
        val books = Lib.all(this).sortedByDescending { maxOf(it.opened, it.added) }
        countTv.text = if (books.isEmpty()) "" else getString(R.string.books_count, books.size)
        shelf.removeAllViews()
        val dm = resources.displayMetrics
        val wdp = dm.widthPixels / dm.density
        val cols = if (wdp >= 900) 6 else if (wdp >= 700) 5 else if (wdp >= 480) 4 else 3
        val pad = dp(18)
        val gap = dp(14)
        val cw = (dm.widthPixels - 2 * pad - (cols - 1) * gap) / cols
        val ch = (cw * 1.45f).toInt()
        val rowH = ch + dp(18) + dp(8)
        val rows = maxOf((books.size + cols - 1) / cols, ((dm.heightPixels - dp(120)) / rowH).coerceAtLeast(2) + 0)
        for (r in 0 until rows) {
            val row = FrameLayout(this)
            val plank = View(this)
            plank.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(168, 130, 84), Color.rgb(122, 90, 54), Color.rgb(75, 53, 32), Color.rgb(46, 31, 18)))
            row.addView(plank, FrameLayout.LayoutParams(-1, dp(22), Gravity.BOTTOM))
            val line = LinearLayout(this)
            line.gravity = Gravity.BOTTOM
            line.setPadding(pad, dp(8), pad, dp(18))
            for (k in 0 until cols) {
                val idx = r * cols + k
                val lp = LinearLayout.LayoutParams(cw, ch)
                if (k > 0) lp.marginStart = gap
                if (idx < books.size) {
                    val b = books[idx]
                    val v = BookCover(this, b, cover(b.id))
                    v.setOnClickListener { openBook(b) }
                    v.setOnLongClickListener { menu(b); true }
                    line.addView(v, lp)
                } else line.addView(View(this), lp)
            }
            row.addView(line, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            shelf.addView(row, LinearLayout.LayoutParams(-1, -2))
            if (r == 0 && books.isEmpty()) {
                val e = LinearLayout(this)
                e.orientation = LinearLayout.VERTICAL
                e.gravity = Gravity.CENTER
                e.setPadding(dp(32), 0, dp(32), dp(24))
                val t = TextView(this)
                t.text = getString(R.string.empty_title)
                t.setTextColor(cream)
                t.textSize = 22f
                t.gravity = Gravity.CENTER
                t.typeface = Typeface.create("serif", Typeface.BOLD)
                e.addView(t)
                val s = TextView(this)
                s.text = getString(R.string.empty_sub)
                s.setTextColor(muted)
                s.textSize = 14f
                s.gravity = Gravity.CENTER
                s.setPadding(0, dp(8), 0, 0)
                e.addView(s)
                row.addView(e, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            }
        }
    }

    private fun menu(b: Book) {
        val dirLabel = getString(R.string.menu_dir) + ": " + getString(if (b.rtl) R.string.dir_rtl else R.string.dir_ltr)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(b.title)
            .setItems(arrayOf(getString(R.string.menu_rename), dirLabel, getString(R.string.menu_delete))) { _, w ->
                when (w) {
                    0 -> rename(b)
                    1 -> {
                        Lib.update(this, b.id) { it.rtl = !it.rtl }
                        refresh()
                    }
                    else -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setMessage(getString(R.string.delete_confirm, b.title))
                        .setPositiveButton(R.string.menu_delete) { _, _ ->
                            covers.remove(b.id)
                            Lib.remove(this, b.id)
                            refresh()
                        }
                        .setNegativeButton(R.string.cancel, null).show()
                }
            }.show()
    }

    private fun rename(b: Book) {
        val f = EditText(this)
        f.setText(b.title)
        f.setSingleLine()
        val wrap = FrameLayout(this)
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(f, FrameLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.menu_rename)
            .setView(wrap)
            .setPositiveButton(R.string.save) { _, _ ->
                val n = f.text.toString().trim()
                if (n.isNotEmpty()) {
                    Lib.update(this, b.id) { it.title = n }
                    refresh()
                }
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun pickLanguage() {
        val codes = arrayOf("", "en", "ar", "de")
        val names = arrayOf(getString(R.string.lang_system), "English", "العربية", "Deutsch")
        val cur = codes.indexOf(Lang.get(this)).coerceAtLeast(0)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.language)
            .setSingleChoiceItems(names, cur) { d, w ->
                Lang.set(this, codes[w])
                d.dismiss()
                recreate()
            }.show()
    }
}
