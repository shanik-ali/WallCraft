package com.promaxx.wallpaper.live

import java.io.File
import java.io.OutputStream

/**
 * Pure logic (no Android classes) behind Undo / Redo.
 *
 * [record] stores the state BEFORE a change. [undo] hands back the last stored state (the caller passes the state it has right now,
 * which becomes the thing [redo] returns). Any new change clears what could be redone. The history is bounded: the oldest
 * entries fall off and are returned so the caller can delete what they hold (for example snapshot folders).
 */
class History<T>(private val limit: Int = 25) {
    private val undoList = ArrayList<T>()
    private val redoList = ArrayList<T>()

    val canUndo: Boolean get() = undoList.isNotEmpty()
    val canRedo: Boolean get() = redoList.isNotEmpty()
    val undoCount: Int get() = undoList.size
    val redoCount: Int get() = redoList.size

    /** Stores [before] as the next thing to undo to. Returns everything that was thrown away (a cleared redo list, entries over the limit). */
    fun record(before: T): List<T> {
        val dropped = ArrayList<T>(redoList)
        redoList.clear()
        undoList.add(before)
        while (undoList.size > limit) dropped.add(undoList.removeAt(0))
        return dropped
    }

    /** Takes the last state to go back to; [current] is kept for Redo. Null when there is nothing to undo. */
    fun undo(current: T): T? {
        if (undoList.isEmpty()) return null
        val prev = undoList.removeAt(undoList.size - 1)
        redoList.add(current)
        return prev
    }

    fun redo(current: T): T? {
        if (redoList.isEmpty()) return null
        val next = redoList.removeAt(redoList.size - 1)
        undoList.add(current)
        return next
    }

    /** Empties the history and returns everything it held. */
    fun clear(): List<T> {
        val all = undoList + redoList
        undoList.clear(); redoList.clear()
        return all
    }
}

/**
 * Decides when a change is a NEW undo step. A slider drag or a two-finger gesture produces dozens of changes a second:
 * they all belong to one step. A change of the same [kind] within [windowMs] of the previous one is part of the same step.
 */
class Coalescer(private val windowMs: Long = 900) {
    private var lastKind: String? = null
    private var lastAt = Long.MIN_VALUE

    fun isNewStep(kind: String, nowMs: Long): Boolean {
        val fresh = kind != lastKind || lastAt == Long.MIN_VALUE || nowMs - lastAt > windowMs || nowMs < lastAt
        lastKind = kind
        lastAt = nowMs
        return fresh
    }

    /** The next change starts a new step whatever it is (after an undo, or an operation that is always its own step). */
    fun reset() { lastKind = null; lastAt = Long.MIN_VALUE }
}

/** Plain file helpers that Undo relies on. */
object FileOps {
    /**
     * Writes [f] by writing a temporary file and renaming it over [f]. The old file is never modified in place, so a hard link to it
     * (which is how Undo keeps old pictures without copying them) keeps its old content.
     */
    fun writeAtomically(f: File, block: (OutputStream) -> Unit) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            tmp.outputStream().use { block(it) }
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("could not replace ${f.name}") }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
