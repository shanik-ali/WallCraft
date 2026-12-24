package com.promaxx.wallpaper.live

/** Opaque white / a warm orange, as plain ARGB numbers (this file has no Android classes). */
private const val WHITE = -1
private const val ORANGE = 0xFFFF5A1F.toInt()

fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

/**
 * Look of one clock part (hour, minute, date or a caption). Every part can be tuned on its own:
 * [font] null = the clock's font; [scale] multiplies its size; [dx]/[dy] move it (in text sizes); [rot] turns it (degrees).
 * [effect] is its surface look (metallic, neon ...); [color2] is the second colour some effects use; [strength] is 0..1.
 */
data class PartStyle(
    val color: Int = WHITE,
    val outline: Boolean = false,
    val visible: Boolean = true,
    val font: String? = null,
    val scale: Float = 1f,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rot: Float = 0f,
    val spacing: Float = 0f,
    val effect: Effect = Effect.SOLID,
    val color2: Int = ORANGE,
    val strength: Float = 0.6f,
)

/** A caption: its words and its look. */
data class Caption(val text: String = "", val style: PartStyle = PartStyle())

const val MAX_CAPTIONS = 5

/**
 * The whole clock. x/y = centre as a fraction of the screen, [size] = text size as a fraction of the screen height,
 * [stretchX]/[stretchY] stretch it independently, [style] picks the layout (see [ClockStyles]), [font] is a [FontStore] key.
 * Caption 1 is [caption] + [captionText]; captions 2..[MAX_CAPTIONS] are in [moreCaptions].
 */
data class ClockSettings(
    val x: Float = 0.5f,
    val y: Float = 0.26f,
    val size: Float = 0.12f,
    val rotation: Float = 0f,
    val stretchX: Float = 1f,
    val stretchY: Float = 1f,
    val style: String = "stack",
    val font: String = "sys:sans-serif-medium",
    val spacing: Float = 0f,           // extra letter spacing, in em
    val face: PartStyle = PartStyle(),     // the dial of an analog clock
    val hour: PartStyle = PartStyle(),
    val minute: PartStyle = PartStyle(),
    val date: PartStyle = PartStyle(),
    val caption: PartStyle = PartStyle(),
    val captionText: String = "",
    val numerals: Numerals = Numerals.WESTERN,   // which number system the clock and the date use
    val plainBackground: Boolean = false,        // show only the background: no clock, no cutout layers
    val dateFormat: String = "",               // a [DateFormats] id; empty = the clock style's own
    val moreCaptions: List<Caption> = emptyList(),
) {
    val captionCount: Int get() = 1 + moreCaptions.size

    fun part(p: ClockPart): PartStyle = when (p) {
        ClockPart.FACE -> face
        ClockPart.HOUR -> hour
        ClockPart.MINUTE -> minute
        ClockPart.DATE -> date
        ClockPart.CAPTION -> caption
        else -> moreCaptions.getOrNull(p.captionIndex - 1)?.style ?: PartStyle()
    }

    /** Changes one part. A caption that has not been added yet is left alone (see [addCaption]). */
    fun withPart(p: ClockPart, f: (PartStyle) -> PartStyle): ClockSettings = when (p) {
        ClockPart.FACE -> copy(face = f(face))
        ClockPart.HOUR -> copy(hour = f(hour))
        ClockPart.MINUTE -> copy(minute = f(minute))
        ClockPart.DATE -> copy(date = f(date))
        ClockPart.CAPTION -> copy(caption = f(caption))
        else -> {
            val i = p.captionIndex - 1
            if (i !in moreCaptions.indices) this
            else copy(moreCaptions = moreCaptions.mapIndexed { k, c -> if (k == i) c.copy(style = f(c.style)) else c })
        }
    }

    fun captionText(p: ClockPart): String = when {
        p == ClockPart.CAPTION -> captionText
        p.isCaption -> moreCaptions.getOrNull(p.captionIndex - 1)?.text ?: ""
        else -> ""
    }

    fun withCaptionText(p: ClockPart, text: String): ClockSettings = when {
        p == ClockPart.CAPTION -> copy(captionText = text)
        p.isCaption && p.captionIndex - 1 in moreCaptions.indices ->
            copy(moreCaptions = moreCaptions.mapIndexed { k, c -> if (k == p.captionIndex - 1) c.copy(text = text) else c })
        else -> this
    }

    /** A new caption after the last one. It starts with the first caption's look, moved back to its own place. */
    fun addCaption(): ClockSettings {
        if (captionCount >= MAX_CAPTIONS) return this
        val look = caption.copy(visible = true, dx = 0f, dy = 0f, rot = 0f)
        return copy(moreCaptions = moreCaptions + Caption("Caption ${captionCount + 1}", look))
    }

    /** Removes one caption (the ones after it move up). The last remaining caption cannot be removed. */
    fun removeCaption(p: ClockPart): ClockSettings {
        if (!p.isCaption || captionCount <= 1) return this
        val all = listOf(Caption(captionText, caption)) + moreCaptions
        val kept = all.filterIndexed { i, _ -> i != p.captionIndex }
        if (kept.size == all.size) return this
        return copy(captionText = kept[0].text, caption = kept[0].style, moreCaptions = kept.drop(1))
    }

    companion object
}

/** The ways the date can be written. An empty id keeps whatever the chosen clock style uses. Patterns are java.text.SimpleDateFormat patterns. */
class DateFormatOption(val id: String, val label: String, val pattern: String)

object DateFormats {
    val all: List<DateFormatOption> = listOf(
        DateFormatOption("", "Style default", ""),
        DateFormatOption("dmy_short", "Day, then month", "EEE, d MMM"),
        DateFormatOption("mdy_short", "Month, then day", "EEE, MMM d"),
        DateFormatOption("dmy_long", "Day, then month (long)", "EEEE, d MMMM"),
        DateFormatOption("mdy_long", "Month, then day (long)", "EEEE, MMMM d"),
        DateFormatOption("d_m", "12 Dec", "d MMM"),
        DateFormatOption("m_d", "Dec 12", "MMM d"),
        DateFormatOption("num_dmy", "12/12/2026", "dd/MM/yyyy"),
        DateFormatOption("num_mdy", "12/12/2026 (US)", "MM/dd/yyyy"),
        DateFormatOption("num_ymd", "2026-12-12", "yyyy-MM-dd"),
        DateFormatOption("num_dm", "12/12", "dd/MM"),
        DateFormatOption("num_md", "12/12 (US)", "MM/dd"),
        DateFormatOption("weekday", "Weekday only", "EEEE"),
    )

    /** The pattern to use: the chosen one, or [styleDefault] when nothing (or something unknown, e.g. from a newer file) is chosen. */
    fun pattern(id: String, styleDefault: String): String = all.firstOrNull { it.id == id && it.id.isNotEmpty() }?.pattern ?: styleDefault
}

/** Live values a caption can show. Written as {battery} inside a caption's text (any capitals). Unknown values show nothing, never a crash. */
object CaptionTokens {
    fun expand(text: String, batteryPercent: Int, weather: String): String {
        if ('{' !in text) return text
        val batt = if (batteryPercent in 0..100) "$batteryPercent%" else ""
        return text
            .replace("{battery}", batt, ignoreCase = true)
            .replace("{weather}", weather, ignoreCase = true)
    }
}
