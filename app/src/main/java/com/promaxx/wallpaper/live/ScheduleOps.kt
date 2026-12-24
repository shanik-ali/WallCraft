package com.promaxx.wallpaper.live

/** Pure helpers (no Android classes) for the night wallpaper and the layer cache of the live wallpaper. */
object ScheduleOps {
    const val DEFAULT_NIGHT_START = 20 * 60      // 20:00
    const val DEFAULT_NIGHT_END = 6 * 60         // 06:00

    fun clampMinute(m: Int): Int = m.coerceIn(0, 24 * 60 - 1)

    /** Is [minuteOfDay] inside the night, which runs from [start] up to (not including) [end] and may pass midnight? Equal times mean no night at all. */
    fun isNight(minuteOfDay: Int, start: Int, end: Int): Boolean {
        val m = clampMinute(minuteOfDay); val a = clampMinute(start); val b = clampMinute(end)
        if (a == b) return false
        return if (a < b) m in a until b else m >= a || m < b
    }

    /** "20:00" or "8:00 PM". */
    fun label(minute: Int, is24: Boolean): String {
        val m = clampMinute(minute); val h = m / 60; val mm = m % 60
        return if (is24) "%02d:%02d".format(h, mm) else "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, mm, if (h < 12) "AM" else "PM")
    }
}

/**
 * Which parts of the stack can be drawn once and kept as a picture. Items are numbered back to front; [isClock] tells which are clock parts.
 * Everything under the first clock part ([below]) and everything over the last one ([above]) never changes between minutes; the clock parts and the layers
 * stacked between them ([middleFrom] until [middleTo]) are drawn live. With no clock part at all, everything is [below].
 */
class CacheSplit(val belowCount: Int, val middleFrom: Int, val middleTo: Int, val aboveFrom: Int)

object CacheOps {
    fun split(isClock: List<Boolean>): CacheSplit {
        val first = isClock.indexOf(true)
        if (first < 0) return CacheSplit(isClock.size, isClock.size, isClock.size, isClock.size)
        val last = isClock.lastIndexOf(true)
        return CacheSplit(first, first, last + 1, last + 1)
    }
}
