package com.promaxx.wallpaper.live

enum class Al { LEFT, CENTER, RIGHT }
enum class Sep { NONE, BAR, DOT, COLON }
enum class Ticks { NONE, LINES, DOTS, BARS, QUARTERS }          // BARS = 12 thick bars; QUARTERS = just 12, 3, 6 and 9
enum class DialNumbers { NONE, QUARTERS, ALL }
enum class HandStyle { BAR, TAPER, SWORD, ARROW }

/**
 * The pieces of the clock. Each one is its own row in the layer stack, so each can sit at a different depth.
 * A clock can have up to [MAX_CAPTIONS] captions (CAPTION is the first); the extra ones are only used once they are added.
 */
enum class ClockPart(val id: String, val label: String) {
    FACE("clock_f", "Dial"),
    HOUR("clock_h", "Hour"),
    MINUTE("clock_m", "Minute"),
    DATE("clock_d", "Date"),
    CAPTION("clock_t", "Caption"),
    CAPTION2("clock_t2", "Caption 2"),
    CAPTION3("clock_t3", "Caption 3"),
    CAPTION4("clock_t4", "Caption 4"),
    CAPTION5("clock_t5", "Caption 5");

    /** 0 for the first caption, 1 for the second ... ; -1 when this is not a caption. */
    val captionIndex: Int
        get() = when (this) {
            CAPTION -> 0; CAPTION2 -> 1; CAPTION3 -> 2; CAPTION4 -> 3; CAPTION5 -> 4
            else -> -1
        }
    val isCaption: Boolean get() = captionIndex >= 0

    companion object {
        fun fromId(id: String): ClockPart? = values().firstOrNull { it.id == id }
        fun caption(index: Int): ClockPart? = values().firstOrNull { it.captionIndex == index }
    }
}

/** Where a part sits, in units of the text size, measured from the clock's centre. [y] is the text baseline. [rot] in degrees. */
class Place(val x: Float, val y: Float, val scale: Float, val align: Al = Al.CENTER, val rot: Float = 0f)

/** How an analog clock looks. Sizes are in text sizes unless they say "fraction of the radius". */
class AnalogSpec(
    val radius: Float,
    val ring: Boolean,
    val ticks: Ticks,
    val numbers: DialNumbers,
    val numScale: Float,
    val hourLen: Float,          // fraction of the radius
    val minLen: Float,
    val hourW: Float,            // width in text sizes
    val minW: Float,
    val taper: Boolean,          // tapered, pointed hands instead of plain bars
    val hub: Boolean,            // a cap in the middle
    val fill: Boolean,           // a soft disc behind the dial
    val hand: HandStyle? = null, // null = TAPER if [taper], else BAR
    val innerRing: Boolean = false,   // a second, thinner ring just inside the first
) {
    val handStyle: HandStyle get() = hand ?: if (taper) HandStyle.TAPER else HandStyle.BAR
}

/** A clock layout. Choosing it also applies a few defaults (font, numerals, outlined minutes, dimmer minutes, a sample caption). */
class ClockStyle(
    val id: String,
    val name: String,
    val sizeMul: Float,
    val hour: Place,
    val minute: Place,
    val date: Place,
    val caption: Place,
    val sep: Sep = Sep.NONE,
    val sepX: Float = 0f,
    val sepY: Float = 0f,
    val dateFormat: String = "EEE, d MMM",
    val dateUpper: Boolean = false,
    val pill: Boolean = false,
    val spacing: Float = 0f,
    val font: String? = null,
    val numerals: Numerals? = null,
    val hourOutline: Boolean = false,
    val minuteOutline: Boolean = false,
    val minuteAlpha: Float = 1f,
    val defaultCaption: String? = null,
    val glow: Boolean = false,
    val ringR: Float = 0f,
    val ringY: Float = 0f,
    val analog: AnalogSpec? = null,
    val followNumerals: Boolean = false,   // the dial uses the chosen Number format (and its font) instead of fixed numerals
) {
    /** Extra captions start below the first one, one line apart; the person can move each one. */
    fun place(part: ClockPart): Place = when {
        part == ClockPart.HOUR -> hour
        part == ClockPart.MINUTE -> minute
        part == ClockPart.DATE -> date
        part == ClockPart.CAPTION -> caption
        part.captionIndex > 0 -> Place(caption.x, caption.y + part.captionIndex * caption.scale * 1.25f, caption.scale, caption.align, caption.rot)
        else -> hour                                      // FACE has no place of its own
    }

    /** The parts this style uses, plus the captions that were added. */
    fun partsFor(s: ClockSettings): List<ClockPart> = parts() + (1 until s.captionCount).mapNotNull { ClockPart.caption(it) }

    /** The parts this style actually uses (an analog dial has a face; a digital clock does not). */
    fun parts(): List<ClockPart> =
        if (analog != null) listOf(ClockPart.FACE, ClockPart.HOUR, ClockPart.MINUTE, ClockPart.DATE, ClockPart.CAPTION)
        else listOf(ClockPart.HOUR, ClockPart.MINUTE, ClockPart.DATE, ClockPart.CAPTION)
}

