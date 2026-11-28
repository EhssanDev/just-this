package dev.ehssan.libro

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.content.res.ColorStateList
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class ReaderActivity : Activity() {
    override fun attachBaseContext(b: android.content.Context) {
        super.attachBaseContext(Lang.wrap(b))
    }

    private var doc: PdfDoc? = null
    private lateinit var flip: FlipView
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var pageTv: TextView
    private lateinit var seek: SeekBar
    private lateinit var book: Book
    private var bars = true
    private var tracking = false
    private val h = Handler(Looper.getMainLooper())
    private val hide = Runnable { showBars(false) }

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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.rgb(17, 13, 10))
        flip = FlipView(this)
        root.addView(flip, FrameLayout.LayoutParams(-1, -1))

        top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(210, 0, 0, 0), Color.TRANSPARENT))
        val back = TextView(this)
        back.text = "‹"
        back.setTextColor(Color.WHITE)
        back.textSize = 34f
        back.setPadding(dp(14), 0, dp(14), dp(4))
        back.setOnClickListener { finish() }
        top.addView(back)
        val title = TextView(this)
        title.text = book.title
        title.setTextColor(Color.WHITE)
        title.textSize = 16f
        title.setSingleLine()
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.typeface = Typeface.create("serif", Typeface.BOLD)
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val dirBtn = TextView(this)
        dirBtn.text = "⇄"
        dirBtn.setTextColor(Color.WHITE)
        dirBtn.textSize = 24f
        dirBtn.setPadding(dp(16), dp(4), dp(16), dp(4))
        dirBtn.setOnClickListener { toggleDir() }
        top.addView(dirBtn)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, Color.argb(210, 0, 0, 0)))
        pageTv = TextView(this)
        pageTv.setTextColor(Color.WHITE)
        pageTv.textSize = 13f
        pageTv.gravity = Gravity.CENTER
        pageTv.setPadding(0, dp(18), 0, 0)
        bottom.addView(pageTv, LinearLayout.LayoutParams(-1, -2))
        seek = SeekBar(this)
        seek.max = maxOf(doc!!.count - 1, 1)
        seek.progressTintList = ColorStateList.valueOf(Color.rgb(232, 184, 75))
        seek.thumbTintList = ColorStateList.valueOf(Color.rgb(232, 184, 75))
        seek.setPadding(dp(24), dp(6), dp(24), dp(14))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                if (user) pageTv.text = getString(R.string.page_of, p + 1, doc!!.count)
            }

            override fun onStartTrackingTouch(s: SeekBar) {
                tracking = true
                h.removeCallbacks(hide)
            }

            override fun onStopTrackingTouch(s: SeekBar) {
                tracking = false
                flip.goTo(s.progress)
                scheduleHide()
            }
        })
        bottom.addView(seek, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        root.setOnApplyWindowInsetsListener { _, ins ->
            val i = Ui.insets(ins)
            top.setPadding(i[0], i[1] + dp(6), i[2], dp(14))
            bottom.setPadding(i[0], 0, i[2], i[3])
            ins
        }
        setContentView(root)
        applyDir()
        flip.onPage = { p -> pageChanged(p, true) }
        flip.onCenterTap = { showBars(!bars) }
        flip.open(doc!!, book.last, book.rtl)
        pageChanged(flip.cur, false)
        scheduleHide()
    }

    private fun applyDir() {
        seek.rotation = if (book.rtl) 180f else 0f
    }

    private fun toggleDir() {
        book.rtl = !book.rtl
        Lib.update(this, book.id) { it.rtl = book.rtl }
        flip.rtl = book.rtl
        applyDir()
        Toast.makeText(this, getString(R.string.dir_set, getString(if (book.rtl) R.string.dir_rtl else R.string.dir_ltr)), Toast.LENGTH_SHORT).show()
        scheduleHide()
    }

    private fun pageChanged(p: Int, save: Boolean) {
        if (!tracking) {
            seek.progress = p
            pageTv.text = getString(R.string.page_of, p + 1, doc!!.count)
        }
        if (save) Lib.update(this, book.id) { it.last = p; it.opened = System.currentTimeMillis() }
    }

    private fun showBars(on: Boolean) {
        bars = on
        h.removeCallbacks(hide)
        val v = if (on) 1f else 0f
        top.animate().alpha(v).setDuration(200).start()
        bottom.animate().alpha(v).setDuration(200).start()
        top.isEnabled = on
        seek.isEnabled = on
        if (on) scheduleHide()
    }

    private fun scheduleHide() {
        h.removeCallbacks(hide)
        h.postDelayed(hide, 3500)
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

    override fun onPause() {
        super.onPause()
        if (::flip.isInitialized) Lib.update(this, book.id) { it.last = flip.cur; it.opened = System.currentTimeMillis() }
    }

    override fun onDestroy() {
        h.removeCallbacks(hide)
        if (::flip.isInitialized) flip.release()
        doc?.close()
        super.onDestroy()
    }
}
