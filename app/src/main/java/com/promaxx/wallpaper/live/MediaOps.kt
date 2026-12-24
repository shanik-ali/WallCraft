package com.promaxx.wallpaper.live

/** Pure helpers (no Android classes) for an animated background: a GIF / animated WebP picture, or a short video. */
object MediaOps {
    enum class Kind(val fileName: String) {
        GIF("bgmedia.gif"), WEBP("bgmedia.webp"), VIDEO("bgmedia.mp4");   // the .mp4 name is only a label: the player looks at the content
        val isVideo: Boolean get() = this == VIDEO
    }

    const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 60L * 1024 * 1024
    const val MAX_VIDEO_MS = 30_000L          // short clips only: they loop, and long ones cost battery and storage
    const val MAX_VIDEO_SIDE = 3840

    fun isMediaName(name: String): Boolean = Kind.values().any { it.fileName == name }
    fun kindOfName(name: String): Kind? = Kind.values().firstOrNull { it.fileName == name }

    /** Looks at the first bytes of a file. Null = not a picture or video this app animates. */
    fun sniff(head: ByteArray): Kind? {
        if (head.size >= 6 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte()) return Kind.GIF
        if (head.size >= 12 && head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() && head[10] == 'B'.code.toByte() && head[11] == 'P'.code.toByte()) return Kind.WEBP
        if (head.size >= 12 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()) return Kind.VIDEO   // mp4, mov, 3gp
        if (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()) return Kind.VIDEO               // webm, mkv
        return null
    }

    /** A message for the person when the file is too big, too long or too large; null when it is fine. For pictures pass durationMs = 0. */
    fun problem(kind: Kind, sizeBytes: Long, durationMs: Long, width: Int, height: Int): String? {
        if (sizeBytes <= 0L) return "That file is empty."
        if (kind.isVideo) {
            if (sizeBytes > MAX_VIDEO_BYTES) return "That video is too big (limit ${MAX_VIDEO_BYTES / (1024 * 1024)} MB). Use a shorter or smaller clip."
            if (durationMs <= 0L) return "Couldn't read that video."
            if (durationMs > MAX_VIDEO_MS) return "That video is too long (limit ${MAX_VIDEO_MS / 1000} seconds). Trim it to a short loop."
            if (width <= 0 || height <= 0) return "Couldn't read that video."
            if (maxOf(width, height) > MAX_VIDEO_SIDE) return "That video is larger than 4K. Use a smaller one."
        } else if (sizeBytes > MAX_IMAGE_BYTES) {
            return "That animation is too big (limit ${MAX_IMAGE_BYTES / (1024 * 1024)} MB)."
        }
        return null
    }

    /** Animated backgrounds are skipped to save battery when the system's battery saver is on, or the charge is at or under [thresholdPercent] and not charging. */
    fun saverActive(systemSaver: Boolean, batteryPercent: Int, charging: Boolean, userSwitch: Boolean, thresholdPercent: Int = 20): Boolean =
        userSwitch && (systemSaver || (batteryPercent in 0..thresholdPercent && !charging))
}
