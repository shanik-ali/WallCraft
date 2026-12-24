package com.promaxx.wallpaper.live

/** Keeps saved settings and library projects working after clock styles were removed. Pure: no Android classes. */
object StyleIds {
    /** A removed style and the one that replaces it (the dial keeps its number format, which is stored separately). */
    private val REPLACED = mapOf("an_roman" to "an_numbers", "an_arabic" to "an_numbers")

    fun migrate(id: String, known: Set<String>, fallback: String = "stack"): String {
        if (id in known) return id
        val r = REPLACED[id]
        return if (r != null && r in known) r else fallback
    }
}
