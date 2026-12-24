package com.promaxx.wallpaper.live

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Everything that is drawn: the background, the subject layers, and the stacking order (which includes the clock). */
class Scene(val bg: Bitmap?, val bitmaps: Map<String, Bitmap>, val state: LayerState) {
    /** Back-to-front list of what to draw (hidden layers left out). */
    fun items(): List<StackItem> {
        val out = ArrayList<StackItem>()
        for (id in state.order) {
            val part = ClockPart.fromId(id)
            if (part != null) { out.add(StackItem.Clock(part)); continue }
            val layer = state.layers.firstOrNull { it.id == id } ?: continue
            val b = bitmaps[id] ?: continue
            if (layer.visible) out.add(StackItem.Subject(b, layer.x, layer.y))
        }
        return out
    }

    fun subject(id: String): StackItem.Subject? {
        val layer = state.layers.firstOrNull { it.id == id } ?: return null
        val b = bitmaps[id] ?: return null
        return StackItem.Subject(b, layer.x, layer.y)
    }

    fun recycle() {
        bg?.recycle()
        bitmaps.values.forEach { it.recycle() }
    }
}

/** Which screen a published (live) copy is for. HOME keeps the original folder and prefs names, so an already-set wallpaper keeps working. */
enum class LiveSlot(val suffix: String) {
    HOME(""), LOCK("_lock"),
    /** The copies shown at night instead of HOME / LOCK, when the night wallpaper is switched on (see [WallpaperStore.scheduleEnabled]). */
    HOME_NIGHT("_night"), LOCK_NIGHT("_lock_night");

    val isNight: Boolean get() = this == HOME_NIGHT || this == LOCK_NIGHT
    val isLock: Boolean get() = this == LOCK || this == LOCK_NIGHT
    val nightVariant: LiveSlot get() = if (isLock) LOCK_NIGHT else HOME_NIGHT
    val dayVariant: LiveSlot get() = if (isLock) LOCK else HOME
}

/**
 * Copies of the wallpaper exist on purpose:
 *  - the WORKING copy (what the app edits: prefs "depth_clock", folder "wallpaper"), and
 *  - one LIVE copy per screen (what the wallpaper services draw: prefs "depth_clock_live[_lock]", folder "wallpaper_live[_lock]").
 * A live copy only changes in [publish] / [publishProject], which run when the person sets a wallpaper.
 * So editing in the app never touches, reloads or redraws the real wallpaper, and the home and lock screens can show different projects.
 */
object WallpaperStore {
    private const val PREFS = "depth_clock"
    private const val LIVE_PREFS = "depth_clock_live"

    internal fun dir(c: Context) = File(c.filesDir, "wallpaper").apply { mkdirs() }
    internal fun liveDir(c: Context, slot: LiveSlot = LiveSlot.HOME) = File(c.filesDir, "wallpaper_live" + slot.suffix).apply { mkdirs() }
    /** Background, scaled for the screen. [live] = a published copy; null = the working copy. */
    fun bgFile(c: Context, live: LiveSlot? = null) = File(if (live != null) liveDir(c, live) else dir(c), "bg.jpg")

    fun livePrefs(c: Context, slot: LiveSlot = LiveSlot.HOME): SharedPreferences = c.getSharedPreferences(LIVE_PREFS + slot.suffix, Context.MODE_PRIVATE)
    fun liveSettings(c: Context, slot: LiveSlot = LiveSlot.HOME): ClockSettings = ClockSettings.fromJson(livePrefs(c, slot).getString("clock", null))
    fun liveFit(c: Context, slot: LiveSlot = LiveSlot.HOME): ImageFit = parseFit(livePrefs(c, slot).getString("fit", null))
    fun hasPublished(c: Context, slot: LiveSlot = LiveSlot.HOME) = livePrefs(c, slot).getBoolean("published", false)

