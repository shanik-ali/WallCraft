package com.promaxx.wallpaper.live

/** The number systems the clock can show. [locale] is the language used for the date text; [suggestedFont] a bundled font that has the glyphs. */
enum class Numerals(val label: String, val locale: String?, val suggestedFont: String?) {
    WESTERN("1 2 3", null, null),
    ARABIC_INDIC("١ ٢ ٣", "ar", "asset:fonts/Amiri-Regular.ttf"),
    PERSIAN("۱ ۲ ۳", "fa", "asset:fonts/Amiri-Regular.ttf"),
    DEVANAGARI("१ २ ३", "hi", "asset:fonts/YatraOne-Regular.ttf"),
    BENGALI("১ ২ ৩", "bn", null),
    MALAYALAM("൧ ൨ ൩", "ml", "asset:fonts/Manjari-Regular.ttf"),
    ROMAN("I II III", null, "asset:fonts/Cinzel.ttf"),
    WORDS("One Two", null, null),
}

/** Pure functions: turn clock numbers into text in each system. No Android classes. */
object NumeralOps {
    private val DIGITS: Map<Numerals, String> = mapOf(
        Numerals.ARABIC_INDIC to "٠١٢٣٤٥٦٧٨٩",
        Numerals.PERSIAN to "۰۱۲۳۴۵۶۷۸۹",
        Numerals.DEVANAGARI to "०१२३४५६७८९",
        Numerals.BENGALI to "০১২৩৪৫৬৭৮৯",
        Numerals.MALAYALAM to "൦൧൨൩൪൫൬൭൮൯",
    )

    /** Replaces the ASCII digits in [text] by the digits of [n] (other characters are untouched). */
    fun digits(text: String, n: Numerals): String {
        val map = DIGITS[n] ?: return text
        val sb = StringBuilder(text.length)
        for (ch in text) sb.append(if (ch in '0'..'9') map[ch - '0'] else ch)
        return sb.toString()
    }

    fun roman(value: Int): String {
        if (value <= 0) return "N"                       // Roman numerals have no zero; "N" (nulla) is the traditional stand-in
        var v = value
        val sb = StringBuilder()
        val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val syms = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        for (i in vals.indices) while (v >= vals[i]) { sb.append(syms[i]); v -= vals[i] }
        return sb.toString()
    }

    private val ONES = arrayOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven",
        "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen")
    private val TENS = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty")

    /** 0..59 spelled out. For minutes, 0 is "O'Clock" and 1..9 are "Oh One" ... "Oh Nine". */
    fun words(value: Int, minute: Boolean): String {
        val v = value.coerceIn(0, 59)
        if (minute) {
            if (v == 0) return "O'Clock"
            if (v < 10) return "Oh " + ONES[v]
        }
        if (v < 20) return ONES[v]
        val t = v / 10
        val o = v % 10
        return if (o == 0) TENS[t] else TENS[t] + "-" + ONES[o]
    }

    /**
     * A clock number as text. [pad] = two digits (digit systems only). [minute] only matters for WORDS.
     */
    fun format(value: Int, n: Numerals, pad: Boolean, minute: Boolean): String = when (n) {
        Numerals.ROMAN -> roman(value)
        Numerals.WORDS -> words(value, minute)
        else -> digits(if (pad) "%02d".format(value) else value.toString(), n)
    }
}
