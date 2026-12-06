package com.promaxx.wallpaper.live

import java.io.File
import java.util.Random

/** Pure logic (no Android classes): small safety checks used by the font and project stores. */
object PathSafe {
    /** A plain file or folder name: not empty, no slash, no "..", no control characters, not absurdly long. */
    fun isSafeName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 120 && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it == '\u0000' || it.code < 32 } && !name.contains("..")

    /** [child] inside [base], or null if the name is unsafe or the real location would end up outside [base]. */
    fun resolve(base: File, child: String): File? {
        if (!isSafeName(child)) return null
        val f = File(base, child)
        return try {
            if (f.canonicalPath.startsWith(base.canonicalPath + File.separator)) f else null
        } catch (e: java.io.IOException) { null }
    }
}

/** Checks that a file picked as a font really starts like one (so a huge or wrong file is not kept). */
object FontCheck {
    const val MAX_BYTES = 15L * 1024 * 1024

    /** TrueType, OpenType (CFF), Apple "true" and font collections. */
    fun looksLikeFont(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val b0 = head[0].toInt() and 255
        val b1 = head[1].toInt() and 255
        val b2 = head[2].toInt() and 255
        val b3 = head[3].toInt() and 255
        if (b0 == 0 && b1 == 1 && b2 == 0 && b3 == 0) return true                    // 00 01 00 00  TrueType
        val tag = String(head, 0, 4, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" || tag == "ttcf"
    }
}

/** New project ids that can never clash with an existing one, even when two are made in the same millisecond. */
object ProjectIds {
    fun next(existing: Set<String>, nowMillis: Long, rnd: Random = Random()): String {
        val base = "p$nowMillis"
        if (base !in existing) return base
        while (true) {
            val id = base + "_" + Integer.toHexString(rnd.nextInt(0x10000))
            if (id !in existing) return id
        }
    }
}

/** Download progress from the Steam library might be 0..1 or 0..100; the notification wants 0..100. */
object ProgressOps {
    fun percent(raw: Float): Int {
        if (!raw.isFinite()) return 0
        val v = if (raw <= 1f) raw * 100f else raw
        return v.coerceIn(0f, 100f).toInt()
    }
}
