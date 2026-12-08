package com.promaxx.wallpaper.live

/** Pure logic (no Android classes): keeps the stacking order complete and tidy. */
object OrderOps {
    /**
     * [order] runs back to front. The result holds every id in [layerIds] and every id in [clockIds] exactly once,
     * and nothing else. Missing clock parts are put where they belong: the dial right behind the other clock parts
     * (not on top of its own hands), an extra caption right after the caption before it, anything else on top.
     * An old single "clock" row is replaced by the separate parts.
     */
    fun normalize(order: List<String>, layerIds: List<String>, clockIds: List<String>, faceId: String, captionIds: List<String>): List<String> {
        val clockSet = clockIds.toSet()
        val layerSet = layerIds.toSet()
        val out = ArrayList<String>()
        for (id in order) {
            if (id == "clock") {
                for (cid in clockIds) if (cid !in out && cid !in order) out.add(cid)
            } else if ((id in clockSet || id in layerSet) && id !in out) {
                out.add(id)
            }
        }
        for (l in layerIds) if (l !in out) out.add(l)
        for (cid in clockIds) {
            if (cid in out) continue
            val ci = captionIds.indexOf(cid)
            if (ci > 0 && captionIds[ci - 1] in out) {
                out.add(out.indexOf(captionIds[ci - 1]) + 1, cid)
                continue
            }
            val firstClock = out.indexOfFirst { it in clockSet }
            if (cid == faceId && firstClock >= 0) out.add(firstClock, cid) else out.add(cid)
        }
        return out
    }

    /**
     * Moves [id] one step toward the front ([delta] > 0) or the back ([delta] < 0), jumping over ids in [skip]
     * (clock parts that are not in use, which have no row on screen, so a tap on ▲ always moves something you can see).
     */
    fun move(order: List<String>, id: String, delta: Int, skip: Set<String> = emptySet()): List<String> {
        val i = order.indexOf(id)
        if (i < 0 || delta == 0) return order
        val dir = if (delta > 0) 1 else -1
        var j = i + dir
        while (j in order.indices && order[j] in skip) j += dir
        if (j !in order.indices) return order
        val out = order.toMutableList()
        out.removeAt(i)
        out.add(j, id)
        return out
    }
}
