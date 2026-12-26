package com.swishlog

import org.junit.Assert.*
import org.junit.Test

class BallTrackerTest {
    private val still = FloatArray(MotionGrid.CELLS * MotionGrid.CELLS) { 100f }

    /** A grid where only the cell at column [col], row [row] changed. */
    private fun movedAt(col: Int, row: Int) = MotionGrid().apply {
        update(still)
        assertTrue(update(still.copyOf().also { it[row * MotionGrid.CELLS + col] = 140f }))
    }

    @Test fun nothingMoving() {
        val grid = MotionGrid()
        grid.update(still)
        assertFalse(grid.update(still.copyOf()))
    }

    @Test fun ignoresAStillBall() {
        val ball = Candidate(0.5f, 0.5f, 0.07f, 0.9f)
        assertNull(BallTracker(0.125f).pick(0, listOf(ball), movedAt(2, 2)))
        assertEquals(ball, BallTracker(0.125f).pick(0, listOf(ball), movedAt(12, 12)))
    }

    @Test fun ignoresThingsTheWrongSize() {
        val head = Candidate(0.5f, 0.5f, 0.3f, 0.9f)
        assertNull(BallTracker(0.125f).pick(0, listOf(head), movedAt(12, 12)))
    }

    @Test fun staysWithTheSameBall() {
        val tracker = BallTracker(0.125f)
        val everything = MotionGrid().apply { update(still) } // the first frame counts as all moving
        tracker.pick(0, listOf(Candidate(0.2f, 0.2f, 0.07f, 0.6f)), everything)
        val near = Candidate(0.23f, 0.2f, 0.07f, 0.5f)
        val far = Candidate(0.9f, 0.9f, 0.07f, 0.8f)
        assertEquals(near, tracker.pick(33, listOf(far, near), everything))
        assertEquals(far, tracker.pick(2000, listOf(far, near), everything))
    }
}
