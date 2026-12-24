package com.promaxx.wallpaper.live

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

/**
 * Pure logic (no Android classes) for sharing projects as a ".wallcraft" file (a zip). A file someone sends you is UNTRUSTED,
 * so everything that comes out of it is checked here before it is allowed anywhere near the app's folders:
 * only a fixed list of file names is accepted (so a name like "../../x" can never be written), sizes are counted while reading
 * (a small zip that expands to gigabytes is stopped), layer ids and numbers are re-checked, and the sender's own fonts are never used.
 */
object ShareOps {
    const val EXTENSION = "wallcraft"
    const val FORMAT = "wallcraft-project"
    const val VERSION = 1

    const val MAX_ENTRIES = 40
    const val MAX_ENTRY_BYTES = 40L * 1024 * 1024          // one picture
    const val MAX_JSON_BYTES = 256L * 1024                  // settings and manifest
    const val MAX_TOTAL_BYTES = 150L * 1024 * 1024
    const val MAX_SIDE = 3200                               // pixels, longest side of any picture (the app itself keeps 2400)
    const val MAX_PIXELS = 8_500_000L                        // bigger pictures would not fit in memory when opened
    const val DEFAULT_FONT = "sys:sans-serif-medium"

    private val fixed = setOf("manifest.json", "layers.json", "clock.json", "fit.txt", "bg.jpg", "thumb.jpg")
    private val layerFile = Regex("(fg|marks)_L[0-9]{1,6}\\.png")
    private val layerId = Regex("L[0-9]{1,6}")

    /** Only these exact names are ever extracted from a package. */
    fun isAllowedEntry(name: String): Boolean = name in fixed || layerFile.matches(name)

    fun isLayerId(id: String): Boolean = layerId.matches(id)

    /** Largest allowed size for an entry, by its name. */
    fun entryLimit(name: String): Long = if (name.endsWith(".json") || name.endsWith(".txt")) MAX_JSON_BYTES else MAX_ENTRY_BYTES

    fun imageSizeOk(w: Int, h: Int): Boolean = w > 0 && h > 0 && w <= MAX_SIDE && h <= MAX_SIDE && w.toLong() * h <= MAX_PIXELS

    /** Counts entries and bytes while a package is being unpacked. */
    class Budget(private val maxEntries: Int = MAX_ENTRIES, private val maxTotal: Long = MAX_TOTAL_BYTES) {
        var entries = 0
            private set
        var total = 0L
            private set
        fun startEntry(): Boolean { entries++; return entries <= maxEntries }
        fun addBytes(n: Long): Boolean { total += n; return total <= maxTotal }
    }