object ClockStyles {
    private const val BEBAS = "asset:fonts/BebasNeue-Regular.ttf"
    private const val ANTON = "asset:fonts/Anton-Regular.ttf"
    private const val PLAYFAIR = "asset:fonts/PlayfairDisplay.ttf"
    private val NO_PLACE = Place(0f, 0f, 1f)

    /** Digital clocks first, then analog dials. The number format (1 2 3, Arabic, Roman, Malayalam ...) is chosen separately and applies to every style. */
    val all: List<ClockStyle> = listOf(
        ClockStyle(
            id = "stack", name = "Stacked", sizeMul = 1.0f,
            hour = Place(0f, -0.05f, 1f), minute = Place(0f, 0.90f, 1f),
            date = Place(0f, -0.90f, 0.22f), caption = Place(0f, 1.40f, 0.22f),
        ),
        ClockStyle(
            id = "big", name = "Big", sizeMul = 1.0f, font = BEBAS, minuteAlpha = 0.65f,
            hour = Place(-0.03f, 0f, 1f, Al.RIGHT), minute = Place(0.03f, 0f, 1f, Al.LEFT),
            date = Place(0f, 0.34f, 0.17f), caption = Place(0f, 0.62f, 0.17f),
        ),
        ClockStyle(
            id = "tall", name = "Tall + date", sizeMul = 0.95f, font = ANTON,
            hour = Place(-0.16f, -0.05f, 1f), minute = Place(-0.16f, 0.88f, 1f),
            date = Place(0.62f, 0.42f, 0.20f, Al.CENTER, 90f), caption = Place(0f, 1.35f, 0.2f),
            dateFormat = "EEE", dateUpper = true, pill = true,
        ),
        ClockStyle(
            id = "poster", name = "Poster", sizeMul = 0.9f, font = ANTON, defaultCaption = "Good vibes",
            hour = Place(0f, -0.05f, 1f), minute = Place(0f, 0.92f, 1f),
            date = Place(0f, 1.38f, 0.2f), caption = Place(0f, 1.78f, 0.3f),
            dateFormat = "EEEE, d MMMM", dateUpper = true,
        ),
        ClockStyle(
            id = "spaced", name = "Spaced", sizeMul = 0.4f, font = PLAYFAIR, spacing = 0.45f,
            hour = Place(-0.6f, 0f, 1f, Al.RIGHT), minute = Place(0.6f, 0f, 1f, Al.LEFT),
            sep = Sep.BAR, sepX = 0f, sepY = -0.28f,
            date = Place(0f, -1.4f, 0.4f), caption = Place(0f, 1.4f, 0.4f),
            dateFormat = "EEEE", dateUpper = true,
        ),
        ClockStyle(
            id = "magazine", name = "Magazine", sizeMul = 0.5f, font = PLAYFAIR, defaultCaption = "Smile",
            hour = Place(-0.14f, 0f, 0.9f, Al.RIGHT), minute = Place(0.14f, 0f, 0.9f, Al.LEFT),
            sep = Sep.COLON, sepX = 0f, sepY = -0.02f,
            date = Place(0f, 0.75f, 0.45f), caption = Place(0f, -1.2f, 2.6f),
        ),
        ClockStyle(
            id = "badge", name = "Badge", sizeMul = 0.5f, ringR = 1.2f, ringY = -0.01f,
            hour = Place(0f, -0.12f, 1f), minute = Place(0f, 0.82f, 1f),
            date = Place(0f, 1.75f, 0.28f), caption = Place(0f, 2.15f, 0.28f),
        ),
        // ---- analog dials ----
        ClockStyle(
            id = "an_classic", name = "Classic dial", sizeMul = 1.0f, font = PLAYFAIR,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.50f, 0.15f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, true, Ticks.LINES, DialNumbers.QUARTERS, 0.26f, 0.5f, 0.78f, 0.085f, 0.055f, true, true, false),
        ),
        ClockStyle(
            id = "an_minimal", name = "Minimal dial", sizeMul = 1.0f, font = "sys:sans-serif-light",
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.45f, 0.13f), caption = Place(0f, 1.5f, 0.15f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, false, Ticks.DOTS, DialNumbers.NONE, 0.2f, 0.48f, 0.8f, 0.036f, 0.024f, false, true, false),
        ),
        ClockStyle(
            id = "an_modern", name = "Modern dial", sizeMul = 1.0f, font = "sys:sans-serif-medium",
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.55f, 0.14f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, false, Ticks.LINES, DialNumbers.NONE, 0.2f, 0.5f, 0.8f, 0.11f, 0.07f, false, true, true),
        ),
        ClockStyle(
            id = "an_numbers", name = "Numbers dial", sizeMul = 1.0f, font = "sys:sans-serif-medium", followNumerals = true,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.5f, 0.14f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.1f, true, Ticks.DOTS, DialNumbers.ALL, 0.28f, 0.45f, 0.72f, 0.06f, 0.04f, true, true, false),
        ),
        ClockStyle(
            id = "an_bars", name = "Bars dial", sizeMul = 1.0f, font = "sys:sans-serif-medium",
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.55f, 0.14f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, false, Ticks.BARS, DialNumbers.NONE, 0.2f, 0.46f, 0.78f, 0.1f, 0.065f, false, true, false),
        ),
        ClockStyle(
            id = "an_sport", name = "Sport dial", sizeMul = 1.0f, font = ANTON,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.52f, 0.14f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, true, Ticks.LINES, DialNumbers.QUARTERS, 0.26f, 0.5f, 0.8f, 0.1f, 0.07f, false, true, true, hand = HandStyle.SWORD),
        ),
        ClockStyle(
            id = "an_skeleton", name = "Skeleton dial", sizeMul = 1.0f, font = "sys:sans-serif-light", hourOutline = true, minuteOutline = true,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.5f, 0.13f), caption = Place(0f, 1.5f, 0.15f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, true, Ticks.DOTS, DialNumbers.NONE, 0.2f, 0.5f, 0.8f, 0.12f, 0.08f, true, true, false, innerRing = true),
        ),
        ClockStyle(
            id = "an_arrow", name = "Arrow dial", sizeMul = 1.0f, font = "sys:sans-serif-medium",
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.55f, 0.14f), caption = Place(0f, 1.55f, 0.16f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, false, Ticks.LINES, DialNumbers.NONE, 0.2f, 0.5f, 0.8f, 0.11f, 0.08f, false, true, false, hand = HandStyle.ARROW),
        ),
        ClockStyle(
            id = "an_quarters", name = "Quarters dial", sizeMul = 1.0f, font = "sys:sans-serif-thin",
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.5f, 0.13f), caption = Place(0f, 1.5f, 0.15f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.05f, false, Ticks.QUARTERS, DialNumbers.NONE, 0.2f, 0.46f, 0.78f, 0.03f, 0.022f, false, true, false),
        ),
        ClockStyle(
            id = "an_vintage", name = "Vintage dial", sizeMul = 1.0f, font = PLAYFAIR, followNumerals = true,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.52f, 0.13f), caption = Place(0f, 1.55f, 0.15f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.1f, true, Ticks.LINES, DialNumbers.ALL, 0.24f, 0.45f, 0.72f, 0.09f, 0.06f, false, true, false, hand = HandStyle.SWORD, innerRing = true),
        ),
        ClockStyle(
            id = "an_bold", name = "Bold numbers", sizeMul = 1.0f, font = "sys:sans-serif-black", followNumerals = true,
            hour = NO_PLACE, minute = NO_PLACE, date = Place(0f, 0.5f, 0.12f), caption = Place(0f, 1.55f, 0.15f),
            dateFormat = "EEE d", dateUpper = true,
            analog = AnalogSpec(1.1f, false, Ticks.NONE, DialNumbers.ALL, 0.36f, 0.42f, 0.66f, 0.07f, 0.05f, false, true, true),
        ),
    )

    fun byId(id: String): ClockStyle = all.firstOrNull { it.id == id } ?: all[0]

    private fun withAlpha(color: Int, a: Float): Int =
        (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    /**
     * Selecting a style also applies its defaults: font, number system, outlined or dimmer parts, a sample caption.
     * Per-element tweaks (size, offset, rotation, font) are reset so the new layout starts clean.
     * Colours and the show/hide choices are kept (only the minute's opacity follows the style).
     */
    fun apply(s: ClockSettings, st: ClockStyle): ClockSettings {
        var out = s.copy(style = st.id, spacing = 0f, stretchX = 1f, stretchY = 1f)
        st.font?.let { f -> out = out.copy(font = if (st.followNumerals) (s.numerals.suggestedFont ?: f) else f) }
        st.numerals?.let { out = out.copy(numerals = it) }
        for (p in ClockPart.values()) {
            out = out.withPart(p) { it.copy(font = null, scale = 1f, dx = 0f, dy = 0f, rot = 0f, spacing = 0f) }   // captions that do not exist stay untouched
        }
        out = out.withPart(ClockPart.HOUR) { it.copy(outline = st.hourOutline) }
        out = out.withPart(ClockPart.MINUTE) { it.copy(outline = st.minuteOutline, color = withAlpha(it.color, if (st.analog != null) 1f else st.minuteAlpha)) }
        if (st.defaultCaption != null && s.captionText.isBlank()) out = out.copy(captionText = st.defaultCaption)
        return out
    }
}
