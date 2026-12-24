package com.promaxx.wallpaper.live

import android.content.Context

/** App-wide preferences (the Settings window). Photo-specific things live in [WallpaperStore]. */
object AppSettings {
    private fun p(c: Context) = WallpaperStore.prefs(c)

    fun fullscreen(c: Context) = p(c).getBoolean("fullscreen", true)
    fun setFullscreen(c: Context, v: Boolean) = p(c).edit().putBoolean("fullscreen", v).apply()

    fun haptics(c: Context) = p(c).getBoolean("haptics", true)
    fun setHaptics(c: Context, v: Boolean) = p(c).edit().putBoolean("haptics", v).apply()


    /** Pause GIF and video wallpapers (show the still picture) when the phone's battery saver is on or the battery is low. */
    fun batterySaver(c: Context) = p(c).getBoolean("batterySaver", true)
    fun setBatterySaver(c: Context, v: Boolean) = p(c).edit().putBoolean("batterySaver", v).apply()

    /** Saves the project to the library every 30 seconds while there are unsaved changes. */
    fun autoSave(c: Context) = p(c).getBoolean("autoSave", true)
    fun setAutoSave(c: Context, v: Boolean) = p(c).edit().putBoolean("autoSave", v).apply()

    /** The first-run tutorial has been shown (it can always be replayed from Settings). */
    fun tutorialSeen(c: Context) = p(c).getBoolean("tutorialSeen", false)
    fun setTutorialSeen(c: Context, v: Boolean) = p(c).edit().putBoolean("tutorialSeen", v).apply()

    // ---- updates and the GitHub star prompt ----
    fun updateCheck(c: Context) = p(c).getBoolean("updateCheck", true)
    fun setUpdateCheck(c: Context, v: Boolean) = p(c).edit().putBoolean("updateCheck", v).apply()
    fun lastUpdateCheck(c: Context) = p(c).getLong("lastUpdateCheck", 0L)
    fun setLastUpdateCheck(c: Context, v: Long) = p(c).edit().putLong("lastUpdateCheck", v).apply()
    fun skippedVersion(c: Context) = p(c).getString("skippedVersion", "") ?: ""
    fun setSkippedVersion(c: Context, v: String) = p(c).edit().putString("skippedVersion", v).apply()
    fun launchCount(c: Context) = p(c).getInt("launchCount", 0)
    fun firstLaunch(c: Context) = p(c).getLong("firstLaunch", 0L)
    fun starSnoozeUntil(c: Context) = p(c).getInt("starSnooze", 0)
    fun setStarSnoozeUntil(c: Context, v: Int) = p(c).edit().putInt("starSnooze", v).apply()
    fun starNever(c: Context) = p(c).getBoolean("starNever", false)
    fun setStarNever(c: Context, v: Boolean) = p(c).edit().putBoolean("starNever", v).apply()

    /** Counts this start of the app (and remembers the first one). */
    fun noteLaunch(c: Context) {
        val e = p(c).edit().putInt("launchCount", launchCount(c) + 1)
        if (firstLaunch(c) == 0L) e.putLong("firstLaunch", System.currentTimeMillis())
        e.apply()
    }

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
        p(c).edit().remove("fullscreen").remove("haptics").remove("skipIntro")
            .remove("alignGrid").remove("brushDp").remove("sheetStart").apply()
    }
}