    /** Copies at most [maxBytes] (and keeps the [budget]). Returns false the moment a limit is passed; the output is then incomplete. */
    fun copyLimited(input: InputStream, output: OutputStream, maxBytes: Long, budget: Budget): Boolean {
        val buf = ByteArray(32 * 1024)
        var count = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return true
            count += n
            if (count > maxBytes || !budget.addBytes(n.toLong())) return false
            output.write(buf, 0, n)
        }
    }

    /** A name for people: no control characters, no leading/trailing space, at most 60 characters. */
    fun cleanName(raw: String?, fallback: String): String {
        val s = (raw ?: "").filter { !it.isISOControl() }.trim().replace(Regex("\\s+"), " ")
        val cut = if (s.length > 60) s.take(60).trimEnd() else s
        return cut.ifBlank { fallback }
    }

    /** A safe file name (without the folder) for a project that is being exported. */
    fun fileNameFor(projectName: String): String {
        val base = projectName.map { if (it.isLetterOrDigit() && it.code < 128 || it == ' ' || it == '-' || it == '_') it else '_' }
            .joinToString("").trim().replace(Regex("\\s+"), "-").trim('_', '-').take(40)
        return (base.ifBlank { "wallcraft-project" }) + "." + EXTENSION
    }

    class RawLayer(val id: String, val name: String, val visible: Boolean, val x: Int, val y: Int, val feather: Float)
    class CleanLayers(val layers: List<RawLayer>, val order: List<String>, val next: Int)

    /**
     * Keeps only layers with a valid id whose picture ([filesPresent], e.g. "fg_L1.png") really arrived, at most [max] of them,
     * with every number brought into range. [next] is raised above every kept id so a new layer can never overwrite an imported one.
     */
    fun cleanLayers(layers: List<RawLayer>, order: List<String>, next: Int, filesPresent: Set<String>, max: Int): CleanLayers {
        val seen = HashSet<String>()
        val kept = ArrayList<RawLayer>()
        for (l in layers) {
            if (kept.size >= max) break
            if (!isLayerId(l.id) || !seen.add(l.id) || "fg_${l.id}.png" !in filesPresent) continue
            kept.add(RawLayer(l.id, cleanName(l.name, "Subject"), l.visible, l.x.coerceIn(0, MAX_SIDE), l.y.coerceIn(0, MAX_SIDE), l.feather.finiteOr(0.12f).coerceIn(0f, 1f)))
        }
        val ids = kept.map { it.id }.toSet()
        val clock = ClockPart.values().map { it.id }.toSet()
        val cleanOrder = order.filter { it in ids || it in clock }.distinct().take(64)
        val highest = kept.maxOfOrNull { it.id.substring(1).toInt() } ?: 0
        return CleanLayers(kept, cleanOrder, maxOf(next.coerceIn(1, 999_998), highest + 1))
    }

    /** "zoom,ox,oy" with every number finite and the zoom in range, or null when it is not usable. */
    fun cleanFit(text: String?): String? {
        val p = text?.split(",")?.map { it.trim().toFloatOrNull() ?: return null } ?: return null
        if (p.size != 3 || p.any { !it.isFinite() }) return null
        return "${p[0].coerceIn(1f, ViewMath.MAX_ZOOM)},${p[1].coerceIn(-5f, 5f)},${p[2].coerceIn(-5f, 5f)}"
    }

    /**
     * Fonts the sender added themselves ("user:...") are not in the package (fonts have their own licences), so they are
     * replaced: the clock's main font by a plain one, an element's own font by "same as clock". Returns the new settings and how many
     * different custom fonts were replaced. Bundled and system fonts stay.
     */
    fun stripUserFonts(s: ClockSettings): Pair<ClockSettings, Int> {
        val replaced = HashSet<String>()
        fun mainKey(k: String): String = if (k.startsWith("user:")) { replaced.add(k); DEFAULT_FONT } else k
        fun part(p: PartStyle): PartStyle {
            val f = p.font ?: return p
            return if (f.startsWith("user:")) { replaced.add(f); p.copy(font = null) } else p
        }
        val out = s.copy(
            font = mainKey(s.font),
            face = part(s.face), hour = part(s.hour), minute = part(s.minute), date = part(s.date), caption = part(s.caption),
            moreCaptions = s.moreCaptions.map { it.copy(style = part(it.style)) },
        )
        return out to replaced.size
    }

    enum class Problem { DAMAGED, TOO_BIG }

    private val discard = object : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    /**
     * Unpacks the zip in [input] into [into] (an empty scratch folder). Only [isAllowedEntry] names are written, each at most
     * [entryLimit] bytes, all together within the [Budget]. Entries that are not wanted are still read (to skip them) but counted,
     * so a zip bomb cannot keep the phone busy. Returns null when it worked, or what was wrong.
     */
    fun unpack(input: InputStream, into: File): Problem? {
        val budget = Budget()
        val seen = HashSet<String>()
        var every = 0
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (++every > 200) return Problem.DAMAGED
                if (e.isDirectory) continue
                val name = e.name
                val allowed = isAllowedEntry(name)
                if (allowed && !seen.add(name)) return Problem.DAMAGED
                if (allowed && !budget.startEntry()) return Problem.TOO_BIG
                val dest = if (allowed) PathSafe.resolve(into, name) else null
                val ok = if (dest != null) dest.outputStream().use { copyLimited(zip, it, entryLimit(name), budget) }
                         else copyLimited(zip, discard, MAX_ENTRY_BYTES, budget)
                if (!ok) return Problem.TOO_BIG
            }
        }
        return null
    }
}