    // ---- animated background (GIF / animated WebP / short video) ----
    /** The animated background file of the working copy ([live] = null) or of a published copy; null when there is none. */
    fun mediaFile(c: Context, live: LiveSlot? = null): File? {
        val d = if (live != null) liveDir(c, live) else dir(c)
        return MediaOps.Kind.values().map { File(d, it.fileName) }.firstOrNull { it.isFile && it.length() > 0L }
    }

    /** Removes the animated background (a new photo was picked, or the person removed it). */
    fun clearMedia(c: Context) {
        MediaOps.Kind.values().forEach { File(dir(c), it.fileName).delete() }
        bumpVersion(c)
    }

    // ---- night wallpaper: from [nightStart] to [nightEnd] each screen shows its *_NIGHT copy (if one was published) ----
    private fun schedulePrefs(c: Context): SharedPreferences = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)
    fun schedulePrefsForListener(c: Context): SharedPreferences = schedulePrefs(c)
    fun scheduleEnabled(c: Context): Boolean = schedulePrefs(c).getBoolean("enabled", false)
    fun nightStart(c: Context): Int = ScheduleOps.clampMinute(schedulePrefs(c).getInt("start", ScheduleOps.DEFAULT_NIGHT_START))
    fun nightEnd(c: Context): Int = ScheduleOps.clampMinute(schedulePrefs(c).getInt("end", ScheduleOps.DEFAULT_NIGHT_END))
    fun setSchedule(c: Context, enabled: Boolean, start: Int = nightStart(c), end: Int = nightEnd(c)) {
        schedulePrefs(c).edit().putBoolean("enabled", enabled).putInt("start", ScheduleOps.clampMinute(start)).putInt("end", ScheduleOps.clampMinute(end))
            .putLong("changed", System.nanoTime()).apply()      // "changed" makes the running wallpapers look again
    }

    private fun isWanted(name: String) = MediaOps.isMediaName(name) || name == "bg.jpg" || name == "layers.json" || (name.startsWith("fg_") && name.endsWith(".png"))

    /** Replaces the live copy of [slot] with the pictures in [src] and the given clock settings / alignment. */
    private fun copyToLive(c: Context, src: File, clockJson: String, fit: String?, slot: LiveSlot) {
        val dst = liveDir(c, slot)
        synchronized(LayerStore) {
            dst.listFiles()?.forEach { if (it.isFile) it.delete() }
            src.listFiles()?.forEach { f -> if (f.isFile && isWanted(f.name)) f.copyTo(File(dst, f.name), overwrite = true) }
        }
        livePrefs(c, slot).edit().putString("clock", clockJson).putString("fit", fit).putBoolean("published", true).apply()
    }

    /** Makes the real wallpaper of [slot] look like the editor does now. Call off the main thread. A running wallpaper reloads itself. */
    fun publish(c: Context, slot: LiveSlot = LiveSlot.HOME) {
        copyToLive(c, dir(c), settings(c).toJson(), prefs(c).getString("fit", null), slot)
        livePrefs(c, slot).edit().putLong("version", System.nanoTime()).apply()
    }

    /** Same, but from a project saved in the library (the editor is not touched). Returns false if the project is missing or unsafe. */
    fun publishProject(c: Context, projectId: String, slot: LiveSlot): Boolean {
        val d = ProjectStore.dirOf(c, projectId) ?: return false
        if (!File(d, "bg.jpg").exists()) return false
        val clock = File(d, "clock.json").takeIf { it.exists() }?.readText()?.let { ClockSettings.fromJson(it).toJson() } ?: ClockSettings().toJson()
        val fit = File(d, "fit.txt").takeIf { it.exists() }?.readText()?.let { fitToString(parseFit(it)) }
        copyToLive(c, d, clock, fit, slot)
        livePrefs(c, slot).edit().putLong("version", System.nanoTime()).apply()
        return true
    }

    /** First run after the update: if a home wallpaper was already set, keep showing what it showed (no reload is triggered). The lock slot has nothing to migrate. */
    fun ensureLive(c: Context, slot: LiveSlot = LiveSlot.HOME) {
        if (slot == LiveSlot.HOME && !hasPublished(c) && bgFile(c).exists()) copyToLive(c, dir(c), settings(c).toJson(), prefs(c).getString("fit", null), slot)
    }

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun settings(c: Context): ClockSettings = ClockSettings.fromJson(prefs(c).getString("clock", null))

    fun save(c: Context, s: ClockSettings) {
        prefs(c).edit().putString("clock", s.toJson()).apply()
    }

    /** How the photo is moved / zoomed inside the frame (see [ImageFit]). */
    fun fit(c: Context): ImageFit = parseFit(prefs(c).getString("fit", null))

    fun fitToString(f: ImageFit) = "${f.zoom},${f.ox},${f.oy}"

    fun parseFit(s: String?): ImageFit {
        if (s == null) return ImageFit()
        return try {
            val p = s.split(",")
            ImageFit(p[0].toFloat(), p[1].toFloat(), p[2].toFloat())
        } catch (e: Exception) {
            ImageFit()
        }
    }

    fun saveFit(c: Context, f: ImageFit) {
        prefs(c).edit().putString("fit", fitToString(f)).apply()
    }

    fun tolerance(c: Context) = prefs(c).getFloat("btol", 0.35f)
    fun preferAi(c: Context) = prefs(c).getBoolean("preferAi", false)
    fun saveDetection(c: Context, tolerance: Float, preferAi: Boolean) {
        prefs(c).edit().putFloat("btol", tolerance).putBoolean("preferAi", preferAi).apply()
    }

    /** Marks the WORKING copy as changed. The wallpaper service does not listen to this; see [publish]. */
    fun bumpVersion(c: Context) {
        prefs(c).edit().putLong("version", System.nanoTime()).apply()
    }

    /**
     * Fades the picture's opacity toward its edge, in place (see [FeatherOps]).
     * The pixels are read and written a band of rows at a time, so the whole picture is never held as ints twice.
     */
    fun applyFeather(bmp: Bitmap, radius: Int) {
        val w = bmp.width
        val h = bmp.height
        val band = maxOf(1, 262_144 / maxOf(1, w))                 // about a quarter of a megapixel per band
        val buf = IntArray(w * band)
        val a = ByteArray(w * h)
        var y = 0
        while (y < h) {
            val rows = minOf(band, h - y)
            bmp.getPixels(buf, 0, w, 0, y, w, rows)
            for (i in 0 until w * rows) a[y * w + i] = (buf[i] ushr 24).toByte()
            y += rows
        }
        val soft = FeatherOps.feather(a, w, h, radius)
        y = 0
        while (y < h) {
            val rows = minOf(band, h - y)
            bmp.getPixels(buf, 0, w, 0, y, w, rows)
            for (i in 0 until w * rows) buf[i] = ((soft[y * w + i].toInt() and 255) shl 24) or (buf[i] and 0x00FFFFFF)
            bmp.setPixels(buf, 0, w, 0, y, w, rows)
            y += rows
        }
    }

    /** Call off the main thread. [live] = a published copy (the wallpaper service); null = the working copy (the editor). */
    fun loadScene(c: Context, live: LiveSlot? = null): Scene {
        val state = LayerStore.load(c, live)
        val bg = bgFile(c, live).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        val bitmaps = HashMap<String, Bitmap>()
        val longSide = if (bg != null) maxOf(bg.width, bg.height) else 0
        for (l in state.layers) {
            val f = LayerStore.layerFile(c, l.id, live)
            if (!f.exists()) continue
            // Mutable, so the soft edge can be applied. The file itself keeps the sharp cutout; the fade is applied on load.
            val opts = BitmapFactory.Options().apply { inMutable = true }
            val bmp = BitmapFactory.decodeFile(f.path, opts) ?: continue
            val radius = FeatherOps.radiusFor(l.feather, longSide)
            if (radius >= 1) {
                // A phone with little memory shows this layer with a sharp edge instead of crashing.
                try { applyFeather(bmp, radius) } catch (e: OutOfMemoryError) { /* keep the sharp edge */ }
            }
            bitmaps[l.id] = bmp
        }
        return Scene(bg, bitmaps, state)
    }
}
