package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface ImportResult {
    /** [depth] = a subject cutout was made. [note] explains why not, if it wasn't. */
    data class Ok(val depth: Boolean, val note: String?, val coverage: Float?, val method: String, val layerId: String?) : ImportResult
    data class Failed(val message: String) : ImportResult
}

private const val MAX_SIDE = 2400   // longest side we keep; plenty for a phone screen, keeps memory low

/**
 * Decodes any image the system can read (jpg, png, webp, bmp, gif first frame, heic/avif where the OS supports it),
 * downscaled so it isn't huge in memory.
 */
fun decodeScaled(ctx: Context, uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val s = MAX_SIDE / longest.toFloat()
                dec.setTargetSize((info.size.width * s).roundToInt(), (info.size.height * s).roundToInt())
            }
        }
    }
    // Android 8.x: BitmapFactory. (EXIF rotation is not applied here.)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        ?: throw IllegalArgumentException("Unreadable image")
    val longest = max(bmp.width, bmp.height)
    if (longest <= MAX_SIDE) return bmp
    val s = MAX_SIDE / longest.toFloat()
    val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt(), (bmp.height * s).roundToInt(), true)
    if (scaled !== bmp) bmp.recycle()               // the big copy is no longer needed (it used to leak on Android 8)
    return scaled
}

private class Detection(val cut: Cutout?, val method: String, val note: String?)

/**
 * Solid-colour removal first (when the picture's edge is one colour), otherwise the AI model.
 * [marks] = the user's paint. It only narrows where to look; it is never traced.
 */
private fun detect(ctx: Context, bg: Bitmap, marks: Bitmap?, tolerance: Float, preferAi: Boolean): Detection {
    if (!preferAi) {
        try {
            val solid = SolidBackground.cutout(bg, tolerance, marks)
            if (solid != null) return Detection(solid, "solid-colour removal", null)
        } catch (e: OutOfMemoryError) {
            return Detection(null, "", "Not enough memory to cut this photo out. Close other apps and try again.")
        }
    }
    return try {
        SubjectSegmenter(ctx).use { seg -> Detection(seg.cutout(bg, marks), "the AI model", null) }
    } catch (e: OutOfMemoryError) {
        Detection(null, "", "Not enough memory to find the subject. Close other apps and try again.")
    } catch (e: Exception) {
        Detection(null, "", "AI model unavailable: ${e.message}")
    }
}

/** Imports one image: saves the background, clears old layers, detects the subject and saves it as the first layer. */
suspend fun importImage(ctx: Context, uri: Uri, tolerance: Float, preferAi: Boolean, keepMedia: Boolean = false): ImportResult =
    withContext(Dispatchers.Default) {
        val bg = try {
            decodeScaled(ctx, uri)
        } catch (e: Exception) {
            return@withContext ImportResult.Failed("Couldn't read this image (${e.javaClass.simpleName}).")
        }
        FileOps.writeAtomically(WallpaperStore.bgFile(ctx)) { bg.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        LayerStore.clear(ctx)
        if (!keepMedia) WallpaperStore.clearMedia(ctx)
        WallpaperStore.saveFit(ctx, ImageFit())
        val d = detect(ctx, bg, null, tolerance, preferAi)
        bg.recycle()
        val cut = d.cut
        if (cut == null) {
            return@withContext ImportResult.Ok(
                depth = false, coverage = null, method = d.method, layerId = null,
                note = d.note ?: "No clear subject found, so the clock sits on top of the image."
            )
        }
        val coverage = cut.coverage
        val id = LayerStore.addLayer(ctx, cut, null)
        ImportResult.Ok(depth = id != null, note = null, coverage = coverage, method = d.method, layerId = id)
    }

/**
 * Detects a subject on the current background and saves it as a layer.
 * [layerId] = re-detect that layer (using [marks], or the paint saved with it); null = add a new layer.
 */
suspend fun detectSubject(ctx: Context, marks: Bitmap?, tolerance: Float, preferAi: Boolean, layerId: String?): ImportResult =
    withContext(Dispatchers.Default) {
        val bgFile = WallpaperStore.bgFile(ctx)
        val bg = (if (bgFile.exists()) BitmapFactory.decodeFile(bgFile.path) else null)
            ?: return@withContext ImportResult.Failed("Pick an image first.")
        val saved = if (marks == null && layerId != null) LayerStore.loadMarks(ctx, layerId) else null
        val d = detect(ctx, bg, marks ?: saved, tolerance, preferAi)
        bg.recycle()
        saved?.recycle()
        val cut = d.cut
            ?: return@withContext ImportResult.Failed(
                d.note ?: "Couldn't find a subject there. Paint over more of it, change the tolerance, or try the AI model option."
            )
        val coverage = cut.coverage
        val id: String? = if (layerId == null) {
            LayerStore.addLayer(ctx, cut, marks)
        } else {
            if (LayerStore.replaceLayer(ctx, layerId, cut, marks)) layerId else null
        }
        if (id == null) {
            return@withContext ImportResult.Failed("Couldn't save the layer (limit is $MAX_LAYERS layers). Delete one first.")
        }
        ImportResult.Ok(depth = true, note = null, coverage = coverage, method = d.method, layerId = id)
    }

/** Turns a brush-edited mask into a cutout from the background and saves it as a new layer, or over [EditExport.targetId]. */
suspend fun applyEditedMask(ctx: Context, bg: Bitmap, edit: EditExport): ImportResult =
    withContext(Dispatchers.Default) {
        val coverage = edit.count / (edit.w * edit.h).toFloat()
        val cut = CutoutCompose.compose(bg, edit.alpha, edit.w, edit.h, Rect(0, 0, bg.width, bg.height), coverage)
            ?: return@withContext ImportResult.Failed("Nothing is selected in that layer. Hide it instead of erasing everything.")
        val target = edit.targetId
        val id: String? = if (target == null) LayerStore.addLayer(ctx, cut, null)
                          else if (LayerStore.replaceLayer(ctx, target, cut, null)) target else null
        if (id == null) {
            ImportResult.Failed("Couldn't save the layer (limit is $MAX_LAYERS layers). Delete one first.")
        } else {
            ImportResult.Ok(depth = true, note = null, coverage = coverage, method = "your brush", layerId = id)
        }
    }
