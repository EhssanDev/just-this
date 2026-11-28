package dev.ehssan.libro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * A wooden bookcase seen from the front. Books stand on the boards showing their spines (thickness follows the
 * page count, colour comes from the cover). Tap a book to pull it out, long-press for its menu.
 */
class ShelfView(c: Context) : View(c) {
    private class Placed(val b: Book, val color: Int, val x: Float, val w: Float, val h: Float, val row: Int, val bottom: Float) {
        fun rect() = RectF(x, bottom - h, x + w, bottom)
    }

    var th: ShelfTheme = ShelfTheme.of(0)
        set(v) {
            field = v
            tile?.recycle()
            tile = null
            invalidate()
        }
    var onTap: (Book, RectF) -> Unit = { _, _ -> }
    var onLong: (Book) -> Unit = {}
    var hiddenId: String? = null
        set(v) {
            field = v
            invalidate()
        }
    var match: Set<String>? = null
        set(v) {
            field = v
            invalidate()
        }
    var minH = 0
    var covers = false
        set(x) { field = x; tile?.recycle(); tile = null; requestLayout(); invalidate() }
    var coverOf: (Book) -> Bitmap? = { null }

    private val d = c.resources.displayMetrics.density
    private fun px(v: Float) = v * d

    private var books: List<Book> = emptyList()
    private var colors: Map<String, Int> = emptyMap()
    private val placed = ArrayList<Placed>()
    private var rowsTotal = 1
    private var compH = 0f
    private var frontH = 0f
    private var depth = 0f
    private var frameW = 0f
    private var tile: Bitmap? = null
    private var pressedId: String? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("serif", Typeface.BOLD) }

    fun setBooks(l: List<Book>, colorOf: (Book) -> Int) {
        books = l
        colors = l.associate { it.id to colorOf(it) }
        requestLayout()
        invalidate()
    }

    private fun dark(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))

    private fun compute(w: Int) {
        val f = (w / d / 380f).coerceIn(0.95f, 1.5f)
        depth = px(17f)
        frameW = px(13f)
        val innerL = frameW + px(3f)
        val innerR = w - frameW - px(3f)
        placed.clear()
        var row = 0
        if (covers) {
            frontH = px(36f)
            val wdp = w / d
            val cols = if (wdp >= 900) 6 else if (wdp >= 700) 5 else if (wdp >= 480) 4 else 3
            val gap = px(12f)
            val space = innerR - innerL - px(14f)
            val cw = (space - (cols - 1) * gap) / cols
            val ch = cw * 1.45f
            compH = ch + px(34f) + frontH + depth * 0.4f
            for ((i, b) in books.withIndex()) {
                row = i / cols
                val k = i % cols
                placed.add(Placed(b, colors[b.id] ?: Color.GRAY, innerL + px(7f) + k * (cw + gap), cw, ch, row, (row + 1) * compH - frontH - depth * 0.4f))
            }
        } else {
            frontH = px(15f)
            compH = px(206f) * f
            val topGap = px(30f) * f
            val bookMaxH = compH - frontH - depth * 0.4f - topGap
            var x = innerL
            for (b in books) {
                val bw = px(20f + min(b.pages, 600) * 0.06f) * f
                val r = ((b.id.hashCode() and 0x7fffffff) % 100) / 100f
                val bh = bookMaxH * (0.80f + 0.20f * r)
                if (x + bw > innerR && x > innerL) {
                    row++
                    x = innerL
                }
                placed.add(Placed(b, colors[b.id] ?: Color.GRAY, x, bw, bh, row, (row + 1) * compH - frontH - depth * 0.4f))
                x += bw + px(1.2f)
            }
        }
        val used = if (books.isEmpty()) 0 else row + 1
        rowsTotal = max(max(used, ceil(minH / compH).toInt()), 1)
    }

    override fun onMeasure(ws: Int, hs: Int) {
        var w = MeasureSpec.getSize(ws)
        if (w == 0) w = resources.displayMetrics.widthPixels
        compute(w)
        setMeasuredDimension(w, max((rowsTotal * compH + px(6f)).toInt(), minH))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        tile?.recycle()
        tile = null
    }

    private fun makeTile(w: Int, h: Int): Bitmap {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bm)
        val rnd = java.util.Random(11)
        val back = dark(th.plank[2], 0.72f)
        val pw = px(44f).toInt()
        var x = 0
        val q = Paint()
        while (x < w) {
            q.color = dark(back, 0.84f + rnd.nextFloat() * 0.26f)
            cv.drawRect(x.toFloat(), 0f, (x + pw).toFloat(), h.toFloat(), q)
            for (i in 0 until 10) {
                val gx = (x + rnd.nextInt(pw)).toFloat()
                q.color = if (rnd.nextBoolean()) Color.argb(24, 0, 0, 0) else Color.argb(14, 255, 255, 255)
                q.strokeWidth = 1f + rnd.nextInt(2)
                cv.drawLine(gx, 0f, gx + rnd.nextInt(5) - 2, h.toFloat(), q)
            }
            q.color = Color.argb(95, 0, 0, 0)
            cv.drawRect(x.toFloat(), 0f, x + px(1.5f), h.toFloat(), q)
            q.color = Color.argb(26, 255, 255, 255)
            cv.drawRect(x + px(1.5f), 0f, x + px(2.5f), h.toFloat(), q)
            x += pw
        }
        return bm
    }

    override fun onDraw(c: Canvas) {
        val clip = c.clipBounds
        c.drawColor(dark(th.plank[3], 0.8f))
        val inW = width - 2 * frameW
        var t = tile
        if (t == null) {
            t = makeTile(inW.toInt().coerceAtLeast(1), compH.toInt().coerceAtLeast(1))
            tile = t
        }
        for (i in 0 until rowsTotal) {
            val top = i * compH
            if (top + compH < clip.top || top > clip.bottom) continue
            val bot = top + compH
            p.shader = null
            c.drawBitmap(t, frameW, top, null)
            // depth shading inside the compartment
            p.shader = LinearGradient(0f, top, 0f, top + px(52f), Color.argb(if (covers) 90 else 170, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(frameW, top, width - frameW, top + px(52f), p)
            p.shader = LinearGradient(frameW, 0f, frameW + px(26f), 0f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(frameW, top, frameW + px(26f), bot, p)
            p.shader = LinearGradient(width - frameW, 0f, width - frameW - px(26f), 0f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(width - frameW - px(26f), top, width - frameW, bot, p)
            // board: top surface then front face
            val ys = bot - frontH - depth
            p.shader = LinearGradient(0f, ys, 0f, ys + depth, dark(th.plank[1], 0.5f), th.plank[0], Shader.TileMode.CLAMP)
            c.drawRect(frameW, ys, width - frameW, ys + depth, p)
            p.shader = LinearGradient(0f, bot - frontH, 0f, bot, th.plank[1], th.plank[3], Shader.TileMode.CLAMP)
            c.drawRect(frameW, bot - frontH, width - frameW, bot, p)
            p.shader = null
            p.color = Color.argb(120, 255, 255, 255)
            c.drawRect(frameW, bot - frontH, width - frameW, bot - frontH + px(1.2f), p)
            p.color = Color.argb(150, 0, 0, 0)
            c.drawRect(frameW, bot - px(1.5f), width - frameW, bot, p)

            val row = placed.filter { it.row == i }
            for (b in row) if (b.b.id != hiddenId) drawShadow(c, b)
            for (b in row) if (b.b.id != hiddenId) { if (covers) drawCover(c, b) else drawBook(c, b) }
            if (covers) for (b in row) if (b.b.id != hiddenId) drawLabel(c, b, bot)
        }
        // frame sides
        p.shader = LinearGradient(0f, 0f, frameW, 0f, intArrayOf(dark(th.plank[2], 0.7f), th.plank[1], dark(th.plank[3], 0.9f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, frameW, height.toFloat(), p)
        p.shader = LinearGradient(width - frameW, 0f, width.toFloat(), 0f, intArrayOf(dark(th.plank[3], 0.9f), th.plank[1], dark(th.plank[2], 0.7f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(width - frameW, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
    }

    private fun drawShadow(c: Canvas, it: Placed) {
        val x = it.x
        val bt = it.bottom - it.h
        p.color = Color.argb(46, 0, 0, 0)
        c.drawRect(x + px(2f), bt + px(3f), x + it.w + px(9f), it.bottom, p)
        p.color = Color.argb(60, 0, 0, 0)
        c.drawRect(x + px(2f), bt + px(3f), x + it.w + px(5f), it.bottom, p)
        // contact shadow on the board
        p.color = Color.argb(110, 0, 0, 0)
        c.drawOval(RectF(x - px(2f), it.bottom - px(3f), x + it.w + px(9f), it.bottom + px(5f)), p)
    }

    private val clipP = Path()
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    private fun drawLabel(c: Canvas, it: Placed, bot: Float) {
        tp.color = Color.rgb(245, 233, 211)
        tp.textSize = px(11.5f)
        val s = TextUtils.ellipsize(it.b.title, tp, it.w, TextUtils.TruncateAt.END).toString()
        tp.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        c.drawText(s, it.x + (it.w - tp.measureText(s)) / 2f, bot - frontH + px(15f), tp)
        if (it.b.last > 0) {
            val pc = ((it.b.last + 1) * 100f / it.b.pages).toInt().coerceIn(1, 100)
            val t2 = if (pc >= 99) "✓" else "$pc%"
            tp.color = Color.argb(180, 245, 233, 211)
            tp.textSize = px(10f)
            c.drawText(t2, it.x + (it.w - tp.measureText(t2)) / 2f, bot - frontH + px(28f), tp)
        }
        tp.typeface = Typeface.create("serif", Typeface.BOLD)
    }

    private fun drawCover(c: Canvas, it: Placed) {
        val x = it.x
        val w = it.w
        val bt = it.bottom - it.h
        val lift = if (pressedId == it.b.id) px(6f) else 0f
        c.save()
        c.translate(0f, -lift)
        val r = px(2.5f)
        clipP.reset()
        clipP.addRoundRect(RectF(x, bt, x + w, it.bottom), r, r, Path.Direction.CW)
        c.save()
        c.clipPath(clipP)
        val bm = coverOf(it.b)
        p.shader = null
        if (bm != null) {
            val s = max(w / bm.width, it.h / bm.height)
            val sw = bm.width * s
            val sh = bm.height * s
            val l = x + (w - sw) / 2f
            val t = bt + (it.h - sh) / 2f
            c.drawBitmap(bm, null, RectF(l, t, l + sw, t + sh), bp)
        } else {
            p.color = it.color
            c.drawRect(x, bt, x + w, it.bottom, p)
            tp.color = Color.WHITE
            tp.textSize = px(14f)
            val s = TextUtils.ellipsize(it.b.title, tp, w - px(16f), TextUtils.TruncateAt.END).toString()
            c.drawText(s, x + (w - tp.measureText(s)) / 2f, bt + it.h / 2f, tp)
        }
        // spine edge on the binding side (right for right-to-left books)
        val sx0 = if (it.b.rtl) x + w else x
        val sx1 = if (it.b.rtl) x + w - px(14f) else x + px(14f)
        p.shader = LinearGradient(sx0, 0f, sx1, 0f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(x, bt, x + w, it.bottom, p)
        p.shader = LinearGradient(x, bt, x + w, it.bottom, Color.argb(40, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(x, bt, x + w, it.bottom, p)
        p.shader = null
        p.color = Color.argb(70, 255, 255, 255)
        c.drawRect(x, bt, x + w, bt + px(1.2f), p)
        if (it.b.last > 0) {
            p.color = Color.argb(150, 0, 0, 0)
            c.drawRect(x, it.bottom - px(5f), x + w, it.bottom, p)
            p.color = Color.rgb(232, 184, 75)
            c.drawRect(x, it.bottom - px(5f), x + w * (it.b.last + 1f) / it.b.pages, it.bottom, p)
        }
        val m = match
        if (m != null && !m.contains(it.b.id)) {
            p.color = Color.argb(165, 0, 0, 0)
            c.drawRect(x, bt, x + w, it.bottom, p)
        }
        c.restore()
        c.restore()
    }

    private fun drawBook(c: Canvas, it: Placed) {
        val x = it.x
        val w = it.w
        val bt = it.bottom - it.h
        val lift = if (pressedId == it.b.id) px(6f) else 0f
        c.save()
        c.translate(0f, -lift)
        p.shader = null
        p.color = it.color
        c.drawRect(x, bt, x + w, it.bottom, p)
        // rounded-spine light
        p.shader = LinearGradient(
            x, 0f, x + w, 0f,
            intArrayOf(Color.argb(100, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(54, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(95, 0, 0, 0)),
            floatArrayOf(0f, 0.13f, 0.3f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(x, bt, x + w, it.bottom, p)
        p.shader = null
        // gold bands
        p.color = Color.argb(205, 218, 182, 104)
        for (dy in floatArrayOf(10f, 13.5f)) c.drawRect(x + px(1f), bt + px(dy), x + w - px(1f), bt + px(dy + 1.2f), p)
        for (dy in floatArrayOf(14.5f, 11f)) c.drawRect(x + px(1f), it.bottom - px(dy), x + w - px(1f), it.bottom - px(dy - 1.2f), p)
        // title running down the spine
        val lum = (0.299f * Color.red(it.color) + 0.587f * Color.green(it.color) + 0.114f * Color.blue(it.color)) / 255f
        tp.color = if (lum > 0.55f) Color.rgb(40, 28, 18) else Color.rgb(246, 236, 214)
        tp.textSize = min(w * 0.42f, px(13f))
        val maxW = it.h - px(46f)
        if (maxW > px(20f)) {
            val s = TextUtils.ellipsize(it.b.title, tp, maxW, TextUtils.TruncateAt.END).toString()
            c.save()
            c.translate(x + w / 2f - tp.textSize * 0.34f, bt + px(21f))
            c.rotate(90f)
            c.drawText(s, 0f, 0f, tp)
            c.restore()
        }
        p.color = Color.argb(70, 255, 255, 255)
        c.drawRect(x, bt, x + w, bt + px(1.6f), p)
        // ribbon marks the books you are in the middle of
        if (it.b.last > 0 && it.b.last < it.b.pages - 1) {
            val rx = x + w * 0.58f
            val rw = px(5f)
            val path = Path()
            path.moveTo(rx, bt - px(9f))
            path.lineTo(rx + rw, bt - px(9f))
            path.lineTo(rx + rw, bt + px(10f))
            path.lineTo(rx + rw / 2f, bt + px(6f))
            path.lineTo(rx, bt + px(10f))
            path.close()
            p.color = Color.rgb(224, 74, 62)
            c.drawPath(path, p)
        }
        val m = match
        if (m != null && !m.contains(it.b.id)) {
            p.color = Color.argb(165, 0, 0, 0)
            c.drawRect(x, bt, x + w, it.bottom, p)
        }
        c.restore()
    }

    // ---------- touch ----------

    private fun hit(x: Float, y: Float): Placed? {
        for (i in placed.indices.reversed()) {
            val it = placed[i]
            if (it.b.id == hiddenId) continue
            val r = it.rect()
            r.inset(-px(2f), -px(4f))
            if (r.contains(x, y)) return it
        }
        return null
    }

    private val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val h = hit(e.x, e.y) ?: return false
            onTap(h.b, h.rect())
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val h = hit(e.x, e.y) ?: return
            pressedId = null
            invalidate()
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onLong(h.b)
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedId = hit(e.x, e.y)?.b?.id
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressedId = null
                invalidate()
            }
        }
        gd.onTouchEvent(e)
        return true
    }
}
