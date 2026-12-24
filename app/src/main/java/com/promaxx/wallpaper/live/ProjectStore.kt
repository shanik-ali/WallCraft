package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ProjectMeta(val id: String, val name: String, val modified: Long)

/**
 * The library: saved projects. A project is a folder with the photo, every layer (and the paint it was made with),
 * the clock settings and the photo alignment, plus a thumbnail. Opening one copies it back into the working folder.
 */
object ProjectStore {
    private fun root(c: Context) = File(c.filesDir, "projects").apply { mkdirs() }
    /** The folder of project [id], or null if [id] is not a plain name (it could be trying to reach outside the library). */
    private fun dirOrNull(c: Context, id: String): File? = PathSafe.resolve(root(c), id)
    private fun isProjectFile(name: String) = MediaOps.isMediaName(name) || name == "bg.jpg" || name == "layers.json" || name.startsWith("fg_") || name.startsWith("marks_")

    /** The folder of a saved project (for exporting), or null for an unsafe id. */
    internal fun dirOf(c: Context, id: String): File? = dirOrNull(c, id)

    /** An empty scratch folder for unpacking an imported file. It has no meta.json, so the library never lists it. */
    internal fun newStaging(c: Context): File = File(root(c), ".import").apply { deleteRecursively(); mkdirs() }

    /** Turns a fully checked staging folder into a new project called [name]. Returns its id, or null if that failed. */
    internal fun adopt(c: Context, staging: File, name: String): String? {
        val id = ProjectIds.next(root(c).list()?.toSet() ?: emptySet(), System.currentTimeMillis())
        val dest = dirOrNull(c, id) ?: return null
        if (!staging.renameTo(dest)) {
            staging.copyRecursively(dest, overwrite = true)
            staging.deleteRecursively()
        }
        writeMeta(dest, name)
        return id
    }

    fun thumbFile(c: Context, id: String): File = File(dirOrNull(c, id) ?: File(root(c), "_invalid"), "thumb.jpg")

    private fun readMeta(d: File): ProjectMeta? {
        val f = File(d, "meta.json")
        if (!f.exists()) return null
        return try {
            val o = JSONObject(f.readText())
            ProjectMeta(d.name, o.optString("name", "Untitled"), o.optLong("modified", 0L))
        } catch (e: Exception) { null }
    }

    private fun writeMeta(d: File, name: String) {
        File(d, "meta.json").writeText(JSONObject().put("name", name).put("modified", System.currentTimeMillis()).toString())
    }

    fun list(c: Context): List<ProjectMeta> =
        root(c).listFiles()?.filter { it.isDirectory }?.mapNotNull { readMeta(it) }?.sortedByDescending { it.modified } ?: emptyList()

    fun name(c: Context, id: String): String? = dirOrNull(c, id)?.let { readMeta(it) }?.name

    /** Saves the current work. [existingId] updates that project; null makes a new one. Returns the id. */
    fun save(c: Context, name: String, existingId: String?, thumb: Bitmap?): String {
        val known = root(c).list()?.toSet() ?: emptySet()
        val id = existingId?.takeIf { PathSafe.isSafeName(it) } ?: ProjectIds.next(known, System.currentTimeMillis())
        val d = (dirOrNull(c, id) ?: throw IllegalArgumentException("bad project id")).apply { mkdirs() }
        d.listFiles()?.forEach { if (isProjectFile(it.name)) it.delete() }
        // Held while copying so a layer operation on another thread cannot change the files half way through.
        synchronized(LayerStore) {
            WallpaperStore.dir(c).listFiles()?.forEach { f -> if (f.isFile && isProjectFile(f.name)) f.copyTo(File(d, f.name), overwrite = true) }
        }
        File(d, "clock.json").writeText(WallpaperStore.settings(c).toJson())
        val fit = WallpaperStore.fit(c)
        File(d, "fit.txt").writeText("${fit.zoom},${fit.ox},${fit.oy}")
        if (thumb != null) FileOutputStream(thumbFile(c, id)).use { thumb.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        writeMeta(d, name)
        return id
    }

    /** Loads a project as the current work. */
    fun open(c: Context, id: String): Boolean {
        val d = dirOrNull(c, id) ?: return false
        if (!File(d, "bg.jpg").exists()) return false
        LayerStore.clear(c)
        d.listFiles()?.forEach { f -> if (f.isFile && isProjectFile(f.name)) f.copyTo(File(WallpaperStore.dir(c), f.name), overwrite = true) }
        val clock = File(d, "clock.json")
        if (clock.exists()) WallpaperStore.save(c, ClockSettings.fromJson(clock.readText()))
        val fit = File(d, "fit.txt")
        if (fit.exists()) {
            try {
                val p = fit.readText().split(",")
                WallpaperStore.saveFit(c, ImageFit(p[0].toFloat(), p[1].toFloat(), p[2].toFloat()))
            } catch (e: Exception) { WallpaperStore.saveFit(c, ImageFit()) }
        } else WallpaperStore.saveFit(c, ImageFit())
        WallpaperStore.bumpVersion(c)
        return true
    }

    /** Empties the current work (photo and layers). The clock settings are kept. */
    fun startBlank(c: Context) {
        LayerStore.clear(c)
        WallpaperStore.bgFile(c).delete()
        WallpaperStore.saveFit(c, ImageFit())
        WallpaperStore.bumpVersion(c)
    }

    fun rename(c: Context, id: String, name: String) { dirOrNull(c, id)?.let { writeMeta(it, name) } }

    fun duplicate(c: Context, id: String): String? {
        val src = dirOrNull(c, id) ?: return null
        if (!src.exists()) return null
        val newId = ProjectIds.next(root(c).list()?.toSet() ?: emptySet(), System.currentTimeMillis())
        val dst = dirOrNull(c, newId) ?: return null
        src.copyRecursively(dst, overwrite = true)
        writeMeta(dst, (name(c, id) ?: "Untitled") + " copy")
        return newId
    }

    fun delete(c: Context, id: String) { dirOrNull(c, id)?.deleteRecursively() }

    fun deleteAll(c: Context) { root(c).listFiles()?.forEach { it.deleteRecursively() } }
}
