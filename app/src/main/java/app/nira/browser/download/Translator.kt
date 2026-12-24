package app.nira.browser.download

import android.content.Context
import java.io.File

/**
 * English to Thai, on the phone and without the internet: Mozilla's model from Firefox, run by slimt (see translator/).
 * It takes some 100 MB of memory, so it is opened for one video and closed again.
 */
class Translator private constructor(dir: File) : AutoCloseable {
    private val handle = open(dir.path)
    private external fun open(dir: String): Long
    private external fun close(handle: Long)
    private external fun run(handle: Long, lines: Array<ByteArray>): Array<ByteArray>

    fun thai(lines: List<String>): List<String> = run(handle, lines.map { it.toByteArray() }.toTypedArray()).map { String(it) }
    override fun close() = close(handle)

    companion object {
        /** The parts and their sizes. The engine doesn't check a half-written one, it crashes. */
        private val PARTS = mapOf("model" to 31_561_787L, "vocab" to 993_517L, "lex" to 3_016_612L)

        /** The engine reads real files. They wait in the cache: Android may throw them away when it needs room. */
        @Synchronized
        fun start(context: Context): Translator {
            System.loadLibrary("niratranslate")
            val dir = File(context.cacheDir, "translate").apply { mkdirs() }
            for ((name, size) in PARTS) {
                val file = File(dir, name)
                if (file.length() == size) continue
                val part = File(dir, "$name.part")
                context.assets.open("translate/$name").use { i -> part.outputStream().use { i.copyTo(it) } }
                check(part.length() == size && part.renameTo(file)) { "translator: $name" }
            }
            return Translator(dir)
        }
    }
}
