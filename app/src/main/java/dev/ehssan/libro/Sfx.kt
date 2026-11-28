package dev.ehssan.libro

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Small sound effects (paper, cover, shelf) synthesised once on the phone — no audio files needed. */
object Sfx {
    const val FLIP = 0
    const val COVER = 1
    const val SLIDE = 2

    private const val SR = 22050
    private var pool: SoundPool? = null
    private val ids = IntArray(3)
    private val ready = BooleanArray(3)

    private fun init(c: Context) {
        if (pool != null) return
        val sp = SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        pool = sp
        sp.setOnLoadCompleteListener { _, id, st ->
            if (st == 0) for (k in 0..2) if (ids[k] == id) ready[k] = true
        }
        val dir = File(c.applicationContext.cacheDir, "sfx")
        dir.mkdirs()
        Thread {
            for (k in 0..2) {
                try {
                    val f = File(dir, "s$k.wav")
                    if (!f.exists() || f.length() < 100) wav(f, make(k))
                    ids[k] = sp.load(f.absolutePath, 1)
                } catch (e: Exception) {
                }
            }
        }.start()
    }

    fun play(c: Context, kind: Int) {
        if (!Cfg.bool(c, Cfg.SOUND, true)) return
        init(c)
        val sp = pool ?: return
        if (!ready[kind]) return
        val rate = 0.92f + Random.nextFloat() * 0.16f
        val vol = when (kind) { COVER -> 0.9f; SLIDE -> 0.55f; else -> 0.8f }
        sp.play(ids[kind], vol, vol, 1, 0, rate)
    }

    // ---------- synthesis ----------

    private fun make(kind: Int): ShortArray = when (kind) {
        FLIP -> paper()
        COVER -> cover()
        else -> slide()
    }

    /** Band-passed noise with a swell, fibre flutter and a small snap near the end: a page being turned. */
    private fun paper(): ShortArray {
        val n = (SR * 0.5).toInt()
        val r = Random(7)
        val out = FloatArray(n)
        var lp = 0f
        var slow = 0f
        var flut = 0f
        for (i in 0 until n) {
            val t = i / n.toFloat()
            val w = r.nextFloat() * 2f - 1f
            lp += 0.45f * (w - lp)           // soften the hiss
            slow += 0.03f * (lp - slow)      // remove the rumble
            flut += 0.002f * ((r.nextFloat() * 2f - 1f) - flut)
            val band = lp - slow
            val swell = (sin(PI * t.toDouble().pow(0.7)).toFloat()).coerceAtLeast(0f).pow(1.4f)
            val grain = 0.65f + 0.35f * (flut * 12f).coerceIn(-1f, 1f)
            out[i] = band * swell * grain * 0.9f
        }
        // the snap when the page lands
        val s0 = (n * 0.78).toInt()
        for (i in 0 until (SR * 0.03).toInt()) {
            val e = exp(-i / (SR * 0.006f))
            if (s0 + i < n) out[s0 + i] += (r.nextFloat() * 2f - 1f) * e * 0.5f
        }
        return norm(out, 0.55f)
    }

    /** Low thump + paper rustle: a book cover closing / opening. */
    private fun cover(): ShortArray {
        val n = (SR * 0.55).toInt()
        val r = Random(11)
        val out = FloatArray(n)
        var lp = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat()
            val thump = sin(2 * PI * (62 + 40 * exp(-t * 18)) * t).toFloat() * exp(-t * 11)
            lp += 0.2f * ((r.nextFloat() * 2f - 1f) - lp)
            val thud = lp * exp(-t * 40) * 1.4f
            val rustle = (r.nextFloat() * 2f - 1f) * 0.25f * (if (t in 0.08f..0.4f) sin(PI * (t - 0.08f) / 0.32f).toFloat() else 0f)
            out[i] = thump * 0.9f + thud + rustle * 0.5f
        }
        return norm(out, 0.7f)
    }

    /** Soft wooden/cloth slide: a book pulled off the shelf. */
    private fun slide(): ShortArray {
        val n = (SR * 0.32).toInt()
        val r = Random(5)
        val out = FloatArray(n)
        var lp = 0f
        for (i in 0 until n) {
            val t = i / n.toFloat()
            lp += 0.08f * ((r.nextFloat() * 2f - 1f) - lp)
            out[i] = lp * sin(PI * t).toFloat().pow(1.5f)
        }
        return norm(out, 0.5f)
    }

    private fun norm(f: FloatArray, peak: Float): ShortArray {
        var m = 1e-6f
        for (v in f) if (kotlin.math.abs(v) > m) m = kotlin.math.abs(v)
        val g = peak / m
        return ShortArray(f.size) { (f[it] * g * 32767f).toInt().coerceIn(-32767, 32767).toShort() }
    }

    private fun wav(f: File, pcm: ShortArray) {
        RandomAccessFile(f, "rw").use { o ->
            o.setLength(0)
            val bytes = pcm.size * 2
            fun i32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
            fun i16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
            o.writeBytes("RIFF"); o.write(i32(36 + bytes)); o.writeBytes("WAVEfmt ")
            o.write(i32(16)); o.write(i16(1)); o.write(i16(1)); o.write(i32(SR)); o.write(i32(SR * 2)); o.write(i16(2)); o.write(i16(16))
            o.writeBytes("data"); o.write(i32(bytes))
            val b = ByteArray(bytes)
            for (k in pcm.indices) { b[2 * k] = pcm[k].toByte(); b[2 * k + 1] = (pcm[k].toInt() shr 8).toByte() }
            o.write(b)
        }
    }
}
