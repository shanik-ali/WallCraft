import com.promaxx.wallpaper.live.CacheOps
import com.promaxx.wallpaper.live.ScheduleOps

var failed = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) failed++ }

fun main() {
    val s = ScheduleOps.DEFAULT_NIGHT_START; val e = ScheduleOps.DEFAULT_NIGHT_END
    check("night passes midnight", ScheduleOps.isNight(23 * 60, s, e) && ScheduleOps.isNight(0, s, e) && ScheduleOps.isNight(5 * 60 + 59, s, e))
    check("day is not night", !ScheduleOps.isNight(6 * 60, s, e) && !ScheduleOps.isNight(12 * 60, s, e) && !ScheduleOps.isNight(19 * 60 + 59, s, e))
    check("night starts exactly at the start", ScheduleOps.isNight(20 * 60, s, e))
    check("same times = no night", !ScheduleOps.isNight(0, 100, 100) && !ScheduleOps.isNight(100, 100, 100))
    check("night inside one day", ScheduleOps.isNight(13 * 60, 12 * 60, 14 * 60) && !ScheduleOps.isNight(14 * 60, 12 * 60, 14 * 60) && !ScheduleOps.isNight(11 * 60, 12 * 60, 14 * 60))
    check("junk minutes are clamped, never a crash", !ScheduleOps.isNight(-5, 100, 100) && ScheduleOps.isNight(5000, 20 * 60, 6 * 60) && ScheduleOps.clampMinute(-3) == 0 && ScheduleOps.clampMinute(99999) == 1439)
    check("24 hour label", ScheduleOps.label(20 * 60, true) == "20:00" && ScheduleOps.label(5, true) == "00:05")
    check("12 hour label", ScheduleOps.label(20 * 60, false) == "8:00 PM" && ScheduleOps.label(0, false) == "12:00 AM" && ScheduleOps.label(12 * 60 + 30, false) == "12:30 PM")

    // cache split: back to front, true = clock part
    var c = CacheOps.split(listOf(false, true, true, false))      // subject, clock, clock, subject
    check("subject under, clock, subject over", c.belowCount == 1 && c.middleFrom == 1 && c.middleTo == 3 && c.aboveFrom == 3)
    c = CacheOps.split(listOf(true, true, true))
    check("only clock parts", c.belowCount == 0 && c.middleFrom == 0 && c.middleTo == 3 && c.aboveFrom == 3)
    c = CacheOps.split(listOf(false, false))
    check("no clock: everything is cached", c.belowCount == 2 && c.middleFrom == 2 && c.middleTo == 2 && c.aboveFrom == 2)
    c = CacheOps.split(listOf(false, true, false, true, false))
    check("a layer between clock parts is drawn live", c.belowCount == 1 && c.middleFrom == 1 && c.middleTo == 4 && c.aboveFrom == 4)
    c = CacheOps.split(emptyList())
    check("empty stack", c.belowCount == 0 && c.aboveFrom == 0)
    println(if (failed == 0) "ALL PASSED" else "$failed FAILED")
    if (failed != 0) System.exit(1)
}
