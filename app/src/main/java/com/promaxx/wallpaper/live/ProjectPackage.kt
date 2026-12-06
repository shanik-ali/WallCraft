package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exporting and importing a project as one ".wallcraft" file (a zip: the photo, the layers, the paint, the clock settings).
 * A file someone sends you is untrusted: see [ShareOps] for the rules, and [import] for how they are applied. Run both OFF the main thread.
 */
object ProjectPackage {
    sealed class Imported {
        class Ok(val id: String, val name: String, val note: String?) : Imported()
        class Failed(val message: String) : Imported()
    }

    private const val NOT_A_PROJECT = "That file isn't a project made by this app."
    private const val DAMAGED = "That project file is damaged."
    private const val TOO_BIG = "That project file is too big to open safely."

    /** Writes saved project [id] to [out] as a .wallcraft file. Returns false if the project is missing or incomplete. */
    fun write(c: Context, id: String, out: OutputStream): Boolean {
        val dir = ProjectStore.dirOf(c, id) ?: return false
        val files = dir.listFiles()?.filter { it.isFile && ShareOps.isAllowedEntry(it.name) && it.name != "manifest.json" } ?: return false
        if (files.none { it.name == "bg.jpg" }) return false
        val manifest = JSONObject().put("format", ShareOps.FORMAT).put("version", ShareOps.VERSION)
            .put("name", ProjectStore.name(c, id) ?: "Untitled").put("created", System.currentTimeMillis())
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (f in files.sortedBy { it.name }) {
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return true
    }

    /** Writes the project into the app's cache folder (for the share sheet). Returns the file, or null. */
    fun writeToCache(c: Context, id: String): File? {
        val name = ProjectStore.name(c, id) ?: return null
        val dir = File(c.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
        val file = PathSafe.resolve(dir, ShareOps.fileNameFor(name)) ?: return null
        val ok = file.outputStream().use { write(c, id, it) }
        if (!ok) { file.delete(); return null }
        return file
    }

    private fun imageOk(f: File, maxSide: Int = ShareOps.MAX_SIDE): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return ShareOps.imageSizeOk(o.outWidth, o.outHeight) && o.outWidth <= maxSide && o.outHeight <= maxSide
    }

    private fun json(f: File): JSONObject? = try { JSONObject(f.readText()) } catch (e: Exception) { null }

    /**
     * Unpacks [input] into a scratch folder, checks and rewrites everything in it, and only then makes it a new project.
     * Nothing from the file is trusted: unknown entries are skipped (never written), sizes are counted while unpacking,
     * pictures must have a sane size, layer ids and numbers are re-checked, and the sender's own fonts are replaced.
     * The current work and the other projects are never touched.
     */
    fun import(c: Context, input: InputStream): Imported {
        val staging = ProjectStore.newStaging(c)
        try {
            when (ShareOps.unpack(input, staging)) {
                ShareOps.Problem.DAMAGED -> return Imported.Failed(DAMAGED)
                ShareOps.Problem.TOO_BIG -> return Imported.Failed(TOO_BIG)
                null -> {}
            }

            val manifest = json(File(staging, "manifest.json")) ?: return Imported.Failed(NOT_A_PROJECT)
            if (manifest.optString("format") != ShareOps.FORMAT) return Imported.Failed(NOT_A_PROJECT)
            if (manifest.optInt("version", 0) > ShareOps.VERSION) return Imported.Failed("This project was made with a newer version of the app. Update the app and try again.")
            val name = ShareOps.cleanName(manifest.optString("name", ""), "Imported project")

            val bg = File(staging, "bg.jpg")
            if (!bg.exists() || !imageOk(bg)) return Imported.Failed(DAMAGED)
            val thumb = File(staging, "thumb.jpg")
            if (thumb.exists() && !imageOk(thumb, 2000)) thumb.delete()

            val pngs = HashSet<String>()
            staging.listFiles()?.forEach { f -> if (f.name.endsWith(".png")) { if (imageOk(f)) pngs.add(f.name) else f.delete() } }

            // layers.json is rebuilt from checked values only.
            val layersFile = File(staging, "layers.json")
            val kept = HashSet<String>()
            val lj = if (layersFile.exists()) json(layersFile) else null
            if (lj != null) {
                val la = lj.optJSONArray("layers") ?: JSONArray()
                val raw = ArrayList<ShareOps.RawLayer>()
                for (i in 0 until la.length()) {
                    val o = la.optJSONObject(i) ?: continue
                    raw.add(ShareOps.RawLayer(o.optString("id", ""), o.optString("name", ""), o.optBoolean("visible", true), o.optInt("x", 0), o.optInt("y", 0), o.optDouble("feather", 0.12).toFloat()))
                }
                val oa = lj.optJSONArray("order") ?: JSONArray()
                val order = (0 until oa.length()).map { oa.optString(it, "") }
                val clean = ShareOps.cleanLayers(raw, order, lj.optInt("next", raw.size + 1), pngs, MAX_LAYERS)
                val out = JSONObject().put("next", clean.next).put("order", JSONArray(clean.order))
                val arr = JSONArray()
                for (l in clean.layers) {
                    arr.put(JSONObject().put("id", l.id).put("name", l.name).put("visible", l.visible).put("x", l.x).put("y", l.y).put("feather", l.feather.toDouble()))
                    kept.add(l.id)
                }
                out.put("layers", arr)
                layersFile.writeText(out.toString())
            } else layersFile.delete()
            // pictures that no kept layer uses are thrown away
            staging.listFiles()?.forEach { f ->
                val m = Regex("(fg|marks)_(L[0-9]+)\\.png").matchEntire(f.name)
                if (m != null && m.groupValues[2] !in kept) f.delete()
            }

            var note: String? = null
            val clockFile = File(staging, "clock.json")
            if (clockFile.exists()) {
                val (settings, fonts) = ShareOps.stripUserFonts(ClockSettings.fromJson(clockFile.readText()))
                clockFile.writeText(settings.toJson())
                if (fonts > 0) note = (if (fonts == 1) "1 custom font the sender added" else "$fonts custom fonts the sender added") +
                    " couldn't be included (fonts have their own licences), so a standard font is used instead."
            }
            val fitFile = File(staging, "fit.txt")
            if (fitFile.exists()) {
                val fit = ShareOps.cleanFit(fitFile.readText())
                if (fit != null) fitFile.writeText(fit) else fitFile.delete()
            }

            val id = ProjectStore.adopt(c, staging, name) ?: return Imported.Failed(DAMAGED)
            return Imported.Ok(id, name, note)
        } catch (e: OutOfMemoryError) {
            return Imported.Failed("Not enough memory to open that file.")
        } catch (e: Exception) {
            return Imported.Failed(DAMAGED)
        } finally {
            staging.deleteRecursively()          // already gone after a successful import
        }
    }
}
