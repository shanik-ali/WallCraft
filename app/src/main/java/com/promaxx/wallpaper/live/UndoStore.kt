package com.promaxx.wallpaper.live

import android.content.Context
import java.io.File

/**
 * Undo / Redo for the whole of the current work: the clock settings, the photo alignment and the picture files (photo and layers).
 * A snapshot is the settings text plus a folder of HARD LINKS to the picture files, so it costs almost no space or time:
 * pictures are never modified in place (see [FileOps.writeAtomically]), so an old link keeps the old picture.
 * The history is bounded, lives in the cache folder and starts empty each time the app starts.
 */
class UndoStore(private val c: Context) {
    class Snapshot(val settingsJson: String, val fit: String, val dir: File, val files: String)

    private val base = File(c.cacheDir, "undo")
    private val history = History<Snapshot>(limit = 25)
    private val coalescer = Coalescer(900)
    private var counter = 0

    init { base.deleteRecursively(); base.mkdirs() }

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    private fun take(settingsJson: String, fit: String): Snapshot {
        val dir = File(base, "s${counter++}")
        LayerStore.linkAllTo(c, dir)
        return Snapshot(settingsJson, fit, dir, LayerStore.fingerprint(c))
    }

    private fun discard(list: List<Snapshot>) { list.forEach { it.dir.deleteRecursively() } }

    /**
     * Call BEFORE a change, with the state as it is now. [kind] groups quick successive changes ("settings", "fit") into one step;
     * "layers" (picture changes) is always its own step.
     */
    fun record(kind: String, settingsJson: String, fit: String, nowMs: Long) {
        val newStep = coalescer.isNewStep(kind, nowMs) || kind == "layers"
        if (!newStep) return
        discard(history.record(take(settingsJson, fit)))
    }

    /** The state to go back to, or null. [settingsJson]/[fit] are the current ones (kept for Redo). Call [release] when done with it. */
    fun undo(settingsJson: String, fit: String): Snapshot? {
        if (!history.canUndo) return null
        coalescer.reset()
        return history.undo(take(settingsJson, fit))
    }

    fun redo(settingsJson: String, fit: String): Snapshot? {
        if (!history.canRedo) return null
        coalescer.reset()
        return history.redo(take(settingsJson, fit))
    }

    /** Puts the picture files back as they were in [s]. Returns true if they were different (the scene must be reloaded). */
    fun restoreFiles(s: Snapshot): Boolean {
        if (s.files == LayerStore.fingerprint(c)) return false
        LayerStore.restoreFrom(c, s.dir)
        return true
    }

    fun release(s: Snapshot) { s.dir.deleteRecursively() }

    /** Forget everything (a different project was opened). */
    fun clear() { discard(history.clear()); coalescer.reset() }
}
