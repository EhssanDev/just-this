package dev.ehssan.libro

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

fun Context.dpf(v: Float) = v * resources.displayMetrics.density
fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

object Ui {
    /** left, top, right, bottom insets (system bars + display cutout). */
    @Suppress("DEPRECATION")
    fun insets(i: WindowInsets): IntArray =
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val x = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            intArrayOf(x.left, x.top, x.right, x.bottom)
        } else intArrayOf(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
}

object Lang {
    /** Applies the language chosen inside the app (empty = follow the phone). */
    fun wrap(c: Context): Context {
        val code = c.getSharedPreferences("lib", Context.MODE_PRIVATE).getString("lang", "") ?: ""
        if (code.isEmpty()) return c
        val loc = Locale(code)
        Locale.setDefault(loc)
        val cfg = Configuration(c.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return c.createConfigurationContext(cfg)
    }

    fun get(c: Context) = c.getSharedPreferences("lib", Context.MODE_PRIVATE).getString("lang", "") ?: ""
    fun set(c: Context, code: String) = c.getSharedPreferences("lib", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
}

/** Small persisted settings (reader + shelf). */
object Cfg {
    private fun p(c: Context) = c.getSharedPreferences("lib", Context.MODE_PRIVATE)
    fun int(c: Context, k: String, d: Int) = p(c).getInt(k, d)
    fun bool(c: Context, k: String, d: Boolean) = p(c).getBoolean(k, d)
    fun put(c: Context, k: String, v: Int) = p(c).edit().putInt(k, v).apply()
    fun put(c: Context, k: String, v: Boolean) = p(c).edit().putBoolean(k, v).apply()

    const val SIZE = "r_size"       // 60..100 (% of the available area)
    const val LOOK = "r_look"       // 0 original, 1 warm, 2 dark, 3 night
    const val BRIGHT = "r_bright"   // -1 = system, else 5..100
    const val SPEED = "r_speed"     // 0 fast, 1 normal, 2 slow
    const val CURL = "r_curl"
    const val ORIENT = "r_orient"   // 0 auto, 1 portrait, 2 landscape
    const val VOL = "r_vol"
    const val KEEP = "r_keep"
    const val TAP = "r_tap"
    const val SHELF = "s_theme"     // 0 wood, 1 midnight, 2 light
    const val SORT = "s_sort"
    const val RATE = "l_rate"       // speech rate x100
    const val VOICE = "l_voice"     // 0 auto, 1 ar, 2 en, 3 de
    const val NEURAL = "l_neural"
    const val VIEW = "s_view"       // 0 spines on a bookcase, 1 covers

    fun resetReader(c: Context) = p(c).edit().remove(SIZE).remove(LOOK).remove(BRIGHT).remove(SPEED).remove(CURL)
        .remove(ORIENT).remove(VOL).remove(KEEP).remove(TAP).apply()
}

/** Line icons drawn in code (24x24 grid), so no image assets are needed. */
class Ico(c: Context, var kind: Int, var color: Int = Color.WHITE, var filled: Boolean = false) : View(c) {
    companion object {
        const val BACK = 0; const val PLUS = 1; const val SEARCH = 2; const val SORT = 3; const val SLIDERS = 4
        const val BOOKMARK = 5; const val GEAR = 6; const val CLOSE = 7; const val LIST = 8
        const val HEADPHONES = 9; const val PLAY = 10; const val PAUSE = 11; const val PREV = 12; const val NEXT = 13
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f
    }

    override fun onDraw(cv: Canvas) {
        val s = min(width, height) * 0.5f / 24f
        cv.save()
        cv.translate((width - 24 * s) / 2f, (height - 24 * s) / 2f)
        cv.scale(s, s)
        p.color = color
        p.style = Paint.Style.STROKE
        when (kind) {
            BACK -> {
                val q = Path(); q.moveTo(15f, 5f); q.lineTo(8f, 12f); q.lineTo(15f, 19f); cv.drawPath(q, p)
            }
            PLUS -> { cv.drawLine(12f, 5f, 12f, 19f, p); cv.drawLine(5f, 12f, 19f, 12f, p) }
            SEARCH -> { cv.drawCircle(11f, 11f, 6f, p); cv.drawLine(15.5f, 15.5f, 20f, 20f, p) }
            SORT -> { cv.drawLine(4f, 7f, 20f, 7f, p); cv.drawLine(4f, 12f, 15f, 12f, p); cv.drawLine(4f, 17f, 10f, 17f, p) }
            SLIDERS -> {
                cv.drawLine(4f, 8f, 20f, 8f, p); cv.drawLine(4f, 16f, 20f, 16f, p)
                p.style = Paint.Style.FILL; cv.drawCircle(9f, 8f, 2.6f, p); cv.drawCircle(15f, 16f, 2.6f, p)
            }
            BOOKMARK -> {
                val q = Path(); q.moveTo(7f, 4f); q.lineTo(17f, 4f); q.lineTo(17f, 20f); q.lineTo(12f, 16f); q.lineTo(7f, 20f); q.close()
                if (filled) p.style = Paint.Style.FILL_AND_STROKE
                cv.drawPath(q, p)
            }
            GEAR -> {
                cv.drawCircle(12f, 12f, 3f, p); cv.drawCircle(12f, 12f, 7f, p)
                for (i in 0 until 8) {
                    val a = Math.PI / 4 * i
                    cv.drawLine(12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(), 12f + 10f * cos(a).toFloat(), 12f + 10f * sin(a).toFloat(), p)
                }
            }
            HEADPHONES -> {
                cv.drawArc(android.graphics.RectF(5f, 4f, 19f, 18f), 180f, 180f, false, p)
                cv.drawLine(5f, 11f, 5f, 15f, p); cv.drawLine(19f, 11f, 19f, 15f, p)
                p.style = Paint.Style.FILL
                cv.drawRoundRect(android.graphics.RectF(3.5f, 13f, 7.5f, 20f), 1.6f, 1.6f, p)
                cv.drawRoundRect(android.graphics.RectF(16.5f, 13f, 20.5f, 20f), 1.6f, 1.6f, p)
            }
            PLAY -> {
                p.style = Paint.Style.FILL
                val q = Path(); q.moveTo(8f, 5f); q.lineTo(19f, 12f); q.lineTo(8f, 19f); q.close(); cv.drawPath(q, p)
            }
            PAUSE -> {
                p.style = Paint.Style.FILL
                cv.drawRect(7f, 5f, 10.5f, 19f, p); cv.drawRect(13.5f, 5f, 17f, 19f, p)
            }
            PREV -> {
                p.style = Paint.Style.FILL
                cv.drawRect(5f, 5f, 7.5f, 19f, p)
                val q = Path(); q.moveTo(19f, 5f); q.lineTo(9f, 12f); q.lineTo(19f, 19f); q.close(); cv.drawPath(q, p)
            }
            NEXT -> {
                p.style = Paint.Style.FILL
                cv.drawRect(16.5f, 5f, 19f, 19f, p)
                val q = Path(); q.moveTo(5f, 5f); q.lineTo(15f, 12f); q.lineTo(5f, 19f); q.close(); cv.drawPath(q, p)
            }
            CLOSE -> { cv.drawLine(6f, 6f, 18f, 18f, p); cv.drawLine(18f, 6f, 6f, 18f, p) }
            LIST -> {
                for (y in intArrayOf(7, 12, 17)) cv.drawLine(9f, y.toFloat(), 20f, y.toFloat(), p)
                p.style = Paint.Style.FILL
                for (y in intArrayOf(7, 12, 17)) cv.drawCircle(5f, y.toFloat(), 1.4f, p)
            }
        }
        cv.restore()
    }
}

/** Thin reading-progress line along the bottom edge. */
class ProgressLine(c: Context) : View(c) {
    var frac = 0f
        set(v) { field = v; invalidate() }
    var rtl = false
    private val p = Paint().apply { color = Color.rgb(232, 184, 75) }
    override fun onDraw(cv: Canvas) {
        val w = width * frac
        if (rtl) cv.drawRect(width - w, 0f, width.toFloat(), height.toFloat(), p) else cv.drawRect(0f, 0f, w, height.toFloat(), p)
    }
}

/** Dark UI building blocks shared by the bottom sheets. */
class Kit(private val a: Activity) {
    val ink = Color.rgb(240, 236, 228)
    val sub = Color.rgb(160, 158, 156)
    val accent = Color.rgb(232, 184, 75)
    val panel = Color.rgb(28, 30, 35)
    val panel2 = Color.rgb(42, 45, 52)
    val hair = Color.rgb(60, 64, 72)

    fun round(c: Int, r: Int, stroke: Int = 0, sc: Int = 0) = GradientDrawable().also {
        it.setColor(c)
        it.cornerRadius = a.dp(r).toFloat()
        if (stroke > 0) it.setStroke(a.dp(stroke), sc)
    }

    fun text(t: String, sp: Float, color: Int = ink, bold: Boolean = false, serif: Boolean = false) = TextView(a).also {
        it.text = t
        it.textSize = sp
        it.setTextColor(color)
        it.typeface = Typeface.create(if (serif) "serif" else "sans-serif-medium", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    fun section(t: String) = text(t.uppercase(), 11f, accent, true).also {
        it.letterSpacing = 0.14f
        it.setPadding(0, a.dp(20), 0, a.dp(8))
    }

    fun slider(title: String, min: Int, max: Int, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit): View {
        val l = LinearLayout(a)
        l.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(a)
        row.addView(text(title, 14f), LinearLayout.LayoutParams(0, -2, 1f))
        val v = text(fmt(value), 14f, sub)
        row.addView(v)
        l.addView(row)
        val sb = SeekBar(a)
        sb.max = max - min
        sb.progress = value - min
        sb.progressTintList = ColorStateList.valueOf(accent)
        sb.thumbTintList = ColorStateList.valueOf(accent)
        sb.setPadding(a.dp(4), a.dp(10), a.dp(4), a.dp(4))
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                v.text = fmt(p + min)
                if (user) onChange(p + min)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        l.addView(sb, LinearLayout.LayoutParams(-1, -2))
        return l
    }

    fun seg(options: List<String>, sel: Int, onSel: (Int) -> Unit): View {
        val l = LinearLayout(a)
        l.background = round(panel2, 12)
        l.setPadding(a.dp(3), a.dp(3), a.dp(3), a.dp(3))
        val items = ArrayList<TextView>()
        fun paint(s: Int) = items.forEachIndexed { i, t ->
            t.setTextColor(if (i == s) Color.rgb(40, 28, 14) else ink)
            t.background = if (i == s) round(accent, 10) else null
        }
        options.forEachIndexed { i, o ->
            val t = text(o, 13f)
            t.gravity = Gravity.CENTER
            t.setPadding(a.dp(4), a.dp(10), a.dp(4), a.dp(10))
            t.setOnClickListener { paint(i); onSel(i) }
            items.add(t)
            l.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        paint(sel)
        return l
    }

    fun switchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        val r = LinearLayout(a)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, a.dp(8), 0, a.dp(8))
        r.addView(text(title, 14f), LinearLayout.LayoutParams(0, -2, 1f))
        val s = Switch(a)
        s.isChecked = on
        val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        s.thumbTintList = ColorStateList(st, intArrayOf(accent, Color.rgb(170, 170, 175)))
        s.trackTintList = ColorStateList(st, intArrayOf(Color.argb(120, 232, 184, 75), hair))
        s.setOnCheckedChangeListener { _, v -> onChange(v) }
        r.addView(s)
        r.setOnClickListener { s.toggle() }
        return r
    }

    /** Round colour chips with a label under each. */
    fun swatches(colors: List<Int>, names: List<String>, sel: Int, onSel: (Int) -> Unit): View {
        val l = LinearLayout(a)
        val dots = ArrayList<View>()
        fun paint(s: Int) = dots.forEachIndexed { i, d -> d.background = round(colors[i], 14, if (i == s) 3 else 1, if (i == s) accent else hair) }
        colors.forEachIndexed { i, _ ->
            val c = LinearLayout(a)
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER_HORIZONTAL
            val d = View(a)
            dots.add(d)
            c.addView(d, LinearLayout.LayoutParams(-1, a.dp(52)).also { it.marginStart = a.dp(4); it.marginEnd = a.dp(4) })
            c.addView(text(names[i], 12f, sub).also { it.setPadding(0, a.dp(6), 0, 0); it.gravity = Gravity.CENTER })
            c.setOnClickListener { paint(i); onSel(i) }
            l.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        paint(sel)
        return l
    }

    /** Rounded bottom sheet. [frac] > 0 gives it a fixed share of the screen height (content scrolls). */
    fun sheet(frac: Float, dim: Boolean, build: (LinearLayout, Dialog) -> Unit): Dialog {
        val d = Dialog(a, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val sc = ScrollView(a)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(a.dp(22), a.dp(12), a.dp(22), a.dp(30))
        val bgd = GradientDrawable()
        bgd.setColor(panel)
        val r = a.dp(26).toFloat()
        bgd.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        sc.background = bgd
        sc.isVerticalScrollBarEnabled = false
        sc.addView(box)
        val handle = View(a)
        handle.background = round(hair, 3)
        box.addView(handle, LinearLayout.LayoutParams(a.dp(40), a.dp(5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = a.dp(12) })
        build(box, d)
        d.setContentView(sc)
        d.window?.let { w ->
            val dm = a.resources.displayMetrics
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(min(dm.widthPixels, a.dp(560)), if (frac > 0) (dm.heightPixels * frac).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            if (!dim) w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        d.show()
        return d
    }
}
