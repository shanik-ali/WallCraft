package com.promaxx.wallpaper.live

import android.app.WallpaperManager
import android.content.SharedPreferences
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Live wallpaper: background, subject layers and clock, stacked in the order chosen in the app.
 * Draws with a plain Canvas (no OpenGL) so it is light and works on every device.
 *
 * Animated background (GIF / animated WebP / short video): plays only while the wallpaper is visible, never when the screen is off, and not at all
 * while the battery saver rule applies (then the still picture shows). A GIF is drawn into the same stack (clock and layers above it); a video plays on
 * its own surface through the hardware decoder, so it can only show the background for now ("Show only the background").
 *
 * Battery: nothing runs while the wallpaper is not visible; while visible it redraws once a minute, just after the minute changes.
 * The background and the layers under / over the clock are drawn once into pictures (the layer cache), so each minute only the clock parts are drawn.
 * It reads the PUBLISHED copy only (see [WallpaperStore.publish]), so editing in the app never changes it until the person sets / updates the wallpaper.
 *
 * Which copy: the home and the lock screen can show different projects. On Android 14+ each engine asks the system which screen it draws
 * (even when the phone applied one service to both screens); before that the service decides (this one = home, [LockClockWallpaperService] = lock).
 * With the night wallpaper switched on, the night copy replaces it during the night hours.
 */
open class DepthClockWallpaperService : WallpaperService() {

    /** The screen this service stands for when the system does not say (Android 13 and older, previews). */
    protected open val slot: LiveSlot = LiveSlot.HOME

    override fun onCreateEngine(): Engine = ClockEngine()

    /** Background and layers kept as pictures. [below] is opaque when it includes the photo, otherwise transparent (or null when empty). */
    private class LayerCache(val w: Int, val h: Int, val baked: Boolean, val below: Bitmap?, val above: Bitmap?, val middle: List<StackItem>) {
        fun recycle() { below?.recycle(); above?.recycle() }
    }

