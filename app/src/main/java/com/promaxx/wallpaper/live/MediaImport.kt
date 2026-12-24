package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Adds a GIF, animated WebP or short video as the animated background. The file is copied (never trusted by name), checked, its FIRST FRAME becomes
 * the photo (so the subject cut-out and the editor work as usual), and the original is kept next to it for the wallpaper to play.
 * Nothing is cut out of a video frame by frame: only that first frame is used.
 */
object MediaImport {
    class Outcome(val failed: String?, val image: ImportResult.Ok?, val kind: MediaOps.Kind?)

    private fun fail(m: String) = Outcome(m, null, null)

    suspend fun import(ctx: Context, uri: Uri, tolerance: Float, preferAi: Boolean): Outcome = withContext(Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "media_in.tmp")
        val posterFile = File(ctx.cacheDir, "media_poster.jpg")
        try {
            // 1. copy with a size limit, so a huge file cannot fill the storage
            var size = 0L
            val limit = MediaOps.MAX_VIDEO_BYTES
            val opened = ctx.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > limit) break
                        out.write(buf, 0, n)
                    }
                }
                true
            } ?: false
            if (!opened) return@withContext fail("Couldn't open that file.")
            if (size > limit) return@withContext fail("That file is too big (limit ${limit / (1024 * 1024)} MB).")

            // 2. what is it, really?
            val head = ByteArray(16)
            val got = tmp.inputStream().use { it.read(head) }
            val kind = MediaOps.sniff(if (got in 1..15) head.copyOf(got) else head) ?: return@withContext fail("That isn't a GIF, an animated WebP or a video.")

            // 3. details and the first frame
            var durationMs = 0L; var w = 0; var h = 0
            val posterUri: Uri
            if (kind.isVideo) {
                val r = MediaMetadataRetriever()
                var frame: Bitmap? = null
                try {
                    r.setDataSource(tmp.path)
                    if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") return@withContext fail("That file has no video in it.")
                    durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val bad = MediaOps.problem(kind, size, durationMs, w, h)
                    if (bad != null) return@withContext fail(bad)
                    frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@withContext fail("Couldn't read the first frame of that video.")
                    FileOps.writeAtomically(posterFile) { frame.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                } catch (e: Exception) {
                    return@withContext fail("Couldn't read that video (${e.javaClass.simpleName}).")
                } finally {
                    frame?.recycle()
                    try { r.release() } catch (e: Exception) { }
                }
                posterUri = Uri.fromFile(posterFile)
            } else {
                val bad = MediaOps.problem(kind, size, 0L, 0, 0)
                if (bad != null) return@withContext fail(bad)
                posterUri = Uri.fromFile(tmp)         // the picture decoder takes the first frame
            }

            // 4. the first frame becomes the photo (a new photo also removes any earlier animation)
            val r = importImage(ctx, posterUri, tolerance, preferAi)
            if (r is ImportResult.Failed) return@withContext fail(r.message)

            // 5. keep the animation next to it
            FileOps.writeAtomically(File(WallpaperStore.dir(ctx), kind.fileName)) { out -> tmp.inputStream().use { it.copyTo(out) } }
            WallpaperStore.bumpVersion(ctx)
            Outcome(null, r as ImportResult.Ok, kind)
        } catch (e: OutOfMemoryError) {
            fail("Not enough memory for that file. Close other apps and try again.")
        } catch (e: Exception) {
            fail("Couldn't add that file (${e.javaClass.simpleName}).")
        } finally {
            tmp.delete(); posterFile.delete()
        }
    }
}
