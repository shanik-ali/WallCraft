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

/**
 * Two copies of the wallpaper exist on purpose:
 *  - the WORKING copy (what the app edits: prefs "depth_clock", folder "wallpaper"), and
 *  - the LIVE copy (what the wallpaper service draws: prefs "depth_clock_live", folder "wallpaper_live").
 * The live copy only changes in [publish], which runs when the person taps Set / Update wallpaper.
 * So editing in the app never touches, reloads or redraws the real wallpaper.
 */
object WallpaperStore {
    private const val PREFS = "depth_clock"
    private const val LIVE_PREFS = "depth_clock_live"

    internal fun dir(c: Context) = File(c.filesDir, "wallpaper").apply { mkdirs() }
    internal fun liveDir(c: Context) = File(c.filesDir, "wallpaper_live").apply { mkdirs() }
    fun bgFile(c: Context, live: Boolean = false) = File(if (live) liveDir(c) else dir(c), "bg.jpg")   // background, scaled for the screen

    fun livePrefs(c: Context): SharedPreferences = c.getSharedPreferences(LIVE_PREFS, Context.MODE_PRIVATE)
    fun liveSettings(c: Context): ClockSettings = ClockSettings.fromJson(livePrefs(c).getString("clock", null))
    fun liveFit(c: Context): ImageFit = parseFit(livePrefs(c).getString("fit", null))
    fun hasPublished(c: Context) = livePrefs(c).getBoolean("published", false)

    private fun copyToLive(c: Context) {
        val dst = liveDir(c)
        dst.listFiles()?.forEach { if (it.isFile) it.delete() }
        dir(c).listFiles()?.forEach { f ->
            val wanted = f.isFile && (f.name == "bg.jpg" || f.name == "layers.json" || (f.name.startsWith("fg_") && f.name.endsWith(".png")))
            if (wanted) f.copyTo(File(dst, f.name), overwrite = true)
        }
        livePrefs(c).edit().putString("clock", settings(c).toJson()).putString("fit", prefs(c).getString("fit", null)).putBoolean("published", true).apply()
    }

    /** Makes the real wallpaper look like the editor does now. Call off the main thread. A running wallpaper reloads itself. */
    fun publish(c: Context) {
        copyToLive(c)
        livePrefs(c).edit().putLong("version", System.nanoTime()).apply()
    }

    /** First run after the update: if a wallpaper was already set, keep showing what it showed (no reload is triggered). */
    fun ensureLive(c: Context) {
        if (!hasPublished(c) && bgFile(c).exists()) copyToLive(c)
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

    /** Call off the main thread. [live] = the published copy (the wallpaper service); otherwise the working copy (the editor). */
    fun loadScene(c: Context, live: Boolean = false): Scene {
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
