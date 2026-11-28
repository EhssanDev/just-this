package dev.ehssan.libro

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.random.Random

/**
 * Real recorded foley (paper, book, leather, wood — CC0 by Kenney.nl) played through SoundPool.
 * Page turns pick a recording and pitch from how fast the page is moving, so no two turns sound the same.
 */
object Sfx {
    const val TICK = 0          // soft wooden tick for buttons
    const val SHEET_OPEN = 1
    const val SHEET_CLOSE = 2
    const val PULL = 3          // book pulled off the shelf
    const val PLACE = 4         // book put back / added to the shelf
    const val BOOK_OPEN = 5
    const val BOOK_CLOSE = 6
    const val MARK_ON = 7
    const val MARK_OFF = 8
    const val DROP = 9          // book deleted

    private var pool: SoundPool? = null
    private val ids = HashMap<Int, Int>()
    private val ok = HashSet<Int>()
    private var lastFlip = 0L
    private var lastTick = 0L
    private var flipN = 0

    private fun init(c: Context) {
        if (pool != null) return
        val app = c.applicationContext
        val sp = SoundPool.Builder().setMaxStreams(6)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        pool = sp
        sp.setOnLoadCompleteListener { _, id, st -> if (st == 0) synchronized(ok) { ok.add(id) } }
        for (r in listOf(R.raw.flip_slow, R.raw.flip_mid, R.raw.flip_fast, R.raw.book_open, R.raw.book_close, R.raw.place1, R.raw.place2, R.raw.place3,
            R.raw.pull1, R.raw.pull2, R.raw.drop, R.raw.sheet_open, R.raw.sheet_close, R.raw.tick1, R.raw.tick2, R.raw.tick3, R.raw.rustle)) {
            try { ids[r] = sp.load(app, r, 1) } catch (e: Exception) { }
        }
    }

    // ---- live paper rustle: follows the page while it is being lifted, dragged and settled ----
    private val ui = Handler(Looper.getMainLooper())
    private var stream = 0
    private var live = false
    private var curX = 0f
    private var prevX = 0f
    private var span = 1f
    private var level = 0f
    private var lastT = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (!live) return
            val sp = pool ?: return
            val now = System.nanoTime()
            val dt = ((now - lastT) / 1e9f).coerceAtLeast(0.001f)
            lastT = now
            val v = abs(curX - prevX) / span / dt            // whole-page turns per second
            prevX = curX
            level = if (v > level) level * 0.35f + v * 0.65f else level * 0.82f + v * 0.18f
            val k = (level / 2.2f).coerceIn(0f, 1f)
            val vol = if (level < 0.03f) 0f else (k * 0.8f + 0.2f * k * k) * 0.36f
            val rate = 0.82f + 0.4f * k
            if (stream != 0) {
                sp.setVolume(stream, vol, vol)
                sp.setRate(stream, rate)
            }
            ui.postDelayed(this, 30)
        }
    }

    /** A page starts moving (finger lifts it, or a tap/animation turns it). */
    fun begin(c: Context) {
        if (live || !on(c)) return
        init(c)
        val sp = pool ?: return
        val id = ids[R.raw.rustle] ?: return
        if (synchronized(ok) { !ok.contains(id) }) return
        live = true
        level = 0f
        lastT = System.nanoTime()
        prevX = curX
        stream = sp.play(id, 0f, 0f, 1, -1, 0.9f)
        ui.postDelayed(tick, 30)
    }

    /** Where the moving corner is now, and how far a full turn travels. */
    fun pos(x: Float, fullTurn: Float) {
        if (!live) {
            curX = x
            return
        }
        curX = x
        span = fullTurn.coerceAtLeast(1f)
    }

    /** The page stopped. [landed] = it was turned all the way (soft landing sound), otherwise it fell back. */
    fun end(c: Context, landed: Boolean) {
        if (!live) return
        live = false
        ui.removeCallbacks(tick)
        val sp = pool
        val st = stream
        stream = 0
        if (sp != null && st != 0) {
            sp.setVolume(st, 0.05f, 0.05f)
            ui.postDelayed({ try { sp.stop(st) } catch (e: Exception) { } }, 60)
        }
        if (landed && on(c)) go(R.raw.flip_fast, 0.22f, 0.9f * j(0.05f))
    }

    private fun on(c: Context) = Cfg.bool(c, Cfg.SOUND, true)

    private fun go(res: Int, vol: Float, rate: Float) {
        val sp = pool ?: return
        val id = ids[res] ?: return
        if (synchronized(ok) { !ok.contains(id) }) return
        sp.play(id, vol, vol, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    private fun j(spread: Float) = 1f + (Random.nextFloat() * 2f - 1f) * spread

    /**
     * A page turn. [ms] is how long the page takes to travel: a slow, lazy turn plays the long soft
     * recording, a quick flick the short crisp one. [mass] 0..1 is how many pages are going over at once.
     */
    fun flip(c: Context, ms: Long, mass: Float = 0f) {
        if (!on(c)) return
        init(c)
        val now = System.currentTimeMillis()
        if (now - lastFlip < 70) return
        lastFlip = now
        val res = when {
            ms > 520 -> R.raw.flip_slow
            ms > 330 -> if (Random.nextBoolean()) R.raw.flip_mid else R.raw.flip_slow
            ms > 220 -> R.raw.flip_mid
            else -> if (Random.nextBoolean()) R.raw.flip_fast else R.raw.flip_mid
        }
        // recordings are ~0.23-0.77 s long: stretch/squeeze them toward the real animation time
        val natural = when (res) { R.raw.flip_slow -> 770f; R.raw.flip_mid -> 430f; else -> 230f }
        val rate = (natural / ms.coerceAtLeast(120)).coerceIn(0.8f, 1.35f) * j(0.05f)
        val vol = (0.30f + 0.12f * mass + Random.nextFloat() * 0.06f).coerceAtMost(1f)
        go(res, vol, rate)
    }

    /** Jumping several pages at once (slider, go-to): a quick riffle. */
    fun riffle(c: Context) {
        if (!on(c)) return
        init(c)
        val now = System.currentTimeMillis()
        if (now - lastFlip < 90) return
        lastFlip = now
        go(R.raw.flip_fast, 0.32f, 1.1f * j(0.08f))
    }

    fun play(c: Context, kind: Int) {
        if (!on(c)) return
        init(c)
        when (kind) {
            TICK -> {
                val now = System.currentTimeMillis()
                if (now - lastTick < 60) return
                lastTick = now
                go(listOf(R.raw.tick1, R.raw.tick2, R.raw.tick3).random(), 0.12f, j(0.1f))
            }
            SHEET_OPEN -> go(R.raw.sheet_open, 0.22f, 1.0f * j(0.04f))
            SHEET_CLOSE -> go(R.raw.sheet_close, 0.2f, 1.0f * j(0.04f))
            PULL -> go(if (Random.nextBoolean()) R.raw.pull1 else R.raw.pull2, 0.42f, j(0.05f))
            PLACE -> go(listOf(R.raw.place1, R.raw.place2, R.raw.place3).random(), 0.42f, j(0.05f))
            BOOK_OPEN -> go(R.raw.book_open, 0.5f, j(0.03f))
            BOOK_CLOSE -> go(R.raw.book_close, 0.5f, j(0.03f))
            MARK_ON -> go(R.raw.flip_fast, 0.2f, 1.3f)
            MARK_OFF -> go(R.raw.flip_fast, 0.16f, 1.05f)
            DROP -> go(R.raw.drop, 0.4f, 1f)
        }
    }
}