    private inner class ClockEngine : Engine() {
        private val ctx = this@DepthClockWallpaperService
        private val renderer = DepthClockRenderer { key -> FontStore.typeface(ctx, key) }
        private val handler = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private var scene: Scene? = null
        private var settings = ClockSettings()
        private var fit = ImageFit()
        private var destroyed = false

        private var loadedSlot: LiveSlot? = null
        private var loadedVersion = -1L
        private var loading = false
        private var reloadAgain = false

        private var cache: LayerCache? = null
        private var cacheFailedSize = 0L

        // ---- animated background ----
        private var visible = false
        private var mediaFile: File? = null
        private var runningFile: File? = null
        private var animation: AnimatedImageDrawable? = null
        private var player: MediaPlayer? = null
        private var videoMode = false                     // a MediaPlayer owns the surface: we must not draw on it
        private var animFrame: Bitmap? = null
        private var lastAnimDrawAt = 0L

        private val drawableCallback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                val now = SystemClock.uptimeMillis()
                if (now - lastAnimDrawAt >= 66L) { lastAnimDrawAt = now; drawFrame() }      // at most about 15 pictures a second
            }
            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { handler.postAtTime(what, who, `when`) }
            override fun unscheduleDrawable(who: Drawable, what: Runnable) { handler.removeCallbacks(what, who) }
        }

        private val ticker = object : Runnable {
            override fun run() { maybeReload(); applyMedia(); drawFrame(); refreshWeatherIfWanted(); scheduleNextMinute() }
        }

        // SharedPreferences holds listeners weakly, so this must stay a field.
        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> maybeReload() }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            for (s in LiveSlot.values()) WallpaperStore.livePrefs(ctx, s).registerOnSharedPreferenceChangeListener(prefsListener)
            WallpaperStore.schedulePrefsForListener(ctx).registerOnSharedPreferenceChangeListener(prefsListener)
            maybeReload()
        }

        override fun onDestroy() {
            destroyed = true
            for (s in LiveSlot.values()) WallpaperStore.livePrefs(ctx, s).unregisterOnSharedPreferenceChangeListener(prefsListener)
            WallpaperStore.schedulePrefsForListener(ctx).unregisterOnSharedPreferenceChangeListener(prefsListener)
            handler.removeCallbacksAndMessages(null)
            io.shutdownNow()
            stopMedia()
            animFrame?.recycle(); animFrame = null
            cache?.recycle(); cache = null
            scene?.recycle(); scene = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(ticker)                       // hidden = nothing scheduled, nothing running
            if (visible) { maybeReload(); applyMedia(); drawFrame(); refreshWeatherIfWanted(); scheduleNextMinute() }
            else stopMedia()                                      // screen off or another app in front: the animation stops completely
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            if (visible) applyMedia()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stopMedia()
            super.onSurfaceDestroyed(holder)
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

        // ---------------------------------------------------------------- which copy to show
        /** HOME or LOCK: what the system says this engine draws (Android 14+), otherwise what this service stands for. */
        private fun screenSlot(): LiveSlot {
            var s = slot
            if (Build.VERSION.SDK_INT >= 34 && !isPreview) {
                val flags = try { wallpaperFlags } catch (e: Exception) { 0 }
                val lock = flags and WallpaperManager.FLAG_LOCK != 0
                val system = flags and WallpaperManager.FLAG_SYSTEM != 0
                if (lock && !system) s = LiveSlot.LOCK else if (system) s = LiveSlot.HOME    // one engine for both screens draws the home copy
            }
            // A screen that has nothing of its own shows the other one's, rather than a black screen.
            if (!WallpaperStore.hasPublished(ctx, s)) {
                val other = if (s == LiveSlot.LOCK) LiveSlot.HOME else LiveSlot.LOCK
                if (WallpaperStore.hasPublished(ctx, other)) s = other
            }
            return s
        }

        private fun chooseSlot(): LiveSlot {
            val base = screenSlot()
            if (!WallpaperStore.scheduleEnabled(ctx)) return base
            val night = base.nightVariant
            if (!WallpaperStore.hasPublished(ctx, night)) return base
            val cal = Calendar.getInstance()
            val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            return if (ScheduleOps.isNight(minute, WallpaperStore.nightStart(ctx), WallpaperStore.nightEnd(ctx))) night else base
        }

        /** Loads the copy that should be showing now, if it is not the one already loaded (or it was published again). */
        private fun maybeReload() {
            if (destroyed) return
            val want = chooseSlot()
            val version = WallpaperStore.livePrefs(ctx, want).getLong("version", 0L)
            if (want == loadedSlot && version == loadedVersion) return
            if (loading) { reloadAgain = true; return }
            loading = true
            try {
                io.execute {
                    val loaded = try { WallpaperStore.ensureLive(ctx, want); WallpaperStore.loadScene(ctx, live = want) } catch (e: Exception) { null }
                    val s = WallpaperStore.liveSettings(ctx, want)
                    val f = WallpaperStore.liveFit(ctx, want)
                    val media = WallpaperStore.mediaFile(ctx, want)
                    handler.post {
                        loading = false
                        if (destroyed) { loaded?.recycle(); return@post }
                        val old = scene
                        stopMedia()                                  // whatever was playing belongs to the old copy
                        scene = loaded; settings = s; fit = f; mediaFile = media
                        loadedSlot = want; loadedVersion = version
                        cache?.recycle(); cache = null; cacheFailedSize = 0L
                        applyMedia()
                        drawFrame()
                        old?.recycle()
                        if (reloadAgain) { reloadAgain = false; maybeReload() }
                    }
                }
            } catch (e: RejectedExecutionException) { loading = false }      // destroyed meanwhile
        }

        // ---------------------------------------------------------------- animated background
        private fun saverOn(): Boolean {
            val pm = ctx.getSystemService(POWER_SERVICE) as? PowerManager
            return MediaOps.saverActive(pm?.isPowerSaveMode == true, ClockFormatter.batteryPercent(ctx), ClockFormatter.isCharging(ctx), AppSettings.batterySaver(ctx))
        }

        /** Starts or stops the animation so that it matches the situation now. Safe to call often: it does nothing when nothing changed. */
        private fun applyMedia() {
            if (destroyed) return
            val f = mediaFile
            val kind = f?.let { MediaOps.kindOfName(it.name) }
            val want = visible && f != null && kind != null && surfaceHolder.surface.isValid && !saverOn() && (!kind.isVideo || settings.plainBackground)
            val running = runningFile != null
            if (want && running && runningFile == f) return
            if (!want && !running) return
            stopMedia()
            if (!want || f == null || kind == null) return
            runningFile = f
            if (kind.isVideo) startVideo(f) else startAnimation(f)
        }

        private fun stopMedia() {
            runningFile = null
            animation?.let { it.stop(); it.callback = null }
            animation = null
            player?.let { try { it.setOnPreparedListener(null); it.setOnErrorListener(null); it.stop() } catch (e: Exception) { }; try { it.release() } catch (e: Exception) { } }
            player = null
            videoMode = false
        }

        private fun startAnimation(f: File) {
            try {
                val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > 1280) { val k = 1280f / longest; dec.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) }
                }
                if (d is AnimatedImageDrawable) {
                    d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    d.callback = drawableCallback
                    animation = d
                    d.start()
                } else { runningFile = null; mediaFile = null }      // a single picture: nothing to play (and no need to look again every minute)
            } catch (e: Exception) { runningFile = null; mediaFile = null } catch (e: OutOfMemoryError) { runningFile = null; mediaFile = null }
        }

        private fun startVideo(f: File) {
            drawFrame()                                      // the still picture first, so there is no black flash while the video starts
            try {
                val mp = MediaPlayer()
                player = mp
                mp.setDataSource(f.absolutePath)
                mp.setSurface(surfaceHolder.surface)
                mp.isLooping = true
                mp.setVolume(0f, 0f)                          // a wallpaper never makes sound
                mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                mp.setOnPreparedListener { p -> if (player === p && visible) p.start() }
                mp.setOnErrorListener { p, _, _ -> if (player === p) { stopMedia(); mediaFile = null; handler.post { drawFrame() } }; true }   // fall back to the still picture
                videoMode = true
                mp.prepareAsync()
            } catch (e: Exception) { stopMedia(); mediaFile = null }
        }

        /** The current picture of the GIF, drawn at the photo's size so the layers line up with it. */
        private fun animatedFrame(anim: AnimatedImageDrawable, bg: Bitmap): Bitmap? {
            var fr = animFrame
            if (fr == null || fr.width != bg.width || fr.height != bg.height) {
                fr?.recycle()
                fr = try { Bitmap.createBitmap(bg.width, bg.height, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) { null }
                animFrame = fr
            }
            if (fr == null) return null
            fr.eraseColor(Color.BLACK)
            anim.setBounds(0, 0, bg.width, bg.height)
            anim.draw(Canvas(fr))
            return fr
        }

        // ---------------------------------------------------------------- weather (only when a caption asks for {weather})
        private fun refreshWeatherIfWanted() {
            val texts = ArrayList<String>()
            for (p in ClockPart.values()) if (p.isCaption && (p.captionIndex == 0 || p.captionIndex - 1 in settings.moreCaptions.indices)) texts.add(settings.captionText(p))
            if (!WeatherOps.wanted(texts) || !WeatherStore.hasPlace(ctx)) return
            try {
                io.execute { if (WeatherStore.refreshIfNeeded(ctx)) handler.post { if (!destroyed) drawFrame() } }
            } catch (e: RejectedExecutionException) { }
        }

        // ---------------------------------------------------------------- drawing
        private fun buildCache(sc: Scene, bg: Bitmap, w: Int, h: Int, baked: Boolean): LayerCache {
            val items = sc.items()
            val sp = CacheOps.split(items.map { it is StackItem.Clock })
            val belowItems = items.subList(0, sp.belowCount)
            val middle = items.subList(sp.middleFrom, sp.middleTo).toList()
            val aboveItems = items.subList(sp.aboveFrom, items.size)
            var below: Bitmap? = null
            if (baked || belowItems.any { it is StackItem.Subject }) {       // with an animated background the photo is not baked in: only the layers under the clock
                below = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val bc = Canvas(below)
                if (baked) renderer.drawBackdrop(bc, w, h, bg, fit)
                renderer.drawSubjectsOnly(bc, w, h, bg, belowItems, fit)
            }
            var above: Bitmap? = null
            if (aboveItems.any { it is StackItem.Subject }) {
                above = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                renderer.drawSubjectsOnly(Canvas(above), w, h, bg, aboveItems, fit)
            }
            return LayerCache(w, h, baked, below, above, middle)
        }

        private fun cacheFor(sc: Scene, bg: Bitmap, w: Int, h: Int, baked: Boolean): LayerCache? {
            val c = cache
            if (c != null && c.w == w && c.h == h && c.baked == baked) return c
            c?.recycle(); cache = null
            val key = w.toLong() * 100000L + h
            if (cacheFailedSize == key) return null                      // not enough memory last time: draw everything live instead of retrying every minute
            return try { buildCache(sc, bg, w, h, baked).also { cache = it } } catch (e: OutOfMemoryError) { cacheFailedSize = key; null }
        }

        private fun drawFrame() {
            if (videoMode) return                                   // the video player owns the surface
            val holder = surfaceHolder
            val canvas = try { holder.lockCanvas() } catch (e: Exception) { null } ?: return
            try {
                val f = holder.surfaceFrame
                val w = f.width(); val h = f.height()
                if (w > 0 && h > 0) {
                    val sc = scene
                    val bg = sc?.bg
                    val t = ClockFormatter.now(ctx)
                    val anim = animation
                    if (sc == null || bg == null) {
                        renderer.draw(canvas, w, h, bg, sc?.items() ?: emptyList(), settings, t, fit = fit)          // no photo yet (or none to draw)
                    } else {
                        val shown = if (anim != null) animatedFrame(anim, bg) ?: bg else bg                         // the GIF's current picture, or the photo
                        if (settings.plainBackground) {
                            renderer.drawBackdrop(canvas, w, h, shown, fit)
                        } else {
                            val baked = anim == null
                            val cc = cacheFor(sc, bg, w, h, baked)
                            if (cc == null) {
                                renderer.drawBackdrop(canvas, w, h, shown, fit)                                     // out of memory for the cache: draw it all live
                                renderer.drawStack(canvas, w, h, bg, sc.items(), settings, t, fit)
                            } else {
                                if (baked) canvas.drawBitmap(cc.below ?: return, 0f, 0f, null)                     // photo + layers under the clock, already drawn
                                else { renderer.drawBackdrop(canvas, w, h, shown, fit); cc.below?.let { canvas.drawBitmap(it, 0f, 0f, null) } }
                                renderer.drawStack(canvas, w, h, bg, cc.middle, settings, t, fit)                   // the clock changes every minute
                                cc.above?.let { canvas.drawBitmap(it, 0f, 0f, null) }
                            }
                        }
                    }
                }
            } finally {
                // The surface can be destroyed while we were drawing; that is not an error worth crashing the wallpaper for.
                try { holder.unlockCanvasAndPost(canvas) } catch (e: IllegalStateException) { } catch (e: IllegalArgumentException) { }
            }
        }
    }
}

/** The same wallpaper, standing for the LOCK screen when the system does not say which screen an engine draws (Android 13 and older). */
class LockClockWallpaperService : DepthClockWallpaperService() {
    override val slot: LiveSlot = LiveSlot.LOCK
}
