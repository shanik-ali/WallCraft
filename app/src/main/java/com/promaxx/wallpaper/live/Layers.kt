package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** The clock's parts (hour, minute, date, caption) take part in the stacking order like any subject layer. */
val CLOCK_IDS: List<String> = ClockPart.values().map { it.id }
val CAPTION_IDS: List<String> = ClockPart.values().filter { it.isCaption }.sortedBy { it.captionIndex }.map { it.id }
fun isClockId(id: String) = id in CLOCK_IDS
const val MAX_LAYERS = 8

/** [x],[y] = where the layer's (trimmed) picture sits in the background image. */
data class SubjectLayer(val id: String, val name: String, val visible: Boolean, val x: Int, val y: Int, val feather: Float = 0.12f)

/** [order] runs back to front. It holds every subject layer id plus every clock part id exactly once. The background is always at the very back. */
data class LayerState(val layers: List<SubjectLayer>, val order: List<String>, val next: Int)

/**
 * Saves each subject as its own picture so the stacking order (and the clock's place in it) can be changed freely.
 * Every public operation reads, changes and writes layers.json, and they are called from several threads
 * (the editor, a brush commit, a re-detect), so they are all @Synchronized: two quick taps can no longer overwrite each other.
 */
object LayerStore {
    private fun base(c: Context, live: LiveSlot?) = if (live != null) WallpaperStore.liveDir(c, live) else WallpaperStore.dir(c)
    private fun fgFile(c: Context, id: String, live: LiveSlot? = null) = File(base(c, live), "fg_$id.png")
    private fun marksFile(c: Context, id: String) = File(WallpaperStore.dir(c), "marks_$id.png")
    private fun stateFile(c: Context, live: LiveSlot? = null) = File(base(c, live), "layers.json")

    fun layerFile(c: Context, id: String, live: LiveSlot? = null) = fgFile(c, id, live)

    /** [live] = a published copy that a wallpaper draws; null = the working copy the app edits. */
    @Synchronized
    fun load(c: Context, live: LiveSlot? = null): LayerState {
        val f = stateFile(c, live)
        if (f.exists()) {
            try {
                val o = JSONObject(f.readText())
                val layers = ArrayList<SubjectLayer>()
                val la = o.getJSONArray("layers")
                for (i in 0 until la.length()) {
                    val l = la.getJSONObject(i)
                    layers.add(SubjectLayer(l.getString("id"), l.getString("name"), l.optBoolean("visible", true), l.optInt("x", 0), l.optInt("y", 0), l.optDouble("feather", 0.12).toFloat()))
                }
                val order = ArrayList<String>()
                val oa = o.getJSONArray("order")
                for (i in 0 until oa.length()) order.add(oa.getString(i))
                return normalize(LayerState(layers, order, o.optInt("next", layers.size + 1)))
            } catch (e: Exception) { /* fall through to an empty state */ }
        }
        return LayerState(emptyList(), CLOCK_IDS, 1)
    }

    private fun normalize(s: LayerState): LayerState =
        s.copy(order = OrderOps.normalize(s.order, s.layers.map { it.id }, CLOCK_IDS, ClockPart.FACE.id, CAPTION_IDS))

    private fun save(c: Context, s: LayerState) {
        val o = JSONObject()
        o.put("next", s.next)
        val la = JSONArray()
        for (l in s.layers) {
            la.put(JSONObject().put("id", l.id).put("name", l.name).put("visible", l.visible).put("x", l.x).put("y", l.y).put("feather", l.feather.toDouble()))
        }
        o.put("layers", la)
        o.put("order", JSONArray(s.order))
        writeAtomic(stateFile(c), o.toString())
        WallpaperStore.bumpVersion(c)
    }

