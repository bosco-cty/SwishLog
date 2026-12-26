package com.swishlog

import kotlin.math.abs
import kotlin.math.min

/** The rim as the player marked it: the two ends of the line the ball must fall through. */
class Rim(a: Pt, b: Pt) {
    val left = if (a.x <= b.x) a else b
    val right = if (a.x <= b.x) b else a
    val width = right.x - left.x

    init {
        require(width > 0f) { "The rim needs two different points" }
    }

    /** 0 at the left edge, 1 at the right edge. */
    fun along(x: Float) = (x - left.x) / width

    /** Height above the rim line, in rim widths, so it works at any camera distance. */
    fun above(x: Float, y: Float) = (left.y + along(x) * (right.y - left.y) - y) / width
}

/**
 * Turns ball positions into makes and misses.
 *
 * A shot is a ball that rises above the rim line and comes back down near the hoop. Where it
 * crosses the line decides make or miss. Close calls and gaps in tracking are marked unsure.
 *
 * Known limit: one camera has no depth, so a ball falling in front of or behind the rim can
 * look like a make.
 */
class ShotDetector(private val rim: Rim) {
    private enum class Phase { WAITING, ABOVE, CROSSED }

    private var phase = Phase.WAITING
    private var peak = 0f
    private var crossedAt = 0f
    private var crossedMs = 0L
    private var crossingGapMs = 0L
    private val path = ArrayDeque<BallSample>()

    /** True while the ball is up near the rim, when every frame matters for the call. */
    fun needsEveryFrame(tMs: Long): Boolean {
        val last = path.lastOrNull() ?: return false
        return phase != Phase.WAITING && tMs - last.tMs < 500 && rim.above(last.x, last.y) < CLOSE_ABOVE
    }

    /** Feed samples in time order. Returns a shot when one has just been decided. */
    fun add(sample: BallSample): Shot? {
        val previous = path.lastOrNull()
        val gap = if (previous == null) 0L else sample.tMs - previous.tMs
        val lost = if (gap > LOST_MS) finish() else null

        val before = path.lastOrNull()
        path.addLast(sample)
        val height = rim.above(sample.x, sample.y)

        when (phase) {
            Phase.WAITING -> {
                while (sample.tMs - path.first().tMs > RUN_UP_MS) path.removeFirst()
                if (height > 0f) {
                    phase = Phase.ABOVE
                    peak = height
                }
            }
            Phase.ABOVE -> {
                peak = maxOf(peak, height)
                if (height <= 0f && before != null) {
                    val heightBefore = rim.above(before.x, before.y)
                    val part = heightBefore / (heightBefore - height)
                    crossedAt = rim.along(before.x + part * (sample.x - before.x))
                    crossedMs = sample.tMs
                    crossingGapMs = gap
                    if (peak < MIN_PEAK || crossedAt !in NEAR_HOOP) reset() else phase = Phase.CROSSED
                }
            }
            // Popped back up: it is still rattling on the rim.
            Phase.CROSSED -> if (height > BOUNCE_BACK) phase = Phase.ABOVE
        }

        val decided = when {
            phase != Phase.CROSSED -> null
            height <= -SETTLED_DEPTH -> decide(rim.along(sample.x))
            sample.tMs - crossedMs > SETTLE_MS -> decide(null)
            else -> null
        }
        return lost ?: decided
    }

    /** Call at the end of the video, or when the ball has been out of sight for too long. */
    fun finish(): Shot? {
        val last = path.lastOrNull()
        val shot = when {
            last == null || phase == Phase.WAITING -> null
            phase == Phase.CROSSED -> decide(null)
            // Vanished right at the hoop: probably a shot, but we did not see the end.
            rim.along(last.x) in -1f..2f && rim.above(last.x, last.y) < 1.5f && peak >= MIN_PEAK ->
                Shot(last.tMs, Call.MISS, sure = false, path = path.toList())
            else -> null
        }
        reset()
        return shot
    }

    private fun decide(alongBelow: Float?): Shot {
        val through = crossedAt in 0f..1f
        val cameOutBelow = alongBelow != null && alongBelow in -0.2f..1.2f
        val edgeDistance = min(abs(crossedAt), abs(crossedAt - 1f))
        val sure = alongBelow != null && through == cameOutBelow &&
            edgeDistance >= CLOSE_CALL && crossingGapMs <= MAX_CROSSING_GAP_MS
        val make = through && (alongBelow == null || cameOutBelow)
        return Shot(crossedMs, if (make) Call.MAKE else Call.MISS, sure, path.toList()).also { reset() }
    }

    private fun reset() {
        phase = Phase.WAITING
        peak = 0f
        path.clear()
    }

    private companion object {
        const val LOST_MS = 1200L
        const val CLOSE_ABOVE = 2.5f
        const val RUN_UP_MS = 700L
        const val SETTLE_MS = 1000L
        const val MAX_CROSSING_GAP_MS = 150L
        const val MIN_PEAK = 0.25f
        const val BOUNCE_BACK = 0.15f
        const val SETTLED_DEPTH = 0.6f
        const val CLOSE_CALL = 0.12f
        val NEAR_HOOP = -3f..4f
    }
}
