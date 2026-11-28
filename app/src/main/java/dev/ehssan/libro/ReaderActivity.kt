package dev.ehssan.libro

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.content.res.ColorStateList
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.animation.AccelerateInterpolator
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ReaderActivity : Activity() {
    override fun attachBaseContext(b: android.content.Context) {
        super.attachBaseContext(Lang.wrap(b))
    }

    private var doc: PdfDoc? = null
    private lateinit var kit: Kit
    private lateinit var flip: FlipView
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var pageTv: TextView
    private lateinit var miniTv: TextView
    private lateinit var line: ProgressLine
    private lateinit var seek: SeekBar
    private lateinit var bmIco: Ico
    private lateinit var preview: LinearLayout
    private lateinit var previewImg: ImageView
    private lateinit var previewTv: TextView
    private lateinit var book: Book
    private var bars = true
    private var tracking = false
    private var inset = intArrayOf(0, 0, 0, 0)
    private val h = Handler(Looper.getMainLooper())
    private val hide = Runnable { showBars(false) }
    private val thumbExec = Executors.newSingleThreadExecutor()
    private var thumbSeq = 0

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val b = Lib.get(this, intent.getStringExtra("id") ?: "")
        if (b == null) {
            finish()
            return
        }
        book = b
        try {
            doc = PdfDoc(Lib.pdf(this, b.id))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.import_fail, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        kit = Kit(this)
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.rgb(17, 13, 10))
        flip = FlipView(this)
        root.addView(flip, FrameLayout.LayoutParams(-1, -1))

        line = ProgressLine(this)
        root.addView(line, FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM))
        miniTv = TextView(this)
        miniTv.setTextColor(Color.argb(140, 255, 255, 255))
        miniTv.textSize = 11f
        miniTv.alpha = 0f
        root.addView(miniTv, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(8) })

        // top bar
        top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(225, 0, 0, 0), Color.TRANSPARENT))
        top.addView(icon(Ico.BACK) { finish() })
        val tl = LinearLayout(this)
        tl.orientation = LinearLayout.VERTICAL
        val title = TextView(this)
        title.text = book.title
        title.setTextColor(Color.WHITE)
        title.textSize = 16f
        title.setSingleLine()
        title.ellipsize = TextUtils.TruncateAt.END
        title.typeface = Typeface.create("serif", Typeface.BOLD)
        tl.addView(title)
        top.addView(tl, LinearLayout.LayoutParams(0, -2, 1f))
        bmIco = Ico(this, Ico.BOOKMARK, Color.WHITE)
        bmIco.setOnClickListener { toggleMark() }
        bmIco.setOnLongClickListener { marksDialog(); true }
        bmIco.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        top.addView(bmIco)
        top.addView(icon(Ico.LIST) { marksDialog() })
        top.addView(icon(Ico.SLIDERS) { settingsSheet() })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // bottom bar
        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, Color.argb(225, 0, 0, 0)))
        pageTv = TextView(this)
        pageTv.setTextColor(Color.WHITE)
        pageTv.textSize = 13f
        pageTv.gravity = Gravity.CENTER
        pageTv.setPadding(dp(20), dp(22), dp(20), dp(2))
        pageTv.setOnClickListener { gotoDialog() }
        bottom.addView(pageTv, LinearLayout.LayoutParams(-2, -2).also { it.gravity = Gravity.CENTER_HORIZONTAL })
        seek = SeekBar(this)
        seek.max = maxOf(doc!!.count - 1, 1)
        seek.progressTintList = ColorStateList.valueOf(Color.rgb(232, 184, 75))
        seek.thumbTintList = ColorStateList.valueOf(Color.rgb(232, 184, 75))
        seek.setPadding(dp(24), dp(6), dp(24), dp(14))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                if (user) {
                    pageTv.text = getString(R.string.page_of, p + 1, doc!!.count)
                    showThumb(p)
                }
            }

            override fun onStartTrackingTouch(s: SeekBar) {
                tracking = true
                h.removeCallbacks(hide)
                preview.visibility = View.VISIBLE
                showThumb(s.progress)
            }

            override fun onStopTrackingTouch(s: SeekBar) {
                tracking = false
                preview.visibility = View.GONE
                flip.goTo(s.progress)
                scheduleHide()
            }
        })
        bottom.addView(seek, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // page preview while scrubbing
        preview = LinearLayout(this)
        preview.orientation = LinearLayout.VERTICAL
        preview.gravity = Gravity.CENTER_HORIZONTAL
        preview.background = kit.round(Color.argb(235, 28, 30, 35), 14)
        preview.setPadding(dp(8), dp(8), dp(8), dp(6))
        previewImg = ImageView(this)
        previewImg.scaleType = ImageView.ScaleType.FIT_CENTER
        preview.addView(previewImg, LinearLayout.LayoutParams(dp(110), (dp(110) / doc!!.aspect).toInt().coerceAtMost(dp(190))))
        previewTv = TextView(this)
        previewTv.setTextColor(Color.WHITE)
        previewTv.textSize = 12f
        previewTv.setPadding(0, dp(4), 0, 0)
        preview.addView(previewTv)
        preview.visibility = View.GONE
        root.addView(preview, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(120) })

        root.setOnApplyWindowInsetsListener { _, ins ->
            val i = Ui.insets(ins)
            inset = i
            top.setPadding(i[0], i[1] + dp(2), i[2], dp(16))
            bottom.setPadding(i[0], 0, i[2], i[3])
            ins
        }
        setContentView(root)
        flip.onPage = { p -> pageChanged(p, true) }
        flip.onCenterTap = { showBars(!bars) }
        applySettings()
        flip.open(doc!!, book.last, book.rtl)
        applyDir()
        pageChanged(flip.cur, false)
        if (intent.getBooleanExtra("intro", false)) runIntro(root) else scheduleHide()
    }

    /** The cover you just pulled off the shelf swings open to reveal your page. */
    private fun runIntro(root: FrameLayout) {
        bars = false
        top.visibility = View.INVISIBLE
        bottom.visibility = View.INVISIBLE
        top.alpha = 0f
        bottom.alpha = 0f
        miniTv.alpha = 0f
        flip.visibility = View.INVISIBLE
        flip.post {
            val r = flip.pageRect()
            val iv = ImageView(this)
            iv.scaleType = ImageView.ScaleType.FIT_XY
            try {
                iv.setImageBitmap(BitmapFactory.decodeFile(Lib.cover(this, book.id).path))
            } catch (e: Exception) {
            }
            val lp = FrameLayout.LayoutParams(r.width().toInt(), r.height().toInt(), Gravity.TOP or Gravity.LEFT)
            lp.leftMargin = r.left.toInt()
            lp.topMargin = r.top.toInt()
            root.addView(iv, lp)
            flip.visibility = View.VISIBLE
            iv.pivotX = if (book.rtl) r.width() else 0f
            iv.pivotY = r.height() / 2f
            val d = doc
            val w = r.width().toInt()
            val hh = r.height().toInt()
            var started = false
            fun go() {
                if (started) return
                started = true
                Sfx.play(this, Sfx.BOOK_OPEN)
                iv.animate().scaleX(0f).setStartDelay(60).setDuration(720).setInterpolator(AccelerateInterpolator(1.4f))
                    .withEndAction {
                        root.removeView(iv)
                        showBars(true)
                    }.start()
            }
            if (d != null) Thread {
                try {
                    val bm = d.render(0, w, hh)
                    runOnUiThread { if (!started) iv.setImageBitmap(bm); go() }
                } catch (e: Exception) {
                    runOnUiThread { go() }
                }
            }.start() else go()
            iv.postDelayed({ go() }, 450)
        }
    }

    private fun icon(kind: Int, click: () -> Unit): View {
        val v = Ico(this, kind, Color.WHITE)
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        return v
    }

    // ---------- settings ----------

    private fun applySettings() {
        flip.sizeScale = Cfg.int(this, Cfg.SIZE, 100) / 100f
        flip.look = Cfg.int(this, Cfg.LOOK, 0)
        flip.curl = Cfg.bool(this, Cfg.CURL, true)
        flip.speed = Cfg.int(this, Cfg.SPEED, 1)
        flip.tapNav = Cfg.bool(this, Cfg.TAP, true)
        val br = Cfg.int(this, Cfg.BRIGHT, -1)
        val lp = window.attributes
        lp.screenBrightness = if (br < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else br / 100f
        window.attributes = lp
        if (Cfg.bool(this, Cfg.KEEP, true)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = when (Cfg.int(this, Cfg.ORIENT, 0)) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun applyDir() {
        seek.rotation = if (book.rtl) 180f else 0f
        line.rtl = book.rtl
        updateLine()
    }

    private fun settingsSheet() {
        h.removeCallbacks(hide)
        val d = kit.sheet(0.62f, false) { box, dlg ->
            box.addView(kit.text(getString(R.string.r_settings), 21f, kit.ink, true, true))
            box.addView(kit.text(getString(R.string.zoom_hint), 12.5f, kit.sub).also { it.setPadding(0, dp(4), 0, 0) })

            box.addView(kit.section(getString(R.string.r_size)))
            box.addView(kit.slider(getString(R.string.r_size), 60, 100, Cfg.int(this, Cfg.SIZE, 100), { "$it%" }) {
                Cfg.put(this, Cfg.SIZE, it)
                flip.sizeScale = it / 100f
            })

            box.addView(kit.section(getString(R.string.r_color)))
            box.addView(kit.swatches(
                listOf(Color.rgb(246, 240, 228), Color.rgb(250, 236, 204), Color.rgb(28, 28, 32), Color.rgb(48, 30, 14)),
                listOf(getString(R.string.c_orig), getString(R.string.c_warm), getString(R.string.c_dark), getString(R.string.c_night)),
                Cfg.int(this, Cfg.LOOK, 0)
            ) {
                Cfg.put(this, Cfg.LOOK, it)
                flip.look = it
            })

            box.addView(kit.section(getString(R.string.r_bright)))
            val cur = Cfg.int(this, Cfg.BRIGHT, -1)
            val sl = kit.slider(getString(R.string.r_bright), 5, 100, if (cur < 0) 60 else cur, { "$it%" }) {
                Cfg.put(this, Cfg.BRIGHT, it)
                applySettings()
            }
            box.addView(sl)
            box.addView(kit.switchRow(getString(R.string.r_bright_sys), cur < 0) {
                Cfg.put(this, Cfg.BRIGHT, if (it) -1 else 60)
                applySettings()
            })

            box.addView(kit.section(getString(R.string.r_anim)))
            box.addView(kit.seg(listOf(getString(R.string.a_curl), getString(R.string.a_quick)), if (Cfg.bool(this, Cfg.CURL, true)) 0 else 1) {
                Cfg.put(this, Cfg.CURL, it == 0)
                flip.curl = it == 0
            })
            box.addView(kit.text(getString(R.string.r_speed), 13f, kit.sub).also { it.setPadding(0, dp(14), 0, dp(6)) })
            box.addView(kit.seg(listOf(getString(R.string.s_fast), getString(R.string.s_norm), getString(R.string.s_slow)), Cfg.int(this, Cfg.SPEED, 1)) {
                Cfg.put(this, Cfg.SPEED, it)
                flip.speed = it
            })

            box.addView(kit.section(getString(R.string.r_dir)))
            box.addView(kit.seg(listOf(getString(R.string.dir_ltr), getString(R.string.dir_rtl)), if (book.rtl) 1 else 0) {
                book.rtl = it == 1
                Lib.update(this, book.id) { b -> b.rtl = book.rtl }
                flip.rtl = book.rtl
                applyDir()
            })

            box.addView(kit.section(getString(R.string.r_orient)))
            box.addView(kit.seg(listOf(getString(R.string.o_auto), getString(R.string.o_port), getString(R.string.o_land)), Cfg.int(this, Cfg.ORIENT, 0)) {
                Cfg.put(this, Cfg.ORIENT, it)
                applySettings()
            })

            box.addView(kit.section(getString(R.string.settings)))
            box.addView(kit.switchRow(getString(R.string.r_tap), Cfg.bool(this, Cfg.TAP, true)) {
                Cfg.put(this, Cfg.TAP, it)
                flip.tapNav = it
            })
            box.addView(kit.switchRow(getString(R.string.sounds), Cfg.bool(this, Cfg.SOUND, true)) { Cfg.put(this, Cfg.SOUND, it) })
            box.addView(kit.switchRow(getString(R.string.r_vol), Cfg.bool(this, Cfg.VOL, true)) { Cfg.put(this, Cfg.VOL, it) })
            box.addView(kit.switchRow(getString(R.string.r_keep), Cfg.bool(this, Cfg.KEEP, true)) {
                Cfg.put(this, Cfg.KEEP, it)
                applySettings()
            })
            val reset = kit.text(getString(R.string.r_reset), 14f, kit.accent, true)
            reset.gravity = Gravity.CENTER
            reset.setPadding(0, dp(14), 0, dp(14))
            reset.background = kit.round(kit.panel2, 12)
            reset.setOnClickListener {
                Cfg.resetReader(this)
                applySettings()
                dlg.dismiss()
            }
            box.addView(reset, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(20) })
        }
        d.setOnDismissListener { immersive(); scheduleHide() }
    }

    // ---------- bookmarks / go to ----------

    private fun toggleMark() {
        val p = flip.cur
        if (book.marks.contains(p)) {
            book.marks.remove(p as Any)
            Sfx.play(this, Sfx.MARK_OFF)
            Toast.makeText(this, R.string.bm_removed, Toast.LENGTH_SHORT).show()
        } else {
            book.marks.add(p)
            book.marks.sort()
            Sfx.play(this, Sfx.MARK_ON)
            Toast.makeText(this, R.string.bm_added, Toast.LENGTH_SHORT).show()
        }
        Lib.update(this, book.id) { it.marks = ArrayList(book.marks) }
        updateMarkIcon()
        scheduleHide()
    }

    private fun updateMarkIcon() {
        val on = book.marks.contains(flip.cur)
        bmIco.filled = on
        bmIco.color = if (on) Color.rgb(232, 184, 75) else Color.WHITE
        bmIco.invalidate()
    }

    private fun marksDialog() {
        if (book.marks.isEmpty()) {
            Toast.makeText(this, R.string.bm_none, Toast.LENGTH_LONG).show()
            return
        }
        val items = book.marks.map { getString(R.string.bm_page, it + 1) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.bookmarks)
            .setItems(items) { _, w -> flip.goTo(book.marks[w]) }
            .setNeutralButton(R.string.bm_clear) { _, _ ->
                book.marks.clear()
                Lib.update(this, book.id) { it.marks = ArrayList() }
                updateMarkIcon()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun gotoDialog() {
        val n = doc!!.count
        val f = EditText(this)
        f.inputType = InputType.TYPE_CLASS_NUMBER
        f.hint = getString(R.string.goto_hint, n)
        f.setSingleLine()
        val wrap = FrameLayout(this)
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(f, FrameLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.goto_title)
            .setView(wrap)
            .setPositiveButton(R.string.go) { _, _ ->
                val v = f.text.toString().toIntOrNull()
                if (v != null) flip.goTo(v - 1)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---------- UI state ----------

    private fun showThumb(p: Int) {
        previewTv.text = getString(R.string.page_of, p + 1, doc!!.count)
        val seq = ++thumbSeq
        val d = doc ?: return
        try {
            thumbExec.execute {
                if (seq != thumbSeq) return@execute
                try {
                    val bm: Bitmap = d.render(p, dp(110), (dp(110) / d.aspect).toInt().coerceAtMost(dp(190)))
                    runOnUiThread { if (seq == thumbSeq) previewImg.setImageBitmap(bm) }
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun updateLine() {
        line.frac = (flip.cur + 1f) / doc!!.count
    }

    private fun pageChanged(p: Int, save: Boolean) {
        if (!tracking) {
            seek.progress = p
            pageTv.text = getString(R.string.page_of, p + 1, doc!!.count)
        }
        miniTv.text = getString(R.string.page_of, p + 1, doc!!.count)
        updateLine()
        updateMarkIcon()
        if (save) Lib.update(this, book.id) { it.last = p; it.opened = System.currentTimeMillis() }
    }

    private fun showBars(on: Boolean) {
        bars = on
        h.removeCallbacks(hide)
        val v = if (on) 1f else 0f
        top.animate().alpha(v).setDuration(200).start()
        bottom.animate().alpha(v).setDuration(200).start()
        miniTv.animate().alpha(if (on) 0f else 1f).setDuration(200).start()
        top.visibility = if (on) View.VISIBLE else View.INVISIBLE
        bottom.visibility = if (on) View.VISIBLE else View.INVISIBLE
        if (on) scheduleHide()
    }

    private fun scheduleHide() {
        h.removeCallbacks(hide)
        if (bars) h.postDelayed(hide, 4000)
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (f) immersive()
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        if (::flip.isInitialized && Cfg.bool(this, Cfg.VOL, true)) {
            if (k == KeyEvent.KEYCODE_VOLUME_DOWN) { flip.next(); return true }
            if (k == KeyEvent.KEYCODE_VOLUME_UP) { flip.prev(); return true }
        }
        return super.onKeyDown(k, e)
    }

    override fun onKeyUp(k: Int, e: KeyEvent): Boolean {
        if (Cfg.bool(this, Cfg.VOL, true) && (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP)) return true
        return super.onKeyUp(k, e)
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) Sfx.play(this, Sfx.BOOK_CLOSE)
        if (::flip.isInitialized) Lib.update(this, book.id) { it.last = flip.cur; it.opened = System.currentTimeMillis() }
    }

    override fun onDestroy() {
        h.removeCallbacks(hide)
        thumbExec.shutdownNow()
        if (::flip.isInitialized) flip.release()
        doc?.close()
        super.onDestroy()
    }
}
