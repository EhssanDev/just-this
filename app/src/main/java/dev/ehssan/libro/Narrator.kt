package dev.ehssan.libro

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Reads the book aloud page by page with the phone's text-to-speech engine. When a page is finished it asks
 * the reader to turn to the next one. Text comes from the PDF's own text layer (scanned books have none).
 */
class Narrator(private val a: Activity, private val file: File, private val count: Int, private val cb: Cb) {
    interface Cb {
        fun state(playing: Boolean)
        fun goPage(p: Int)
        fun ended(reason: String) // finished | notext | noengine
        fun needVoice(loc: Locale)
    }

    var rate = 1f
        set(v) {
            field = v
            tts?.setSpeechRate(v)
        }
    var forced: Locale? = null
        set(v) {
            field = v
            bookLang = null
        }
    var active = false
        private set
    var paused = false
        private set
    var page = 0
        private set

    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()
    private val cache = HashMap<Int, String>()
    private var pdoc: PDDocument? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingStart: (() -> Unit)? = null
    private var gen = 0
    private var ugen = 0
    private var chunks: List<String> = emptyList()
    private var chunkPage = -1
    private var chunkIdx = 0
    private var bookLang: Locale? = null
    private var emptyStreak = 0
    private val am = a.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null

    // ---------- control ----------

    fun start(p: Int) {
        active = true
        paused = false
        page = p
        emptyStreak = 0
        chunks = emptyList()
        chunkPage = -1
        gen++
        ugen++
        focusOn()
        cb.state(true)
        ensureTts { loadAndSpeak() }
    }

    fun pause() {
        if (!active || paused) return
        paused = true
        ugen++
        tts?.stop()
        focusOff()
        cb.state(false)
    }

    fun resume() {
        if (!active || !paused) return
        paused = false
        focusOn()
        cb.state(true)
        if (chunkPage == page && chunks.isNotEmpty()) speakFrom(chunkIdx) else loadAndSpeak()
    }

    fun stop() {
        val was = active
        active = false
        paused = false
        gen++
        ugen++
        tts?.stop()
        focusOff()
        if (was) cb.state(false)
    }

    /** The reader moved to another page by hand: continue from there. */
    fun jumpTo(p: Int) {
        if (!active) return
        page = p
        chunks = emptyList()
        chunkPage = -1
        chunkIdx = 0
        emptyStreak = 0
        gen++
        ugen++
        tts?.stop()
        if (!paused) loadAndSpeak()
    }

    fun restartChunk() {
        if (active && !paused && chunks.isNotEmpty() && chunkPage == page) speakFrom(chunkIdx)
    }

    fun shutdown() {
        stop()
        exec.shutdownNow()
        tts?.shutdown()
        tts = null
        try { pdoc?.close() } catch (e: Exception) { }
    }

    private fun finish(reason: String) {
        stop()
        cb.ended(reason)
    }

    // ---------- speech ----------

    private fun ensureTts(then: () -> Unit) {
        if (ready) {
            then()
            return
        }
        pendingStart = then
        if (tts != null) return
        tts = TextToSpeech(a.applicationContext) { st ->
            main.post {
                if (st != TextToSpeech.SUCCESS) {
                    active = false
                    cb.state(false)
                    cb.ended("noengine")
                    return@post
                }
                val t = tts ?: return@post
                ready = true
                t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                t.setSpeechRate(rate)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {
                        val (g, k) = parse(id) ?: return
                        if (g == ugen) chunkIdx = k
                    }

                    override fun onDone(id: String?) {
                        val (g, k) = parse(id) ?: return
                        main.post { if (g == ugen && active && !paused && k == chunks.size - 1) pageDone() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        onDone(id)
                    }
                })
                pendingStart?.invoke()
                pendingStart = null
            }
        }
    }

    private fun parse(id: String?): Pair<Int, Int>? {
        val m = Regex("u(\\d+)_(\\d+)").matchEntire(id ?: return null) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    private fun loadAndSpeak() {
        val g = gen
        val p = page
        exec.execute {
            val text = try { extract(p) } catch (e: Throwable) { "" }
            main.post { if (g == gen && active) onText(text) }
        }
    }

    private fun onText(text: String) {
        val parts = split(text)
        chunkPage = page
        chunks = parts
        chunkIdx = 0
        if (parts.isEmpty()) {
            emptyStreak++
            if (emptyStreak >= 3) finish("notext") else if (!paused) pageDone()
            return
        }
        emptyStreak = 0
        if (bookLang == null && forced == null) bookLang = detect(text)
        if (!paused) speakFrom(0)
        val next = page + 1
        if (next < count) exec.execute { try { extract(next) } catch (e: Throwable) { } }
    }

    private fun speakFrom(i: Int) {
        val t = tts ?: return
        val loc = forced ?: bookLang ?: Locale.ENGLISH
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            stop()
            cb.needVoice(loc)
            return
        }
        ugen++
        t.stop()
        for (k in i until chunks.size) t.speak(chunks[k], TextToSpeech.QUEUE_ADD, null, "u${ugen}_$k")
    }

    private fun pageDone() {
        if (page >= count - 1) {
            finish("finished")
            return
        }
        page++
        chunks = emptyList()
        chunkPage = -1
        cb.goPage(page)
        loadAndSpeak()
    }

    // ---------- text ----------

    @Synchronized
    private fun extract(p: Int): String {
        cache[p]?.let { return it }
        PDFBoxResourceLoader.init(a.applicationContext)
        val d = pdoc ?: PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).also { pdoc = it }
        val st = PDFTextStripper()
        st.sortByPosition = true
        st.startPage = p + 1
        st.endPage = p + 1
        var t = st.getText(d)
        t = Normalizer.normalize(t, Normalizer.Form.NFKC)
        t = t.replace("\r", "")
            .replace(Regex("-\\n(?=\\p{Ll})"), "")
            .replace(Regex("(?<!\\n)\\n(?!\\n)"), " ")
            .replace(Regex("[ \\t\\u00A0]+"), " ")
            .trim()
        if (cache.size > 6) cache.clear()
        cache[p] = t
        return t
    }

    private fun split(t: String): List<String> {
        if (t.isBlank()) return emptyList()
        val sents = t.split(Regex("(?<=[.!?؟…。])\\s+|\\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (s in sents) {
            for (piece in s.chunked(1500)) {
                if (sb.isNotEmpty() && sb.length + piece.length > 500) {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(piece)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun detect(t: String): Locale {
        var ar = 0
        var letters = 0
        for (ch in t) {
            if (!ch.isLetter()) continue
            letters++
            val x = ch.code
            if (x in 0x0600..0x06FF || x in 0x0750..0x077F || x in 0xFB50..0xFDFF || x in 0xFE70..0xFEFF) ar++
        }
        if (letters > 0 && ar > letters * 0.3) return Locale("ar")
        val low = " " + t.lowercase().take(3000) + " "
        var de = 0
        for (w in listOf(" der ", " die ", " und ", " das ", " nicht ", " ist ", " ein ", " mit ")) de += low.split(w).size - 1
        de += low.count { it == 'ä' || it == 'ö' || it == 'ü' || it == 'ß' }
        return if (de >= 6) Locale.GERMAN else Locale.ENGLISH
    }

    // ---------- audio focus ----------

    private fun focusOn() {
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { ch ->
                if (ch == AudioManager.AUDIOFOCUS_LOSS || ch == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) main.post { pause() }
            }.build()
        focus = r
        am.requestAudioFocus(r)
    }

    private fun focusOff() {
        focus?.let { am.abandonAudioFocusRequest(it) }
        focus = null
    }
}
