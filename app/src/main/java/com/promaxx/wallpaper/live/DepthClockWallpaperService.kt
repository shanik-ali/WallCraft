package com.promaxx.wallpaper.live

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.util.concurrent.Executors

/**
 * Live wallpaper: background, subject layers and clock, stacked in the order chosen in the app.
 * Draws with a plain Canvas (no OpenGL) so it is light and works on every device.
 * It only redraws once a minute or when the surface needs it. It reads the PUBLISHED copy only (see [WallpaperStore.publish]),
 * so editing in the app never changes, reloads or redraws it until the person taps Set / Update wallpaper.
 */
class DepthClockWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ClockEngine()

    private inner class ClockEngine : Engine() {
        private val ctx = this@DepthClockWallpaperService
        private val renderer = DepthClockRenderer { key -> FontStore.typeface(ctx, key) }
        private val handler = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private var scene: Scene? = null
        private var settings = ClockSettings()
        private var fit = ImageFit()
        private var destroyed = false

        private val ticker = object : Runnable {
            override fun run() { drawFrame(); scheduleNextMinute() }
        }

        // SharedPreferences holds listeners weakly, so this must stay a field.
        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "version") reloadScene()
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            WallpaperStore.livePrefs(ctx).registerOnSharedPreferenceChangeListener(prefsListener)
            reloadScene()
        }

        override fun onDestroy() {
            destroyed = true
            WallpaperStore.livePrefs(ctx).unregisterOnSharedPreferenceChangeListener(prefsListener)
            handler.removeCallbacksAndMessages(null)
            io.shutdownNow()
            scene?.recycle(); scene = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            handler.removeCallbacks(ticker)
            if (visible) { drawFrame(); scheduleNextMinute() }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            drawFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { drawFrame() }

        private fun scheduleNextMinute() {
            val now = System.currentTimeMillis()
            handler.postDelayed(ticker, 60_000L - now % 60_000L + 50L)   // just after the minute changes
        }

        private fun reloadScene() {
            io.execute {
                val loaded = try { WallpaperStore.ensureLive(ctx); WallpaperStore.loadScene(ctx, live = true) } catch (e: Exception) { null }
                val s = WallpaperStore.liveSettings(ctx)
                val f = WallpaperStore.liveFit(ctx)
                handler.post {
                    if (destroyed) { loaded?.recycle(); return@post }
                    val old = scene
                    scene = loaded
                    settings = s
                    fit = f
                    drawFrame()
                    old?.recycle()
                }
            }
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            val canvas = try { holder.lockCanvas() } catch (e: Exception) { null } ?: return
            try {
                val f = holder.surfaceFrame
                val sc = scene
                if (f.width() > 0 && f.height() > 0) {
                    renderer.draw(canvas, f.width(), f.height(), sc?.bg, sc?.items() ?: emptyList(),
                        settings, ClockFormatter.now(ctx), fit = fit)
                }
            } finally {
                // The surface can be destroyed while we were drawing; that is not an error worth crashing the wallpaper for.
                try { holder.unlockCanvasAndPost(canvas) } catch (e: IllegalStateException) { } catch (e: IllegalArgumentException) { }
            }
        }
    }
}
