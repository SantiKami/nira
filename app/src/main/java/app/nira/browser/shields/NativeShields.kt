package app.nira.browser.shields

import java.nio.ByteBuffer

/** Buffers must be direct (mapped files). Direct line to Brave's adblock-rust engine (see /native). Use [Shields], not this. */
internal object NativeShields {
    init { System.loadLibrary("nirashields") }
    @JvmStatic external fun compile(files: Array<String>, out: String): Boolean
    @JvmStatic external fun load(data: ByteBuffer, resources: ByteBuffer): Long
    @JvmStatic external fun free(ptr: Long)
    /** null = allow, "" = block, "data:…" = answer with this stand-in. */
    @JvmStatic external fun check(ptr: Long, url: String, source: String, kind: String): String?
    @JvmStatic external fun cosmetic(ptr: Long, url: String): String?
    @JvmStatic external fun generic(ptr: Long, query: String): String?
}
