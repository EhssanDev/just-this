package dev.ehssan.libro

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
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
            R.raw.pull1, R.raw.pull2, R.raw.drop, R.raw.sheet_open, R.raw.sheet_close, R.raw.tick1, R.raw.tick2, R.raw.tick3)) {
            try { ids[r] = sp.load(app, r, 1) } catch (e: Exception) { }
        }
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
        val vol = (0.62f + 0.25f * mass + Random.nextFloat() * 0.12f).coerceAtMost(1f)
        go(res, vol, rate)
    }

    /** Jumping several pages at once (slider, go-to): a quick riffle. */
    fun riffle(c: Context) {
        if (!on(c)) return
        init(c)
        val now = System.currentTimeMillis()
        if (now - lastFlip < 90) return
        lastFlip = now
        go(R.raw.flip_fast, 0.7f, 1.25f * j(0.08f))
    }

    fun play(c: Context, kind: Int) {
        if (!on(c)) return
        init(c)
        when (kind) {
            TICK -> {
                val now = System.currentTimeMillis()
                if (now - lastTick < 60) return
                lastTick = now
                go(listOf(R.raw.tick1, R.raw.tick2, R.raw.tick3).random(), 0.22f, j(0.1f))
            }
            SHEET_OPEN -> go(R.raw.sheet_open, 0.45f, 1.1f * j(0.04f))
            SHEET_CLOSE -> go(R.raw.sheet_close, 0.4f, 1.1f * j(0.04f))
            PULL -> go(if (Random.nextBoolean()) R.raw.pull1 else R.raw.pull2, 0.85f, j(0.05f))
            PLACE -> go(listOf(R.raw.place1, R.raw.place2, R.raw.place3).random(), 0.85f, j(0.05f))
            BOOK_OPEN -> go(R.raw.book_open, 1f, j(0.03f))
            BOOK_CLOSE -> go(R.raw.book_close, 1f, j(0.03f))
            MARK_ON -> go(R.raw.flip_fast, 0.5f, 1.5f)
            MARK_OFF -> go(R.raw.flip_fast, 0.4f, 1.15f)
            DROP -> go(R.raw.drop, 0.9f, 1f)
        }
    }
}
