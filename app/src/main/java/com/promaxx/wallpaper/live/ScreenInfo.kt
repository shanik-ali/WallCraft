package com.promaxx.wallpaper.live

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

object ScreenInfo {
    /**
     * Height / width of the WHOLE physical screen in portrait, system bars included. That is the shape a wallpaper is drawn onto,
     * so the preview uses it. (Resources.displayMetrics can leave out the navigation bar, which made the preview the wrong shape.)
     */
    @Suppress("DEPRECATION")
    fun aspect(c: Context): Float {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val w: Int
        val h: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            w = b.width(); h = b.height()
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            w = dm.widthPixels; h = dm.heightPixels
        }
        return max(w, h).toFloat() / min(w, h).toFloat()
    }

    /** Width and height in pixels of the whole screen in portrait (width <= height). */
    @Suppress("DEPRECATION")
    fun portraitSize(c: Context): Pair<Int, Int> {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val w: Int
        val h: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            w = b.width(); h = b.height()
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            w = dm.widthPixels; h = dm.heightPixels
        }
        return min(w, h) to max(w, h)
    }
}
