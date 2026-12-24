package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * Fonts come from three places. Keys look like:
 *  sys:serif                       a font built into Android
 *  asset:fonts/BebasNeue-Regular.ttf   a font bundled with the app (open licences, see assets/font-licenses)
 *  user:MyFont.ttf                 a font file the user added
 */
object FontStore {
    private val cache = HashMap<String, Typeface>()

    private val system = listOf(
        "sans-serif" to "Sans", "sans-serif-medium" to "Sans medium", "sans-serif-light" to "Sans light",
        "sans-serif-thin" to "Sans thin", "sans-serif-black" to "Sans black", "sans-serif-condensed" to "Sans condensed",
        "serif" to "Serif", "monospace" to "Monospace", "casual" to "Casual", "cursive" to "Cursive",
    )

    private fun userDir(c: Context) = File(c.filesDir, "fonts").apply { mkdirs() }

    private fun pretty(file: String): String =
        file.substringBeforeLast('.').replace(Regex("[-_]Regular$"), "")
            .replace(Regex("([a-z])([A-Z])"), "$1 $2").replace(Regex("([A-Za-z])(\\d)"), "$1 $2").replace(Regex("[-_]"), " ")

    // Which script each bundled font is made for (by file name), so the picker can group them.
    private val arabic = setOf("Amiri-Regular", "ArefRuqaa-Regular", "ReemKufi", "Cairo", "Tajawal-Regular", "Lateef-Regular", "NotoNaskhArabic",
        "NotoKufiArabic", "Lalezar-Regular", "ElMessiri", "Rakkas-Regular", "Katibeh-Regular", "ScheherazadeNew-Regular")
    private val malayalam = setOf("Manjari-Regular", "NotoSansMalayalam", "NotoSerifMalayalam", "Chilanka-Regular", "Gayathri-Regular", "BalooChettan2")
    private val devanagari = setOf("YatraOne-Regular")
    private val roman = setOf("PlayfairDisplay", "DMSerifDisplay-Regular", "Cinzel", "CinzelDecorative-Bold", "Marcellus-Regular", "Forum-Regular",
        "AbrilFatface-Regular", "Limelight-Regular", "PoiretOne-Regular", "Gloock-Regular", "Bellefair-Regular")

    const val GROUP_BUILT_IN = "Built into Android"
    const val GROUP_ROMAN = "Roman letters and numerals"
    const val GROUP_DISPLAY = "Display"
    const val GROUP_ARABIC = "Arabic"
    const val GROUP_MALAYALAM = "Malayalam"
    const val GROUP_DEVANAGARI = "Devanagari"
    const val GROUP_YOURS = "Your own"

    /** A short line of sample text in the group's script, so a font can be judged by how it draws numbers and letters. */
    fun sample(group: String): String? = when (group) {
        GROUP_ARABIC -> "١٢:٣٠ الساعة"
        GROUP_MALAYALAM -> "൧൨:൩൦ സമയം"
        GROUP_DEVANAGARI -> "१२:३०"
        GROUP_ROMAN -> "XII · IX · VI"
        else -> null
    }

    private fun groupOfAsset(file: String): String {
        val stem = file.substringBeforeLast('.')
        return when (stem) {
            in arabic -> GROUP_ARABIC
            in malayalam -> GROUP_MALAYALAM
            in devanagari -> GROUP_DEVANAGARI
            in roman -> GROUP_ROMAN
            else -> GROUP_DISPLAY
        }
    }

    /** (key, label) for every font the user can pick. */
    fun options(c: Context): List<Pair<String, String>> = grouped(c).flatMap { it.second }

    /** The same fonts in groups: (group name, [(key, label)]). */
    fun grouped(c: Context): List<Pair<String, List<Pair<String, String>>>> {
        val by = LinkedHashMap<String, ArrayList<Pair<String, String>>>()
        fun add(g: String, key: String, label: String) { by.getOrPut(g) { ArrayList() }.add(key to label) }
        for ((name, label) in system) add(GROUP_BUILT_IN, "sys:$name", label)
        c.assets.list("fonts")?.filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }?.sorted()?.forEach {
            add(groupOfAsset(it), "asset:fonts/$it", pretty(it))
        }
        userDir(c).listFiles()?.sortedBy { it.name }?.forEach { add(GROUP_YOURS, "user:${it.name}", pretty(it.name)) }
        val order = listOf(GROUP_BUILT_IN, GROUP_ROMAN, GROUP_DISPLAY, GROUP_ARABIC, GROUP_MALAYALAM, GROUP_DEVANAGARI, GROUP_YOURS)
        return order.mapNotNull { g -> by[g]?.let { g to it } }
    }

    @Synchronized
    fun typeface(c: Context, key: String): Typeface = cache.getOrPut(key) {
        try {
            when {
                key.startsWith("sys:") -> Typeface.create(key.removePrefix("sys:"), Typeface.NORMAL)
                key.startsWith("asset:") -> Typeface.createFromAsset(c.assets, key.removePrefix("asset:"))
                key.startsWith("user:") -> {
                    // The name comes from saved settings: refuse anything that is not a plain file inside our fonts folder.
                    val f = PathSafe.resolve(userDir(c), key.removePrefix("user:"))
                    if (f != null && f.isFile) Typeface.createFromFile(f) else Typeface.DEFAULT_BOLD
                }
                else -> Typeface.DEFAULT_BOLD
            }
        } catch (e: Exception) {
            Typeface.DEFAULT_BOLD    // missing or broken font file: fall back instead of crashing
        }
    }

    class FontImport(val key: String?, val message: String?)

    /**
     * Copies a .ttf/.otf the user picked into the app. Slow for big or cloud-backed files, so call it OFF the main thread.
     * The file must start like a real font and be at most [FontCheck.MAX_BYTES]; anything else is thrown away.
     */
    fun importFont(c: Context, uri: Uri): FontImport {
        var name: String? = null
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0)
        }
        var fileName = (name ?: "font_${System.currentTimeMillis()}").replace(Regex("[^A-Za-z0-9._-]"), "_").replace("..", "_")
        if (!fileName.endsWith(".ttf", true) && !fileName.endsWith(".otf", true)) fileName += ".ttf"
        val dest = PathSafe.resolve(userDir(c), fileName) ?: return FontImport(null, "That file name can't be used.")
        return try {
            val input = c.contentResolver.openInputStream(uri) ?: return FontImport(null, "Couldn't open that file.")
            input.use { src ->
                val head = ByteArray(4)
                var got = 0
                while (got < 4) { val n = src.read(head, got, 4 - got); if (n < 0) break; got += n }
                if (got < 4 || !FontCheck.looksLikeFont(head)) return FontImport(null, "That file isn't a font (.ttf or .otf).")
                dest.outputStream().use { out ->
                    out.write(head)
                    var total = 4L
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > FontCheck.MAX_BYTES) {
                            out.close(); dest.delete()
                            return FontImport(null, "That font file is too big (the limit is ${FontCheck.MAX_BYTES / 1024 / 1024} MB).")
                        }
                        out.write(buf, 0, n)
                    }
                }
            }
            Typeface.createFromFile(dest)          // throws if it is not a real font
            synchronized(this) { cache.remove("user:$fileName") }
            FontImport("user:$fileName", null)
        } catch (e: Exception) {
            dest.delete()
            FontImport(null, "That file isn't a usable font.")
        }
    }
}
