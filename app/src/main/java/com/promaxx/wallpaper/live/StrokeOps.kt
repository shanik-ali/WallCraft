package com.promaxx.wallpaper.live

/**
 * Pure logic (no Android classes) behind "Undo takes back one brush stroke".
 *
 * While a stroke is painted, the editor copies the pixels it is about to change, one square TILE at a time (only tiles the stroke touches,
 * only once per stroke). So a stroke costs memory in proportion to the area it covered, not to the whole picture.
 */
object TileOps {
    const val TILE = 128

    fun cols(w: Int, tile: Int = TILE): Int = if (w <= 0 || tile <= 0) 0 else (w + tile - 1) / tile
    fun rows(h: Int, tile: Int = TILE): Int = cols(h, tile)

    /**
     * Indices (row * cols + col) of the tiles that the rectangle touches, clipped to a [w] x [h] picture.
     * An empty, inverted, NaN or fully outside rectangle gives an empty list (never a crash).
     */
    fun tilesFor(left: Float, top: Float, right: Float, bottom: Float, w: Int, h: Int, tile: Int = TILE): List<Int> {
        if (w <= 0 || h <= 0 || tile <= 0) return emptyList()
        if (left.isNaN() || top.isNaN() || right.isNaN() || bottom.isNaN()) return emptyList()
        val l = minOf(left, right); val r = maxOf(left, right)
        val t = minOf(top, bottom); val b = maxOf(top, bottom)
        if (r < 0f || b < 0f || l >= w || t >= h) return emptyList()
        val x0 = maxOf(Math.floor(l.toDouble()).toInt(), 0)
        val x1 = minOf(Math.floor(r.toDouble()).toInt(), w - 1)
        val y0 = maxOf(Math.floor(t.toDouble()).toInt(), 0)
        val y1 = minOf(Math.floor(b.toDouble()).toInt(), h - 1)
        val cols = cols(w, tile)
        val out = ArrayList<Int>()
        for (row in y0 / tile..y1 / tile) for (col in x0 / tile..x1 / tile) out.add(row * cols + col)
        return out
    }

    /** x, y, width, height (in pixels) of tile [index]; null if there is no such tile. Edge tiles are smaller. */
    fun rectOf(index: Int, w: Int, h: Int, tile: Int = TILE): IntArray? {
        val cols = cols(w, tile)
        val rows = rows(h, tile)
        if (index < 0 || cols == 0 || rows == 0 || index >= cols * rows) return null
        val x = (index % cols) * tile
        val y = (index / cols) * tile
        return intArrayOf(x, y, minOf(tile, w - x), minOf(tile, h - y))
    }
}

/**
 * The finished brush strokes of one editing session, newest last. [undo] / [redo] only move a stroke between the two lists;
 * the caller swaps the pixels. A new stroke clears what could be redone. Bounded by a count and a memory weight; the newest stroke is always kept.
 */
class StrokeStack<T>(private val maxWeight: Long, private val maxCount: Int = 100) {
    private class Entry<T>(val item: T, val weight: Long)
    private val undoList = ArrayList<Entry<T>>()
    private val redoList = ArrayList<Entry<T>>()

    val canUndo: Boolean get() = undoList.isNotEmpty()
    val canRedo: Boolean get() = redoList.isNotEmpty()
    val undoCount: Int get() = undoList.size
    val redoCount: Int get() = redoList.size

    /** Adds a finished stroke. Returns everything thrown away (the cleared redo list, the oldest strokes over the limits) so the caller can free it. */
    fun push(item: T, weight: Long): List<T> {
        val dropped = ArrayList<T>()
        redoList.forEach { dropped.add(it.item) }
        redoList.clear()
        undoList.add(Entry(item, maxOf(0L, weight)))
        while (undoList.size > 1 && (undoList.size > maxCount || undoList.sumOf { it.weight } > maxWeight)) dropped.add(undoList.removeAt(0).item)
        return dropped
    }

    /** The newest stroke, moved to the redo list. Null when there is nothing to undo. */
    fun undo(): T? {
        if (undoList.isEmpty()) return null
        val e = undoList.removeAt(undoList.size - 1)
        redoList.add(e)
        return e.item
    }

    fun redo(): T? {
        if (redoList.isEmpty()) return null
        val e = redoList.removeAt(redoList.size - 1)
        undoList.add(e)
        return e.item
    }

    /** Empties both lists and returns everything they held. */
    fun clear(): List<T> {
        val all = undoList.map { it.item } + redoList.map { it.item }
        undoList.clear(); redoList.clear()
        return all
    }
}
