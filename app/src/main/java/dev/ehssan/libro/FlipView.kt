package dev.ehssan.libro

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A single page on a desk that can be turned like paper: drag, fling or tap.
 * All geometry is done in "logical" coordinates (spine on the left). For right-to-left books the whole
 * scene is simply mirrored, so the page turns from the other side.
 */
class FlipView(c: Context) : View(c) {
    private class P(val x: Float, val y: Float)

    var onPage: (Int) -> Unit = {}
    var onCenterTap: () -> Unit = {}
    var rtl = false
        set(v) {
            field = v
            invalidate()
        }
    var count = 0
        private set
    var cur = 0
        private set

    private var doc: PdfDoc? = null
    private val exec = Executors.newSingleThreadExecutor()
    private val pending = HashSet<Int>()
    private val maxBytes = minOf(56 * 1024 * 1024L, Runtime.getRuntime().maxMemory() / 5).toInt()
    private val cache = object : LruCache<Int, Bitmap>(maxBytes) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    private val dn = c.resources.displayMetrics.density
    private var aspect = 0.7f
    private var pl = 0f
    private var pt = 0f
    private var pw = 0f
    private var ph = 0f

    private val deskP = Paint()
    private val paperP = Paint().apply { color = Color.rgb(246, 240, 228) }
    private val shadowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val spineP = Paint()
    private val flapBmpP = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 }
    private val gradP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dn
        color = Color.argb(60, 0, 0, 0)
    }
    private val stackP = Paint()
    private val mirrorM = Matrix()

    // flip state
    private var mode = 0 // 0 idle, 1 dragging, 2 animating
    private var dir = 1
    private var cy = 0f
    private var tx = 0f
    private var ty = 0f
    private var effUy = 0f
    private var lx0 = 0f
    private var y0 = 0f
    private var downT = 0L
    private var dragging = false
    private var vt: VelocityTracker? = null
    private var anim: ValueAnimator? = null
    private val slop = ViewConfiguration.get(c).scaledTouchSlop

    fun open(d: PdfDoc, start: Int, rightToLeft: Boolean) {
        doc = d
        count = d.count
        aspect = d.aspect
        cur = start.coerceIn(0, count - 1)
        rtl = rightToLeft
        layoutPage()
        prefetch()
        invalidate()
    }

    fun goTo(i: Int) {
        if (count == 0 || mode != 0) return
        val n = i.coerceIn(0, count - 1)
        if (n == cur) return
        cur = n
        prefetch()
        invalidate()
        onPage(cur)
    }

    fun release() {
        anim?.cancel()
        exec.shutdownNow()
    }

    // ---------- layout / rendering ----------

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        deskP.shader = RadialGradient(w / 2f, h / 2f, maxOf(w, h) * 0.75f, Color.rgb(46, 37, 29), Color.rgb(17, 13, 10), Shader.TileMode.CLAMP)
        layoutPage()
        prefetch()
    }

    private fun layoutPage() {
        if (width == 0 || height == 0) return
        val m = 14 * dn
        val aw = width - 2 * m
        val ah = height - 2 * m
        if (aw / ah > aspect) {
            ph = ah
            pw = ah * aspect
        } else {
            pw = aw
            ph = aw / aspect
        }
        pw = pw.toInt().toFloat()
        ph = ph.toInt().toFloat()
        pl = ((width - pw) / 2f).toInt().toFloat()
        pt = ((height - ph) / 2f).toInt().toFloat()
        mirrorM.reset()
        mirrorM.setScale(-1f, 1f)
        mirrorM.postTranslate(pw, 0f)
        spineP.shader = LinearGradient(0f, 0f, 24 * dn, 0f, Color.argb(70, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        cache.evictAll()
        pending.clear()
    }

    private fun bmp(i: Int): Bitmap? {
        if (i < 0 || i >= count) return null
        val b = cache.get(i)
        if (b == null) request(i)
        return b
    }

    private fun request(i: Int) {
        val d = doc ?: return
        if (pw < 2 || ph < 2 || !pending.add(i)) return
        val w = pw.toInt()
        val h = ph.toInt()
        try {
            exec.execute {
                try {
                    val b = d.render(i, w, h)
                    post {
                        pending.remove(i)
                        if (w == pw.toInt() && h == ph.toInt()) {
                            cache.put(i, b)
                            invalidate()
                        }
                    }
                } catch (e: Exception) {
                    post { pending.remove(i) }
                }
            }
        } catch (e: Exception) {
            pending.remove(i)
        }
    }

    private fun prefetch() {
        for (i in intArrayOf(cur, cur + 1, cur - 1, cur + 2)) if (i in 0 until count && cache.get(i) == null) request(i)
    }

    // ---------- drawing ----------

    override fun onDraw(c: Canvas) {
        c.drawPaint(deskP)
        if (pw < 2 || count == 0) return
        c.save()
        c.translate(pl, pt)
        if (rtl) {
            c.translate(pw, 0f)
            c.scale(-1f, 1f)
        }
        // soft shadow of the book on the desk
        c.drawRect(3 * dn, 4 * dn, pw + 5 * dn, ph + 6 * dn, shadowP)
        if (mode == 0) {
            drawPage(c, cur, true)
        } else {
            val top = if (dir > 0) cur else cur - 1
            val under = if (dir > 0) cur + 1 else cur
            drawPage(c, under, true)
            drawFlip(c, top)
        }
        c.restore()
    }

    private fun drawPage(c: Canvas, i: Int, stacks: Boolean) {
        if (stacks) {
            // thin edges of the pages still to read (right) and already read (left)
            for (k in 1..3) {
                stackP.color = Color.rgb(236 - k * 14, 230 - k * 14, 216 - k * 14)
                if (cur < count - 1) c.drawRect(pw, k * 2 * dn, pw + k * 1.6f * dn, ph - k * dn, stackP)
                if (cur > 0) c.drawRect(-k * 1.6f * dn, k * dn, 0f, ph - k * 2 * dn, stackP)
            }
        }
        val b = bmp(i)
        if (b != null) {
            if (rtl) c.drawBitmap(b, mirrorM, null) else c.drawBitmap(b, 0f, 0f, null)
        } else c.drawRect(0f, 0f, pw, ph, paperP)
        c.drawRect(0f, 0f, 24 * dn, ph, spineP)
    }

    private fun rect() = listOf(P(0f, 0f), P(pw, 0f), P(pw, ph), P(0f, ph))

    private fun clip(poly: List<P>, mx: Float, my: Float, nx: Float, ny: Float, pos: Boolean): List<P> {
        val out = ArrayList<P>()
        val s = if (pos) 1f else -1f
        fun side(p: P) = s * ((p.x - mx) * nx + (p.y - my) * ny)
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val sa = side(a)
            val sb = side(b)
            if (sa >= 0) out.add(a)
            if ((sa >= 0) != (sb >= 0)) {
                val t = sa / (sa - sb)
                out.add(P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
            }
        }
        return out
    }

    private fun path(poly: List<P>): Path {
        val p = Path()
        poly.forEachIndexed { i, q -> if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }
        p.close()
        return p
    }

    private fun drawFlip(c: Canvas, top: Int) {
        val cx = pw
        val dx = tx - cx
        val dy = ty - cy
        val len = hypot(dx, dy)
        if (len < 1.5f) {
            drawPage(c, top, false)
            return
        }
        val nx = dx / len
        val ny = dy / len
        val mx = (cx + tx) / 2f
        val my = (cy + ty) / 2f
        val exposed = clip(rect(), mx, my, nx, ny, false) // side of the corner: page has lifted off here
        val remain = clip(rect(), mx, my, nx, ny, true)

        // shade on the page underneath, next to the fold
        if (exposed.size >= 3) {
            c.save()
            c.clipPath(path(exposed))
            gradP.shader = LinearGradient(mx, my, mx - nx * 40 * dn, my - ny * 40 * dn, Color.argb(110, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawPaint(gradP)
            c.restore()
        }
        // the part of the page that is still flat
        if (remain.size >= 3) {
            c.save()
            c.clipPath(path(remain))
            drawPage(c, top, false)
            c.restore()
        }
        if (exposed.size < 3) return

        // the turned part: the exposed polygon mirrored across the fold line
        fun refl(p: P): P {
            val k = (p.x - mx) * nx + (p.y - my) * ny
            return P(p.x - 2 * k * nx, p.y - 2 * k * ny)
        }
        val rp = exposed.map { refl(it) }
        val rpath = path(rp)
        c.save()
        c.translate(4 * dn, 5 * dn)
        c.drawPath(rpath, shadowP)
        c.restore()

        c.save()
        c.clipPath(rpath)
        c.drawPath(rpath, paperP)
        val b = bmp(top)
        if (b != null) {
            val kk = 2 * (nx * mx + ny * my)
            val m = Matrix()
            m.setValues(floatArrayOf(1 - 2 * nx * nx, -2 * nx * ny, kk * nx, -2 * nx * ny, 1 - 2 * ny * ny, kk * ny, 0f, 0f, 1f))
            if (rtl) m.preConcat(mirrorM)
            c.drawBitmap(b, m, flapBmpP)
        }
        gradP.shader = LinearGradient(
            mx, my, mx + nx * 56 * dn, my + ny * 56 * dn,
            intArrayOf(Color.argb(100, 0, 0, 0), Color.TRANSPARENT, Color.argb(40, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
        c.drawPaint(gradP)
        c.restore()
        c.drawPath(rpath, edgeP)
    }

    // ---------- touch ----------

    private fun lx(x: Float) = if (rtl) width - x else x

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pw < 2 || count == 0) return true
        if (mode == 2) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx0 = lx(e.x)
                y0 = e.y
                downT = e.eventTime
                dragging = false
                vt?.recycle()
                vt = VelocityTracker.obtain()
                vt!!.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (!dragging) {
                    val dxm = lx(e.x) - lx0
                    if (abs(dxm) > slop && abs(dxm) > abs(e.y - y0) * 0.5f) startDrag(if (dxm < 0) 1 else -1)
                }
                if (dragging) {
                    val dxm = lx(e.x) - lx0
                    val base = if (dir > 0) pw else -pw
                    tx = (base + 2 * dxm).coerceIn(-pw, pw)
                    effUy = e.y - y0
                    recalc()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                vt?.addMovement(e)
                vt?.computeCurrentVelocity(1000)
                val vx = (vt?.xVelocity ?: 0f) * (if (rtl) -1f else 1f)
                if (dragging) release(vx)
                else if (e.eventTime - downT < 350 && abs(lx(e.x) - lx0) < slop * 2 && abs(e.y - y0) < slop * 2) tap(lx0)
                vt?.recycle()
                vt = null
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) release(0f)
                vt?.recycle()
                vt = null
            }
        }
        return true
    }

    private fun startDrag(d: Int) {
        if (d > 0 && cur >= count - 1) return
        if (d < 0 && cur <= 0) return
        dir = d
        dragging = true
        mode = 1
        cy = if (y0 - pt > ph / 2) ph else 0f
        parent?.requestDisallowInterceptTouchEvent(true)
        bmp(if (d > 0) cur + 1 else cur - 1)
    }

    private fun recalc() {
        val u = ((pw - tx) / (2 * pw)).coerceIn(0f, 1f)
        val lift = (if (cy > 0) -1f else 1f) * 0.1f * ph * sin(Math.PI * u).toFloat()
        ty = (cy + effUy + lift).coerceIn(-0.2f * ph, 1.2f * ph)
    }

    private fun release(vx: Float) {
        dragging = false
        val u = (pw - tx) / (2 * pw)
        val commit = if (dir > 0) (u > 0.3f || vx < -900f) && vx < 900f else (u < 0.7f || vx > 900f) && vx > -900f
        val target = if (commit) (if (dir > 0) -pw else pw) else (if (dir > 0) pw else -pw)
        animateTo(target, commit)
    }

    private fun tap(x: Float) {
        val f = x / width
        if (f < 0.33f && cur > 0) {
            dir = -1
            startAnim(-pw, pw)
        } else if (f > 0.67f && cur < count - 1) {
            dir = 1
            startAnim(pw, -pw)
        } else if (f in 0.33f..0.67f) onCenterTap()
    }

    private fun startAnim(from: Float, to: Float) {
        cy = ph
        tx = from
        effUy = 0f
        mode = 1
        recalc()
        animateTo(to, true)
    }

    private fun animateTo(target: Float, commit: Boolean) {
        mode = 2
        val from = tx
        val uy0 = effUy
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = (260 + 260 * abs(target - from) / (2 * pw)).toLong()
        a.interpolator = if (commit) AccelerateDecelerateInterpolator() else DecelerateInterpolator()
        a.addUpdateListener {
            val f = it.animatedValue as Float
            tx = from + (target - from) * f
            effUy = uy0 * (1 - f)
            recalc()
            invalidate()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(an: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(an: Animator) {
                mode = 0
                if (commit && !cancelled) {
                    cur += if (dir > 0) 1 else -1
                    prefetch()
                    onPage(cur)
                }
                invalidate()
            }
        })
        anim = a
        a.start()
    }
}
