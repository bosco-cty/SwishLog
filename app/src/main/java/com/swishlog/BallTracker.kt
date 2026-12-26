package com.swishlog

import kotlin.math.abs
import kotlin.math.hypot

/** Notices which parts of the picture changed since the last frame, on a coarse grid. */
class MotionGrid(private val cells: Int = CELLS) {
    private var last: FloatArray? = null
    private val moved = BooleanArray(cells * cells)

    /** [brightness] is the mean of each cell, 0 to 255. Returns true if anything moved. */
    fun update(brightness: FloatArray): Boolean {
        val before = last
        for (i in moved.indices) moved[i] = before == null || abs(brightness[i] - before[i]) > THRESHOLD
        last = brightness.copyOf()
        return moved.any { it }
    }

    fun movedNear(x: Float, y: Float): Boolean {
        val col = (x * cells).toInt()
        val row = (y * cells).toInt()
        for (r in row - 1..row + 1) for (c in col - 1..col + 1) {
            if (r in 0 until cells && c in 0 until cells && moved[r * cells + c]) return true
        }
        return false
    }

    companion object {
        const val CELLS = 24
        private const val THRESHOLD = 5f
    }
}

/** Picks the one ball in play: the right size, moving, and close to where it was heading. */
class BallTracker(private val rimFraction: Float) {
    private var last: Candidate? = null
    private var lastMs = 0L

    fun pick(tMs: Long, candidates: List<Candidate>, motion: MotionGrid): Candidate? {
        val previous = last?.takeIf { tMs - lastMs <= MEMORY_MS }
        val chosen = candidates
            .filter { it.width / rimFraction in BALL_SIZES && motion.movedNear(it.x, it.y) }
            .maxByOrNull { c ->
                // Distance is in rim widths; a nearby weaker match beats a strong one across the picture.
                val jump = if (previous == null) 0f else hypot(c.x - previous.x, c.y - previous.y) / rimFraction
                c.score - 0.1f * jump
            }
        if (chosen != null) {
            last = chosen
            lastMs = tMs
        }
        return chosen
    }

    private companion object {
        const val MEMORY_MS = 300L
        /** A real ball is about half a rim wide; closer to the camera it looks bigger. */
        val BALL_SIZES = 0.25f..1.2f
    }
}
