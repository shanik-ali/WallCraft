package com.promaxx.wallpaper.live

/** Pure helpers for merging subject layers into one. No Android classes. */
object MergeOps {
    /** A layer's picture: top-left corner in the photo, and its size. */
    class Box(val x: Int, val y: Int, val w: Int, val h: Int)

    /** The smallest box that holds every box. */
    fun union(boxes: List<Box>): Box {
        val x0 = boxes.minOf { it.x }
        val y0 = boxes.minOf { it.y }
        val x1 = boxes.maxOf { it.x + it.w }
        val y1 = boxes.maxOf { it.y + it.h }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /** The stack after merging: the merged layer takes the place of the frontmost merged one; the others disappear. */
    fun mergedOrder(order: List<String>, merged: Set<String>, newId: String): List<String> {
        val front = order.indexOfLast { it in merged }
        if (front < 0) return order
        val out = ArrayList<String>()
        for ((i, id) in order.withIndex()) {
            if (i == front) out.add(newId) else if (id !in merged) out.add(id)
        }
        return out
    }

    /** A layer name that is never empty and never absurdly long. */
    fun cleanName(raw: String, fallback: String): String = raw.trim().take(24).ifBlank { fallback }
}
