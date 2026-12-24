package com.promaxx.wallpaper.live

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas

/**
 * Android 13 and older cannot run a different live wallpaper on the lock screen than on the home screen: choosing one service applies it to both.
 * What every phone does allow is a separate lock-screen PICTURE (public API, per screen). So for "Lock screen only" on those versions the lock
 * copy is drawn once into a picture and set as the lock screen only. It has no clock: a still picture cannot tick, and the lock screen shows its own.
 */
object LockStill {
    /** Call off the main thread. False when there is nothing to draw or the system refused. */
    fun apply(c: Context): Boolean {
        val scene = try { WallpaperStore.loadScene(c, live = LiveSlot.LOCK) } catch (e: Exception) { null } ?: return false
        var out: Bitmap? = null
        try {
            val bg = scene.bg ?: return false
            val (w, h) = ScreenInfo.portraitSize(c)
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val renderer = DepthClockRenderer { key -> FontStore.typeface(c, key) }
            val canvas = Canvas(out)
            val fit = WallpaperStore.liveFit(c, LiveSlot.LOCK)
            renderer.drawBackdrop(canvas, w, h, bg, fit)
            renderer.drawSubjectsOnly(canvas, w, h, bg, scene.items(), fit)
            WallpaperManager.getInstance(c).setBitmap(out, null, true, WallpaperManager.FLAG_LOCK)
            return true
        } catch (e: Exception) {
            return false
        } catch (e: OutOfMemoryError) {
            return false
        } finally {
            out?.recycle()
            scene.recycle()
        }
    }
}
