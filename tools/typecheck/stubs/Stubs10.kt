package com.promaxx.wallpaper.live
import android.content.Context
import android.graphics.Bitmap
import java.io.Closeable
class SubjectSegmenter(context: Context, modelAsset: String = "segmenter.tflite") : Closeable {
    fun cutout(bg: Bitmap, marks: Bitmap?): Cutout? = null
    override fun close() {}
}
