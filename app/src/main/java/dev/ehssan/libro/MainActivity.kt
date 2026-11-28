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
import android.text.Editable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class ShelfTheme(
    val w1: Int, val w2: Int, val plank: IntArray, val text: Int, val muted: Int,
    val card: Int, val accent: Int, val onAccent: Int
) {
    companion object {
        fun of(i: Int) = when (i) {
            1 -> ShelfTheme(Color.rgb(19, 26, 40), Color.rgb(9, 12, 19),
                intArrayOf(Color.rgb(78, 92, 116), Color.rgb(58, 70, 92), Color.rgb(38, 47, 64), Color.rgb(24, 30, 42)),
                Color.rgb(226, 232, 242), Color.rgb(130, 142, 162), Color.argb(34, 255, 255, 255), Color.rgb(126, 168, 255), Color.rgb(10, 20, 40))
            2 -> ShelfTheme(Color.rgb(246, 239, 226), Color.rgb(230, 218, 196),
                intArrayOf(Color.rgb(201, 168, 119), Color.rgb(176, 138, 87), Color.rgb(142, 107, 62), Color.rgb(111, 82, 48)),
                Color.rgb(58, 42, 26), Color.rgb(125, 104, 78), Color.argb(130, 255, 255, 255), Color.rgb(196, 120, 32), Color.WHITE)
            else -> ShelfTheme(Color.rgb(61, 46, 33), Color.rgb(35, 26, 18),
                intArrayOf(Color.rgb(168, 130, 84), Color.rgb(122, 90, 54), Color.rgb(75, 53, 32), Color.rgb(46, 31, 18)),
                Color.rgb(245, 233, 211), Color.rgb(176, 156, 128), Color.argb(36, 255, 255, 255), Color.rgb(232, 184, 75), Color.rgb(40, 28, 14))
        }
    }
}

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

    private lateinit var th: ShelfTheme
    private lateinit var kit: Kit
    private lateinit var col: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var countTv: TextView
    private lateinit var search: EditText
    private lateinit var fab: FrameLayout
    private lateinit var busy: ProgressBar
    private lateinit var rootFl: FrameLayout
    private lateinit var adBox: FrameLayout
    private var adH = 0
    private var insB = 0
    private var adsStarted = false
    private lateinit var scroll: ScrollView
    private lateinit var shelfView: ShelfView
    private var pull: FrameLayout? = null
    private var pullCover: View? = null
    private var pullInfo: View? = null
    private var pullScrim: View? = null
    private var pullRect = RectF()
    private var backCb: Any? = null
    private val spineColors = HashMap<String, Int>()
    private var importing = 0
    private val covers = HashMap<String, Bitmap?>()
    private val plankText = Color.rgb(245, 233, 211)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        th = ShelfTheme.of(Cfg.int(this, Cfg.SHELF, 0))
        kit = Kit(this)
        val root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(th.w1, th.w2))
        col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(22), dp(8), dp(8), dp(8))
        head.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(th.plank[1], th.plank[3]))
        head.elevation = dpf(6f)
        val tx = LinearLayout(this)
        tx.orientation = LinearLayout.VERTICAL
        val title = TextView(this)
        title.text = getString(R.string.app_name)
        title.setTextColor(plankText)
        title.textSize = 30f
        title.typeface = Typeface.create("serif", Typeface.BOLD)
        tx.addView(title)
        countTv = TextView(this)
        countTv.setTextColor(Color.argb(190, 245, 233, 211))
        countTv.textSize = 13f
        tx.addView(countTv)
        head.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(icon(Ico.SEARCH) { toggleSearch() })
        head.addView(icon(Ico.SORT) { sortDialog() })
        head.addView(icon(Ico.GEAR) { settingsSheet() })
        col.addView(head)

        search = EditText(this)
        search.hint = getString(R.string.search_hint)
        search.setHintTextColor(th.muted)
        search.setTextColor(th.text)
        search.textSize = 15f
        search.setSingleLine()
        search.background = GradientDrawable().also { it.setColor(th.card); it.cornerRadius = dp(14).toFloat() }
        search.setPadding(dp(16), dp(10), dp(16), dp(10))
        search.visibility = View.GONE
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) { refresh() }
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        })
        col.addView(search, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(dp(18), dp(6), dp(18), dp(6)) })

        val sc = ScrollView(this)
        scroll = sc
        sc.isVerticalScrollBarEnabled = false
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        sc.addView(content, FrameLayout.LayoutParams(-1, -2))
        col.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
        adBox = FrameLayout(this)
        adBox.visibility = View.GONE
        col.addView(adBox, LinearLayout.LayoutParams(-1, -2))

        fab = FrameLayout(this)
        fab.background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(th.accent) }
        fab.elevation = dpf(8f)
        fab.addView(Ico(this, Ico.PLUS, th.onAccent), FrameLayout.LayoutParams(-1, -1))
        fab.setOnClickListener { pick() }
        root.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END).also { it.setMargins(0, 0, dp(20), dp(24)) })

        shelfView = ShelfView(this)
        shelfView.th = th
        shelfView.onTap = { b, r -> pullOut(b, r) }
        shelfView.onLong = { b -> menu(b) }
        rootFl = root
        busy = ProgressBar(this)
        busy.visibility = View.GONE
        root.addView(busy, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))

        root.setOnApplyWindowInsetsListener { _, ins ->
            val i = Ui.insets(ins)
            col.setPadding(i[0], 0, i[2], 0)
            (col.getChildAt(0)).setPadding(dp(22) + i[0], i[1] + dp(8), dp(8) + i[2], dp(8))
            insB = i[3]
            adBox.setPadding(0, 0, 0, i[3])
            placeFab(i[2])
            content.setPadding(0, 0, 0, 0)
            ins
        }
        setContentView(root)
        handleIntent(intent)
        if (!adsStarted) {
            adsStarted = true
            Ads.start(this) {
                runOnUiThread {
                    Ads.banner(this, adBox) { h ->
                        adH = h
                        placeFab(fabInsR)
                    }
                }
            }
        }
    }

    private var fabInsR = 0

    /** The + button floats above the ad banner (if there is one) and the system bar. */
    private fun placeFab(insRight: Int) {
        fabInsR = insRight
        val lp = fab.layoutParams as FrameLayout.LayoutParams
        lp.setMargins(0, 0, dp(20) + insRight, dp(24) + (if (adH > 0) adH + insB else insB))
        fab.requestLayout()
    }

    private fun icon(kind: Int, click: () -> Unit): View {
        val v = Ico(this, kind, plankText)
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        return v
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
        removePull()
        refresh()
    }

    private fun spines() = Cfg.int(this, Cfg.VIEW, 0) == 0

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun toggleSearch() {
        val on = search.visibility != View.VISIBLE
        search.visibility = if (on) View.VISIBLE else View.GONE
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (on) {
            search.requestFocus()
            imm.showSoftInput(search, 0)
        } else {
            search.setText("")
            imm.hideSoftInputFromWindow(search.windowToken, 0)
        }
    }

    private fun sortDialog() {
        val names = arrayOf(getString(R.string.sort_recent), getString(R.string.sort_az), getString(R.string.sort_added), getString(R.string.sort_progress))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.sort_title)
            .setSingleChoiceItems(names, Cfg.int(this, Cfg.SORT, 0)) { d, w ->
                Cfg.put(this, Cfg.SORT, w)
                d.dismiss()
                refresh()
            }.show()
    }

    private fun settingsSheet() {
        kit.sheet(0f, true) { box, d ->
            box.addView(kit.text(getString(R.string.settings), 21f, kit.ink, true, true))
            box.addView(kit.section(getString(R.string.shelf_style)))
            box.addView(kit.swatches(
                listOf(Color.rgb(122, 90, 54), Color.rgb(38, 47, 64), Color.rgb(236, 224, 202)),
                listOf(getString(R.string.style_wood), getString(R.string.style_night), getString(R.string.style_light)),
                Cfg.int(this, Cfg.SHELF, 0)
            ) { i ->
                Cfg.put(this, Cfg.SHELF, i)
                d.dismiss()
                recreate()
            })
            box.addView(kit.section(getString(R.string.shelf_view)))
            box.addView(kit.seg(listOf(getString(R.string.view_spines), getString(R.string.view_covers)), Cfg.int(this, Cfg.VIEW, 0)) { i ->
                Cfg.put(this, Cfg.VIEW, i)
                d.dismiss()
                recreate()
            })
            box.addView(kit.switchRow(getString(R.string.sounds), Cfg.bool(this, Cfg.SOUND, true)) { Cfg.put(this, Cfg.SOUND, it) })
            if (Ads.privacyOptionsRequired(this)) {
                val pv = kit.text(getString(R.string.privacy_options) + "   ›", 15f)
                pv.setPadding(dp(16), dp(14), dp(16), dp(14))
                pv.background = kit.round(Color.argb(40, 128, 128, 128), 14)
                pv.setOnClickListener { Ads.showPrivacyOptions(this) }
                box.addView(pv, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(10) })
            }
            box.addView(kit.section(getString(R.string.language)))
            val codes = Lang.codes
            val cur = codes.indexOf(Lang.get(this)).coerceAtLeast(0)
            val row = kit.text((if (cur == 0) getString(R.string.lang_system) else Lang.names[cur]) + "   ›", 15f)
            row.setPadding(dp(16), dp(14), dp(16), dp(14))
            row.background = kit.round(Color.argb(40, 128, 128, 128), 14)
            row.setOnClickListener {
                val items = Array(codes.size) { if (it == 0) getString(R.string.lang_system) else Lang.names[it] }
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.language)
                    .setSingleChoiceItems(items, cur) { dlg, i ->
                        dlg.dismiss()
                        Lang.set(this, codes[i])
                        d.dismiss()
                        recreate()
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
            box.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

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
                    Sfx.play(this, Sfx.PLACE)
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

    private fun pctOf(b: Book) = if (b.last <= 0) 0 else ((b.last + 1) * 100f / b.pages).toInt().coerceIn(1, 100)

    private fun refresh() {
        val all = Lib.all(this)
        val q = search.text.toString().trim().lowercase()
        var books: List<Book> = all
        books = when (Cfg.int(this, Cfg.SORT, 0)) {
            1 -> books.sortedBy { it.title.lowercase() }
            2 -> books.sortedByDescending { it.added }
            3 -> books.sortedByDescending { it.last.toFloat() / it.pages }
            else -> books.sortedByDescending { maxOf(it.opened, it.added) }
        }
        countTv.text = if (all.isEmpty()) "" else getString(R.string.books_count, all.size)
        content.removeAllViews()
        run {
            fab.visibility = View.VISIBLE
            val vh = if (scroll.height > 0) scroll.height else resources.displayMetrics.heightPixels - dp(120)
            shelfView.minH = vh
            shelfView.th = th
            shelfView.covers = !spines()
            shelfView.coverOf = { cover(it.id) }
            shelfView.match = if (q.isEmpty()) null else books.filter { it.title.lowercase().contains(q) }.map { it.id }.toSet()
            shelfView.setBooks(books) { spineColor(it) }
            (shelfView.parent as? android.view.ViewGroup)?.removeView(shelfView)
            val wrap = FrameLayout(this)
            wrap.addView(shelfView, FrameLayout.LayoutParams(-1, -2))
            if (all.isEmpty()) wrap.addView(emptyView(), FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(60) })
            content.addView(wrap, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun emptyView(): View {
        val e = LinearLayout(this)
        e.orientation = LinearLayout.VERTICAL
        e.gravity = Gravity.CENTER
        e.setPadding(dp(40), dp(24), dp(40), dp(24))
        e.background = GradientDrawable().also { it.setColor(Color.argb(150, 0, 0, 0)); it.cornerRadius = dp(18).toFloat() }
        val t = TextView(this)
        t.text = getString(R.string.empty_title)
        t.setTextColor(plankText)
        t.textSize = 22f
        t.gravity = Gravity.CENTER
        t.typeface = Typeface.create("serif", Typeface.BOLD)
        e.addView(t)
        val s = TextView(this)
        s.text = getString(R.string.empty_sub)
        s.setTextColor(Color.argb(200, 245, 233, 211))
        s.textSize = 14f
        s.gravity = Gravity.CENTER
        s.setPadding(0, dp(8), 0, 0)
        e.addView(s)
        return FrameLayout(this).also { it.setPadding(dp(30), 0, dp(30), 0); it.addView(e) }
    }

    private fun spineColor(b: Book): Int = spineColors.getOrPut(b.id) {
        val hv = floatArrayOf((b.title.hashCode() and 0x7fffffff) % 360f, 0.5f, 0.48f)
        val bm = cover(b.id)
        if (bm != null) {
            val sm = Bitmap.createScaledBitmap(bm, 8, 8, true)
            var r = 0L; var g = 0L; var bl = 0L
            for (x in 0 until 8) for (y in 0 until 8) { val px = sm.getPixel(x, y); r += Color.red(px); g += Color.green(px); bl += Color.blue(px) }
            val avg = Color.rgb((r / 64).toInt(), (g / 64).toInt(), (bl / 64).toInt())
            val h = FloatArray(3)
            Color.colorToHSV(avg, h)
            if (h[1] < 0.14f) { h[0] = hv[0]; h[1] = 0.42f } else h[1] = (h[1] * 1.15f).coerceAtMost(0.8f)
            h[2] = h[2].coerceIn(0.32f, 0.66f)
            Color.HSVToColor(h)
        } else Color.HSVToColor(hv)
    }

    // ---------- pulling a book off the shelf ----------

    private fun pullOpen() = pull != null

    private fun pullOut(b: Book, rShelf: RectF) {
        if (pull != null) return
        Sfx.play(this, Sfx.PULL)
        val root = rootFl
        val sl = IntArray(2)
        val rl = IntArray(2)
        shelfView.getLocationOnScreen(sl)
        root.getLocationOnScreen(rl)
        pullRect = RectF(rShelf).also { it.offset((sl[0] - rl[0]).toFloat(), (sl[1] - rl[1]).toFloat()) }
        shelfView.hiddenId = b.id

        val bm = cover(b.id)
        val asp = if (bm != null) bm.width.toFloat() / bm.height else 0.69f
        val W = root.width.toFloat()
        val H = root.height.toFloat()
        var ch = minOf(H * 0.52f, dpf(420f))
        var cw = ch * asp
        if (cw > W * 0.72f) { cw = W * 0.72f; ch = cw / asp }

        val ov = FrameLayout(this)
        val scrim = View(this)
        scrim.setBackgroundColor(Color.argb(225, 8, 5, 3))
        scrim.alpha = 0f
        ov.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        val colm = LinearLayout(this)
        colm.orientation = LinearLayout.VERTICAL
        colm.gravity = Gravity.CENTER_HORIZONTAL
        val big = BookCover(this, b, bm)
        big.elevation = dpf(18f)
        colm.addView(big, LinearLayout.LayoutParams(cw.toInt(), ch.toInt()))
        val info = LinearLayout(this)
        info.orientation = LinearLayout.VERTICAL
        info.gravity = Gravity.CENTER_HORIZONTAL
        info.setPadding(dp(28), dp(22), dp(28), 0)
        val t = TextView(this)
        t.text = b.title
        t.setTextColor(plankText)
        t.textSize = 22f
        t.gravity = Gravity.CENTER
        t.maxLines = 2
        t.ellipsize = TextUtils.TruncateAt.END
        t.typeface = Typeface.create("serif", Typeface.BOLD)
        info.addView(t)
        val pc = pctOf(b)
        val st = TextView(this)
        st.text = if (b.last > 0) getString(R.string.cont_info, b.last + 1, b.pages, pc) else getString(R.string.pages_n, b.pages)
        st.setTextColor(Color.argb(190, 245, 233, 211))
        st.textSize = 13.5f
        st.setPadding(0, dp(4), 0, dp(18))
        info.addView(st)
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        val go = TextView(this)
        go.text = getString(if (b.last > 0) R.string.continue_reading else R.string.read)
        go.setTextColor(th.onAccent)
        go.textSize = 16f
        go.gravity = Gravity.CENTER
        go.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        go.background = GradientDrawable().also { it.setColor(th.accent); it.cornerRadius = dp(26).toFloat() }
        go.setPadding(dp(34), dp(14), dp(34), dp(14))
        go.setOnClickListener { openWithAnim(b) }
        row.addView(go)
        val more = FrameLayout(this)
        more.background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(Color.argb(46, 255, 255, 255)) }
        more.addView(Ico(this, Ico.SLIDERS, plankText), FrameLayout.LayoutParams(-1, -1))
        more.setOnClickListener { removePull(); menu(b) }
        row.addView(more, LinearLayout.LayoutParams(dp(50), dp(50)).also { it.marginStart = dp(12) })
        info.addView(row)
        colm.addView(info, LinearLayout.LayoutParams(-1, -2))
        ov.addView(colm, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        scrim.setOnClickListener { closePull() }
        big.setOnClickListener { openWithAnim(b) }
        root.addView(ov, FrameLayout.LayoutParams(-1, -1))
        pull = ov
        pullCover = big
        pullInfo = info
        pullScrim = scrim
        registerBack()

        info.alpha = 0f
        scrim.animate().alpha(1f).setDuration(280).start()
        big.post {
            val loc = IntArray(2)
            big.getLocationOnScreen(loc)
            val cx = loc[0] - rl[0] + big.width / 2f
            val cy = loc[1] - rl[1] + big.height / 2f
            big.pivotX = big.width / 2f
            big.pivotY = big.height / 2f
            big.translationX = pullRect.centerX() - cx
            big.translationY = pullRect.centerY() - cy
            big.scaleX = (pullRect.width() / big.width).coerceAtLeast(0.05f)
            big.scaleY = pullRect.height() / big.height
            big.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(460)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            info.animate().alpha(1f).setStartDelay(260).setDuration(240).start()
        }
    }

    private fun closePull() {
        val big = pullCover ?: return
        Sfx.play(this, Sfx.PLACE)
        pullInfo?.animate()?.alpha(0f)?.setDuration(120)?.start()
        pullScrim?.animate()?.alpha(0f)?.setDuration(300)?.start()
        val rl = IntArray(2)
        val loc = IntArray(2)
        rootFl.getLocationOnScreen(rl)
        big.getLocationOnScreen(loc)
        val cx = loc[0] - rl[0] + big.width / 2f
        val cy = loc[1] - rl[1] + big.height / 2f
        big.animate().translationX(pullRect.centerX() - cx).translationY(pullRect.centerY() - cy)
            .scaleX((pullRect.width() / big.width).coerceAtLeast(0.05f)).scaleY(pullRect.height() / big.height)
            .setDuration(320).setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
            .withEndAction { removePull() }.start()
    }

    private fun removePull() {
        pull?.let { rootFl.removeView(it) }
        pull = null
        pullCover = null
        pullInfo = null
        pullScrim = null
        unregisterBack()
        if (::shelfView.isInitialized) shelfView.hiddenId = null
    }

    @Suppress("DEPRECATION")
    private fun openWithAnim(b: Book) {
        val big = pullCover ?: return
        big.isClickable = false
        pullInfo?.animate()?.alpha(0f)?.setDuration(160)?.start()
        pullScrim?.animate()?.alpha(1f)?.setDuration(300)?.start()
        val rl = IntArray(2)
        val loc = IntArray(2)
        rootFl.getLocationOnScreen(rl)
        big.getLocationOnScreen(loc)
        val cx = loc[0] - rl[0] + big.width / 2f
        val cy = loc[1] - rl[1] + big.height / 2f
        val s = minOf((rootFl.width - dp(28)) / big.width.toFloat(), (rootFl.height - dp(28)) / big.height.toFloat())
        big.animate().translationX(rootFl.width / 2f - cx).translationY(rootFl.height / 2f - cy).scaleX(s).scaleY(s)
            .setDuration(340).setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
            .withEndAction {
                startActivity(Intent(this, ReaderActivity::class.java).putExtra("id", b.id).putExtra("intro", true))
                overridePendingTransition(0, 0)
            }.start()
    }

    private fun registerBack() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val cb = android.window.OnBackInvokedCallback { closePull() }
            backCb = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        }
    }

    private fun unregisterBack() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            (backCb as? android.window.OnBackInvokedCallback)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        backCb = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pullOpen()) closePull() else super.onBackPressed()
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
                            Sfx.play(this, Sfx.DROP)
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
}
