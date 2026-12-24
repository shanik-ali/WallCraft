import com.promaxx.wallpaper.live.CaptionTokens
import com.promaxx.wallpaper.live.DateFormats
import com.promaxx.wallpaper.live.WeatherOps
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

var failed = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) failed++ }

fun main() {
    // ---- date formats ----
    val d = Date(1797033600000L)   // 12 Dec 2026, 00:00 UTC (a Saturday)
    fun fmt(id: String): String {
        val f = SimpleDateFormat(DateFormats.pattern(id, "EEE, d MMM"), Locale.US); f.timeZone = TimeZone.getTimeZone("UTC"); return f.format(d)
    }
    check("default id keeps the style's pattern", DateFormats.pattern("", "EEE d") == "EEE d")
    check("unknown id keeps the style's pattern", DateFormats.pattern("nope", "EEE d") == "EEE d")
    check("day then month", fmt("dmy_short") == "Sat, 12 Dec", fmt("dmy_short"))
    check("month then day", fmt("mdy_short") == "Sat, Dec 12", fmt("mdy_short"))
    check("long day first", fmt("dmy_long") == "Saturday, 12 December", fmt("dmy_long"))
    check("long month first", fmt("mdy_long") == "Saturday, December 12", fmt("mdy_long"))
    check("numeric day first", fmt("num_dmy") == "12/12/2026" && fmt("num_ymd") == "2026-12-12")
    check("short forms", fmt("d_m") == "12 Dec" && fmt("m_d") == "Dec 12" && fmt("num_dm") == "12/12" && fmt("weekday") == "Saturday")
    check("ids are unique", DateFormats.all.map { it.id }.toSet().size == DateFormats.all.size)
    check("every pattern is valid", DateFormats.all.filter { it.id.isNotEmpty() }.all { try { SimpleDateFormat(it.pattern, Locale.US).format(d); true } catch (e: Exception) { false } })
    // a day that tells day-first from month-first apart
    val d2 = Date(1797033600000L + 2L * 86400000L)   // 14 Dec
    val f = SimpleDateFormat(DateFormats.pattern("num_mdy", ""), Locale.US); f.timeZone = TimeZone.getTimeZone("UTC")
    val g = SimpleDateFormat(DateFormats.pattern("num_dmy", ""), Locale.US); g.timeZone = TimeZone.getTimeZone("UTC")
    check("US and day-first numeric differ", f.format(d2) == "12/14/2026" && g.format(d2) == "14/12/2026", f.format(d2) + " " + g.format(d2))

    // ---- caption tokens ----
    check("battery token", CaptionTokens.expand("Battery {battery}", 73, "") == "Battery 73%")
    check("token in any capitals", CaptionTokens.expand("{BATTERY} {Weather}", 5, "28°C") == "5% 28°C")
    check("unknown battery shows nothing", CaptionTokens.expand("[{battery}]", -1, "") == "[]")
    check("out-of-range battery shows nothing", CaptionTokens.expand("{battery}", 150, "") == "")
    check("text without tokens is unchanged", CaptionTokens.expand("Hello", 50, "x") == "Hello")
    check("two tokens", CaptionTokens.expand("{battery} | {weather}", 100, "Rain") == "100% | Rain")

    // ---- weather ----
    check("codes", WeatherOps.describe(0) == "Clear" && WeatherOps.describe(3) == "Cloudy" && WeatherOps.describe(63) == "Rain" && WeatherOps.describe(95) == "Thunderstorm" && WeatherOps.describe(999) == "")
    check("format", WeatherOps.format(28.4, 2) == "28°C Partly cloudy" && WeatherOps.format(-3.6, 71) == "-4°C Snow", WeatherOps.format(-3.6, 71))
    check("format with unknown code", WeatherOps.format(20.0, 123) == "20°C")
    check("nonsense temperature shows nothing", WeatherOps.format(Double.NaN, 0) == "" && WeatherOps.format(500.0, 0) == "" && WeatherOps.format(Double.POSITIVE_INFINITY, 0) == "")
    check("places", WeatherOps.validPlace(11.25, 75.78) && !WeatherOps.validPlace(91.0, 0.0) && !WeatherOps.validPlace(0.0, 181.0) && !WeatherOps.validPlace(Double.NaN, 0.0))
    val h = 60L * 60L * 1000L
    check("stale: never fetched", WeatherOps.isStale(1000L, 0L))
    check("fresh answer is reused", !WeatherOps.isStale(10 * h, 10 * h - 5 * 60 * 1000L))
    check("old answer is refreshed", WeatherOps.isStale(10 * h, 8 * h))
    check("clock jumped back counts as stale", WeatherOps.isStale(5 * h, 9 * h))
    check("only asks the network when a caption wants weather", WeatherOps.wanted(listOf("a", "Now {WEATHER}")) && !WeatherOps.wanted(listOf("a", "{battery}")) && !WeatherOps.wanted(emptyList()))

    println(if (failed == 0) "ALL PASSED" else "$failed FAILED")
    if (failed != 0) System.exit(1)
}
