package dev.ehssan.libro

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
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
 * A single page on a desk that can be turned like paper: drag, fling or tap. Pinch / double-tap to zoom.
 * All page-turn geometry is done in "logical" coordinates (spine on the left). For right-to-left books the whole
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

    /** Share of the screen the book occupies (0.6 .. 1). */
    var sizeScale = 1f
        set(v) {
            field = v.coerceIn(0.5f, 1f)
            relayout()
        }
    var look = 0
        set(v) {
            field = v
            applyLook()
            invalidate()
        }
    var curl = true
    var speed = 1
    var tapNav = true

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
    private val paperP = Paint()
    private val shadowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val spineP = Paint()
    private val pageP = Paint(Paint.FILTER_BITMAP_FLAG)
    private val flapBmpP = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 }
    private val gradP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dn
        color = Color.argb(60, 0, 0, 0)
    }
    private val stackP = Paint()
    private val mirrorM = Matrix()
    private var stackBase = intArrayOf(236, 230, 216)
    private var deskA = Color.rgb(46, 37, 29)
    private var deskB = Color.rgb(17, 13, 10)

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

    // zoom state
    private var z = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var hi: Bitmap? = null
    private var hiIdx = -1
    private var hiScale = 1f
    private var hiBusy = false

    private val scaleD = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean = mode == 0
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomTo((z * d.scaleFactor).coerceIn(1f, 4f), d.focusX, d.focusY)
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            if (z < 1.03f) resetZoom()
            invalidate()
            scheduleHi()
        }
    })

    private val gestureD = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (mode != 0) return false
            if (z > 1.05f) {
                resetZoom()
                invalidate()
            } else if (inMiddle(e.x)) {
                zoomTo(2.4f, e.x, e.y)
                invalidate()
                scheduleHi()
            }
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (mode == 0 && (z > 1.05f || inMiddle(e.x) || !tapNav)) onCenterTap()
            return true
        }
    })

    private fun inMiddle(x: Float) = x / width in 0.28f..0.72f

    init {
        applyLook()
    }

    fun open(d: PdfDoc, start: Int, rightToLeft: Boolean) {
        doc = d
        count = d.count
        aspect = d.aspect
        cur = start.coerceIn(0, count - 1)
        rtl = rightToLeft
        relayout()
        invalidate()
    }

    fun goTo(i: Int) {
        if (count == 0 || mode != 0) return
        val n = i.coerceIn(0, count - 1)
        if (n == cur) return
        if (abs(n - cur) > 1) Sfx.riffle(context) else Sfx.flip(context, 300)
        cur = n
        pageSwitched()
        onPage(cur)
    }

    fun next() {
        if (mode != 0 || cur >= count - 1) return
        if (curl) {
            dir = 1
            startAnim(pw, -pw)
        } else jump(1)
    }

    fun prev() {
        if (mode != 0 || cur <= 0) return
        if (curl) {
            dir = -1
            startAnim(-pw, pw)
        } else jump(-1)
    }

    private fun jump(d: Int) {
        Sfx.flip(context, 320)
        cur = (cur + d).coerceIn(0, count - 1)
        pageSwitched()
        onPage(cur)
    }

    private fun pageSwitched() {
        resetZoom()
        prefetch()
        invalidate()
    }

    fun pageRect() = android.graphics.RectF(pl, pt, pl + pw, pt + ph)

    fun release() {
        Sfx.end(context, false)
        anim?.cancel()
        exec.shutdownNow()
    }

    // ---------- look ----------

    private fun applyLook() {
        val m: FloatArray? = when (look) {
            1 -> floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, .94f, 0f, 0f, 0f, 0f, 0f, .80f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
            2 -> floatArrayOf(-.86f, 0f, 0f, 0f, 218f, 0f, -.86f, 0f, 0f, 218f, 0f, 0f, -.86f, 0f, 218f, 0f, 0f, 0f, 1f, 0f)
            3 -> floatArrayOf(-.82f, 0f, 0f, 0f, 214f, 0f, -.64f, 0f, 0f, 168f, 0f, 0f, -.40f, 0f, 100f, 0f, 0f, 0f, 1f, 0f)
            else -> null
        }
        val f = if (m == null) null else ColorMatrixColorFilter(ColorMatrix(m))
        pageP.colorFilter = f
        flapBmpP.colorFilter = f
        when (look) {
            1 -> { paperP.color = Color.rgb(250, 236, 204); stackBase = intArrayOf(240, 224, 190) }
            2 -> { paperP.color = Color.rgb(8, 8, 10); stackBase = intArrayOf(54, 54, 58) }
            3 -> { paperP.color = Color.rgb(8, 5, 2); stackBase = intArrayOf(60, 44, 26) }
            else -> { paperP.color = Color.rgb(246, 240, 228); stackBase = intArrayOf(236, 230, 216) }
        }
        when (look) {
            2 -> { deskA = Color.rgb(26, 26, 29); deskB = Color.rgb(8, 8, 9) }
            3 -> { deskA = Color.rgb(26, 19, 12); deskB = Color.rgb(7, 5, 3) }
            else -> { deskA = Color.rgb(46, 37, 29); deskB = Color.rgb(17, 13, 10) }
        }
        if (width > 0) deskP.shader = RadialGradient(width / 2f, height / 2f, maxOf(width, height) * 0.75f, deskA, deskB, Shader.TileMode.CLAMP)
    }

    // ---------- layout / rendering ----------

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        applyLook()
        relayout()
    }

    private fun relayout() {
        layoutPage()
        prefetch()
        invalidate()
    }

    private fun layoutPage() {
        if (width == 0 || height == 0) return
        val m = 14 * dn
        val aw = (width - 2 * m) * sizeScale
        val ah = (height - 2 * m) * sizeScale
        if (aw / ah > aspect) {
            ph = ah
            pw = ah * aspect
        } else {
            pw = aw
            ph = aw / aspect
        }
        pw = pw.toInt().toFloat().coerceAtLeast(2f)
        ph = ph.toInt().toFloat().coerceAtLeast(2f)
        pl = ((width - pw) / 2f).toInt().toFloat()
        pt = ((height - ph) / 2f).toInt().toFloat()
        mirrorM.reset()
        mirrorM.setScale(-1f, 1f)
        mirrorM.postTranslate(pw, 0f)
        spineP.shader = LinearGradient(0f, 0f, 24 * dn, 0f, Color.argb(70, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        cache.evictAll()
        pending.clear()
        hi = null
        hiIdx = -1
        resetZoom()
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

    /** After zooming in, render the current page again at a higher resolution so text stays sharp. */
    private fun scheduleHi() {
        removeCallbacks(hiRun)
        postDelayed(hiRun, 220)
    }

    private val hiRun = Runnable {
        val d = doc
        if (d == null || z < 1.15f || hiBusy || pw < 2) return@Runnable
        var s = minOf(z * 1.15f, 3.5f)
        if (hi != null && hiIdx == cur && hiScale >= s * 0.9f) return@Runnable
        while ((pw * s).toLong() * (ph * s).toLong() > 6_000_000L) s *= 0.9f
        val w = (pw * s).toInt()
        val h = (ph * s).toInt()
        val idx = cur
        hiBusy = true
        try {
            exec.execute {
                try {
                    val b = d.render(idx, w, h)
                    post {
                        hiBusy = false
                        if (idx == cur && z > 1.05f) {
                            hi = b
                            hiIdx = idx
                            hiScale = w / pw
                            invalidate()
                        }
                    }
                } catch (e: Exception) {
                    post { hiBusy = false }
                }
            }
        } catch (e: Exception) {
            hiBusy = false
        }
    }

    // ---------- zoom ----------

    private fun resetZoom() {
        z = 1f
        panX = 0f
        panY = 0f
        hi = null
        hiIdx = -1
    }

    private fun zoomTo(nz: Float, fx0: Float, fy0: Float) {
        val r = nz / z
        val fx = fx0 - width / 2f
        val fy = fy0 - height / 2f
        panX = fx - r * (fx - panX)
        panY = fy - r * (fy - panY)
        z = nz
        clampPan()
        invalidate()
    }

    private fun clampPan() {
        val sw = pw * z
        val sh = ph * z
        val mx = if (sw > width) (sw - width) / 2f + 20 * dn else 0f
        val my = if (sh > height) (sh - height) / 2f + 20 * dn else 0f
        panX = panX.coerceIn(-mx, mx)
        panY = panY.coerceIn(-my, my)
    }

    // ---------- drawing ----------

    override fun onDraw(c: Canvas) {
        deskP.shader = RadialGradient(width / 2f, height / 2f, maxOf(width, height) * 0.75f, deskA, deskB, Shader.TileMode.CLAMP)
        c.drawPaint(deskP)
        if (pw < 2 || count == 0) return
        if (z > 1.01f && mode == 0) {
            c.save()
            c.translate(width / 2f + panX, height / 2f + panY)
            c.scale(z, z)
            c.translate(-(pl + pw / 2f), -(pt + ph / 2f))
            val b = cache.get(cur)
            val h = if (hi != null && hiIdx == cur) hi else null
            val dst = RectF(pl, pt, pl + pw, pt + ph)
            if (h != null) c.drawBitmap(h, null, dst, pageP)
            else if (b != null) c.drawBitmap(b, null, dst, pageP)
            else c.drawRect(dst, paperP)
            c.restore()
            return
        }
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
                stackP.color = Color.rgb((stackBase[0] - k * 12).coerceAtLeast(0), (stackBase[1] - k * 12).coerceAtLeast(0), (stackBase[2] - k * 12).coerceAtLeast(0))
                if (cur < count - 1) c.drawRect(pw, k * 2 * dn, pw + k * 1.6f * dn, ph - k * dn, stackP)
                if (cur > 0) c.drawRect(-k * 1.6f * dn, k * dn, 0f, ph - k * 2 * dn, stackP)
            }
        }
        val b = bmp(i)
        if (b != null) {
            if (rtl) c.drawBitmap(b, mirrorM, pageP) else c.drawBitmap(b, 0f, 0f, pageP)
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
        scaleD.onTouchEvent(e)
        gestureD.onTouchEvent(e)
        if (scaleD.isInProgress || e.pointerCount > 1) {
            if (dragging) release(0f)
            lastX = e.x
            lastY = e.y
            return true
        }
        if (mode == 2) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx0 = lx(e.x)
                y0 = e.y
                lastX = e.x
                lastY = e.y
                downT = e.eventTime
                dragging = false
                vt?.recycle()
                vt = VelocityTracker.obtain()
                vt!!.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (z > 1.01f) {
                    panX += e.x - lastX
                    panY += e.y - lastY
                    lastX = e.x
                    lastY = e.y
                    clampPan()
                    invalidate()
                    return true
                }
                vt?.addMovement(e)
                if (!dragging && curl) {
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
                if (z > 1.01f) {
                    vt?.recycle()
                    vt = null
                    return true
                }
                vt?.addMovement(e)
                vt?.computeCurrentVelocity(1000)
                val vx = (vt?.xVelocity ?: 0f) * (if (rtl) -1f else 1f)
                val dxm = lx(e.x) - lx0
                if (dragging) release(vx)
                else if (!curl && abs(dxm) > slop * 5 && abs(dxm) > abs(e.y - y0) * 1.2f) {
                    if (dxm < 0 && cur < count - 1) jump(1) else if (dxm > 0 && cur > 0) jump(-1)
                } else if (e.eventTime - downT < 350 && abs(dxm) < slop * 2 && abs(e.y - y0) < slop * 2) tap(lx0)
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
        Sfx.pos(tx, 2 * pw)
        Sfx.begin(context)
        cy = if (y0 - pt > ph / 2) ph else 0f
        parent?.requestDisallowInterceptTouchEvent(true)
        bmp(if (d > 0) cur + 1 else cur - 1)
    }

    private fun recalc() {
        val u = ((pw - tx) / (2 * pw)).coerceIn(0f, 1f)
        val lift = (if (cy > 0) -1f else 1f) * 0.1f * ph * sin(Math.PI * u).toFloat()
        ty = (cy + effUy + lift).coerceIn(-0.2f * ph, 1.2f * ph)
        Sfx.pos(tx, 2 * pw)
    }

    private fun release(vx: Float) {
        dragging = false
        val u = (pw - tx) / (2 * pw)
        val commit = if (dir > 0) (u > 0.3f || vx < -900f) && vx < 900f else (u < 0.7f || vx > 900f) && vx > -900f
        val target = if (commit) (if (dir > 0) -pw else pw) else (if (dir > 0) pw else -pw)
        animateTo(target, commit)
    }

    private fun tap(x: Float) {
        if (!tapNav) return
        val f = x / width
        if (f < 0.28f) {
            prev()
        } else if (f > 0.72f) next()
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
        val k = when (speed) { 0 -> 0.6f; 2 -> 1.7f; else -> 1f }
        a.duration = ((260 + 260 * abs(target - from) / (2 * pw)) * k).toLong()
        Sfx.begin(context)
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
                Sfx.end(context, commit && !cancelled)
                if (commit && !cancelled) {
                    cur += if (dir > 0) 1 else -1
                    pageSwitched()
                    onPage(cur)
                }
                invalidate()
            }
        })
        anim = a
        a.start()
    }
}
