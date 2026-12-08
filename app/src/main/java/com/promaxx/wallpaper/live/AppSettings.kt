package com.promaxx.wallpaper.live

import android.content.Context

/** App-wide preferences (the Settings window). Photo-specific things live in [WallpaperStore]. */
object AppSettings {
    private fun p(c: Context) = WallpaperStore.prefs(c)

    fun fullscreen(c: Context) = p(c).getBoolean("fullscreen", true)
    fun setFullscreen(c: Context, v: Boolean) = p(c).edit().putBoolean("fullscreen", v).apply()

    fun haptics(c: Context) = p(c).getBoolean("haptics", true)
    fun setHaptics(c: Context, v: Boolean) = p(c).edit().putBoolean("haptics", v).apply()

    fun liveBadge(c: Context) = p(c).getBoolean("liveBadge", true)
    fun setLiveBadge(c: Context, v: Boolean) = p(c).edit().putBoolean("liveBadge", v).apply()

    /** Saves the project to the library every 30 seconds while there are unsaved changes. */
    fun autoSave(c: Context) = p(c).getBoolean("autoSave", true)
    fun setAutoSave(c: Context, v: Boolean) = p(c).edit().putBoolean("autoSave", v).apply()

    /** The first-run tutorial has been shown (it can always be replayed from Settings). */
    fun tutorialSeen(c: Context) = p(c).getBoolean("tutorialSeen", false)
    fun setTutorialSeen(c: Context, v: Boolean) = p(c).edit().putBoolean("tutorialSeen", v).apply()

    fun skipIntro(c: Context) = p(c).getBoolean("skipIntro", false)
    fun setSkipIntro(c: Context, v: Boolean) = p(c).edit().putBoolean("skipIntro", v).apply()

    fun grid(c: Context) = p(c).getBoolean("alignGrid", true)
    fun setGrid(c: Context, v: Boolean) = p(c).edit().putBoolean("alignGrid", v).apply()

    fun brushDp(c: Context) = p(c).getFloat("brushDp", 24f)
    fun setBrushDp(c: Context, v: Float) = p(c).edit().putFloat("brushDp", v).apply()

    /** 0 = collapsed (tabs only), 1 = half, 2 = fully expanded. */
    fun sheetStart(c: Context) = p(c).getInt("sheetStart", 1)
    fun setSheetStart(c: Context, v: Int) = p(c).edit().putInt("sheetStart", v).apply()

    /** The library project the current work was last saved to (so "Save" updates it). */
    fun currentProject(c: Context): String? = p(c).getString("currentProject", null)
    fun setCurrentProject(c: Context, id: String?) = p(c).edit().putString("currentProject", id).apply()

    fun reset(c: Context) {
        p(c).edit().remove("fullscreen").remove("haptics").remove("liveBadge").remove("skipIntro")
            .remove("alignGrid").remove("brushDp").remove("sheetStart").apply()
    }
}
