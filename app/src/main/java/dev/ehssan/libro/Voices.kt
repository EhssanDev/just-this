package dev.ehssan.libro

import android.content.Context
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Offline neural voices (Piper models run by sherpa-onnx). Downloaded once, then used without internet. */
class Voice(val lang: String, val dirName: String, val label: String, val mb: Int) {
    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$dirName.tar.bz2"
}

object Voices {
    val all = listOf(
        Voice("ar", "vits-piper-ar_JO-kareem-medium", "العربية", 65),
        Voice("en", "vits-piper-en_US-lessac-medium", "English", 65),
        Voice("de", "vits-piper-de_DE-thorsten-medium", "Deutsch", 65),
    )

    @Volatile var cancel = false

    fun forLang(lang: String) = all.firstOrNull { it.lang == lang }

    private fun root(c: Context) = File(c.filesDir, "voices")
    fun dir(c: Context, v: Voice) = File(root(c), v.dirName)
    fun installed(c: Context, v: Voice) = File(dir(c, v), ".ok").exists()

    fun delete(c: Context, v: Voice) {
        dir(c, v).deleteRecursively()
    }

    /** Blocking. progress: 0..100 while downloading+unpacking. Returns true when the voice is ready. */
    fun download(c: Context, v: Voice, progress: (Int) -> Unit): Boolean {
        cancel = false
        val tmp = File(root(c), v.dirName + ".tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        var conn: HttpURLConnection? = null
        try {
            conn = URL(v.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) return false
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: (v.mb * 1024L * 1024L)
            var read = 0L
            var last = -1
            val counting = object : FilterInputStream(conn.inputStream) {
                override fun read(): Int = super.read().also { if (it >= 0) read++ }
                override fun read(b: ByteArray, o: Int, l: Int): Int = super.read(b, o, l).also { if (it > 0) read += it }
            }
            val tar = TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16)))
            val canon = tmp.canonicalPath
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (cancel) return false
                val e = tar.nextEntry ?: break
                val name = e.name.trimStart('.', '/').substringAfter('/', "")
                if (name.isEmpty() || name.endsWith("MODEL_CARD")) continue
                val out = File(tmp, name)
                if (!out.canonicalPath.startsWith(canon + File.separator)) continue
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        while (true) {
                            val n = tar.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                        }
                    }
                }
                val pc = (read * 99 / total).toInt().coerceIn(0, 99)
                if (pc != last) {
                    last = pc
                    progress(pc)
                }
            }
            if (!(tmp.listFiles()?.any { it.name.endsWith(".onnx") } ?: false)) return false
            File(tmp, ".ok").writeText("1")
            val dst = dir(c, v)
            dst.deleteRecursively()
            if (!tmp.renameTo(dst)) return false
            progress(100)
            return true
        } catch (e: Throwable) {
            return false
        } finally {
            try { conn?.disconnect() } catch (e: Exception) { }
            if (!dir(c, v).exists() || !installed(c, v)) tmp.deleteRecursively()
        }
    }
}

/** One loaded neural voice. Not thread safe: use from a single thread. */
class Piper(c: Context, v: Voice) {
    private val tts: OfflineTts
    val rate: Int

    init {
        val d = Voices.dir(c, v)
        val model = d.listFiles()!!.first { it.name.endsWith(".onnx") }
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = model.absolutePath,
                    tokens = File(d, "tokens.txt").absolutePath,
                    dataDir = File(d, "espeak-ng-data").absolutePath,
                ),
                numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4),
            )
        )
        tts = OfflineTts(null, cfg)
        rate = tts.sampleRate()
    }

    fun say(text: String, speed: Float): GeneratedAudio = tts.generate(text, 0, speed)

    fun release() {
        try { tts.release() } catch (e: Throwable) { }
    }
}