    /** Writes to a temporary file first, so a crash half way never leaves a broken layers.json behind. */
    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    }

    // Written via a temporary file and a rename, never in place: Undo keeps old pictures as hard links, which must not change.
    private fun writePng(f: File, b: Bitmap) = FileOps.writeAtomically(f) { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    // ---- Undo support: the files that make up the current work, as cheap hard-linked snapshots ----
    private fun isWorkFile(n: String) = MediaOps.isMediaName(n) || n == "bg.jpg" || n == "layers.json" || (n.startsWith("fg_") && n.endsWith(".png")) || (n.startsWith("marks_") && n.endsWith(".png"))

    private fun link(from: File, to: File) {
        try { android.system.Os.link(from.path, to.path) } catch (e: Exception) { from.copyTo(to, overwrite = true) }
    }

    /** A short text that changes whenever any of the work files changes (name, size, time). */
    @Synchronized
    fun fingerprint(c: Context): String =
        WallpaperStore.dir(c).listFiles()?.filter { isWorkFile(it.name) }?.sortedBy { it.name }
            ?.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" } ?: ""

    /** Hard-links every work file into [dest] (no pixels are copied). */
    @Synchronized
    fun linkAllTo(c: Context, dest: File) {
        dest.mkdirs()
        WallpaperStore.dir(c).listFiles()?.filter { it.isFile && isWorkFile(it.name) }?.forEach { link(it, File(dest, it.name)) }
    }

    /** Makes the work files exactly the ones in [src] (a snapshot made by [linkAllTo]). */
    @Synchronized
    fun restoreFrom(c: Context, src: File) {
        val dir = WallpaperStore.dir(c)
        val keep = src.list()?.toSet() ?: emptySet()
        dir.listFiles()?.filter { isWorkFile(it.name) && it.name !in keep }?.forEach { it.delete() }
        src.listFiles()?.forEach { f -> val d = File(dir, f.name); d.delete(); link(f, d) }
        WallpaperStore.bumpVersion(c)
    }

    /** Removes every layer (a new background was picked). */
    @Synchronized
    fun clear(c: Context) {
        WallpaperStore.dir(c).listFiles()?.forEach { f ->
            if (f.name.startsWith("fg_") || f.name.startsWith("marks_") || f.name == "layers.json") f.delete()
        }
        WallpaperStore.bumpVersion(c)
    }

    /** Adds a layer on top. Returns its id, or null when [MAX_LAYERS] is reached. Recycles the cutout picture. */
    @Synchronized
    fun addLayer(c: Context, cut: Cutout, marks: Bitmap?): String? {
        val s = load(c)
        if (s.layers.size >= MAX_LAYERS) { cut.bitmap.recycle(); return null }
        val id = "L${s.next}"
        writePng(fgFile(c, id), cut.bitmap)
        if (marks != null) writePng(marksFile(c, id), marks)
        cut.bitmap.recycle()
        val layer = SubjectLayer(id, "Subject ${s.next}", true, cut.x, cut.y)
        save(c, s.copy(layers = s.layers + layer, order = s.order + id, next = s.next + 1))
        return id
    }

    /** Re-detected layer: same name and place in the stack, new picture. Recycles the cutout picture. */
    @Synchronized
    fun replaceLayer(c: Context, id: String, cut: Cutout, marks: Bitmap?): Boolean {
        val s = load(c)
        if (s.layers.none { it.id == id }) { cut.bitmap.recycle(); return false }
        writePng(fgFile(c, id), cut.bitmap)
        if (marks != null) writePng(marksFile(c, id), marks)
        cut.bitmap.recycle()
        save(c, s.copy(layers = s.layers.map { if (it.id == id) it.copy(x = cut.x, y = cut.y) else it }))
        return true
    }

    @Synchronized
    fun loadMarks(c: Context, id: String): Bitmap? =
        marksFile(c, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    @Synchronized
    fun remove(c: Context, id: String) {
        val s = load(c)
        fgFile(c, id).delete()
        marksFile(c, id).delete()
        save(c, s.copy(layers = s.layers.filter { it.id != id }, order = s.order.filter { it != id }))
    }

    /** [delta] +1 = one step towards the front, -1 = one step towards the back. Works for the clock too. */
    @Synchronized
    fun move(c: Context, id: String, delta: Int, skip: Set<String> = emptySet()) {
        val s = load(c)
        val order = OrderOps.move(s.order, id, delta, skip)
        if (order != s.order) save(c, s.copy(order = order))
    }

    /** Softness of the layer's edge, 0 (sharp) .. 1 (very soft). */
    @Synchronized
    fun setFeather(c: Context, id: String, value: Float) {
        val s = load(c)
        save(c, s.copy(layers = s.layers.map { if (it.id == id) it.copy(feather = value.coerceIn(0f, 1f)) else it }))
    }

    @Synchronized
    fun rename(c: Context, id: String, name: String) {
        val s = load(c)
        val old = s.layers.firstOrNull { it.id == id } ?: return
        save(c, s.copy(layers = s.layers.map { if (it.id == id) it.copy(name = MergeOps.cleanName(name, old.name)) else it }))
    }

    /**
     * Joins several subject layers into one picture (drawn back to front, so the stacking inside it is kept).
     * The new layer sits where the frontmost merged one was and takes its name and edge softness.
     * Returns the new layer's id, or null if fewer than two layers could be read. Call off the main thread.
     */
    @Synchronized
    fun merge(c: Context, ids: Collection<String>): String? {
        val s = load(c)
        val picked = s.order.filter { id -> id in ids && s.layers.any { it.id == id } }      // back to front
        if (picked.size < 2) return null
        val bitmaps = ArrayList<Pair<SubjectLayer, Bitmap>>()
        try {
            for (id in picked) {
                val layer = s.layers.first { it.id == id }
                val b = loadRaw(c, id) ?: continue
                bitmaps.add(layer to b)
            }
            if (bitmaps.size < 2) return null
            val box = MergeOps.union(bitmaps.map { (l, b) -> MergeOps.Box(l.x, l.y, b.width, b.height) })
            val out = Bitmap.createBitmap(box.w, box.h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            for ((l, b) in bitmaps) canvas.drawBitmap(b, (l.x - box.x).toFloat(), (l.y - box.y).toFloat(), null)
            val front = bitmaps.last().first
            val newId = "L${s.next}"
            writePng(fgFile(c, newId), out)
            out.recycle()
            val merged = bitmaps.map { it.first.id }.toSet()
            for (id in merged) { fgFile(c, id).delete(); marksFile(c, id).delete() }
            val layer = SubjectLayer(newId, front.name, bitmaps.any { it.first.visible }, box.x, box.y, front.feather)
            save(c, s.copy(layers = s.layers.filter { it.id !in merged } + layer, order = MergeOps.mergedOrder(s.order, merged, newId), next = s.next + 1))
            return newId
        } catch (e: OutOfMemoryError) {
            return null
        } finally {
            bitmaps.forEach { it.second.recycle() }
        }
    }

    /** The layer picture exactly as saved (sharp edge), for brush editing. */
    @Synchronized
    fun loadRaw(c: Context, id: String): Bitmap? =
        fgFile(c, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    @Synchronized
    fun setVisible(c: Context, id: String, visible: Boolean) {
        val s = load(c)
        save(c, s.copy(layers = s.layers.map { if (it.id == id) it.copy(visible = visible) else it }))
    }
}
