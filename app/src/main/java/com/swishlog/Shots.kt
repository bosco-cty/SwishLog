package com.swishlog

import kotlin.math.roundToInt

/** Where the ball was seen in one video frame. Pixels, with y growing downwards. */
data class BallSample(val tMs: Long, val x: Float, val y: Float)

data class Pt(val x: Float, val y: Float)

enum class Call { MAKE, MISS, NOT_A_SHOT }

/** One detected shot: the app's guess, plus the player's correction if they made one. */
data class Shot(
    val atMs: Long,
    val guess: Call,
    val sure: Boolean,
    val path: List<BallSample> = emptyList(),
    val correction: Call? = null,
) {
    val call: Call get() = correction ?: guess
    val needsCheck: Boolean get() = !sure && correction == null
}

data class Session(
    val id: Long,
    val createdAtMs: Long,
    val lengthMs: Long,
    val shots: List<Shot>,
    val isSample: Boolean = false,
    /** Null for the sample session. */
    val video: Video? = null,
) {
    val counted: List<Shot> get() = shots.filter { it.call != Call.NOT_A_SHOT }
    val attempts: Int get() = counted.size
    val made: Int get() = counted.count { it.call == Call.MAKE }
    val percent: Int get() = if (attempts == 0) 0 else (100f * made / attempts).roundToInt()
    val toCheck: List<Int> get() = shots.indices.filter { shots[it].needsCheck }

    val bestStreak: Int
        get() {
            var best = 0
            var run = 0
            for (shot in counted) {
                run = if (shot.call == Call.MAKE) run + 1 else 0
                best = maxOf(best, run)
            }
            return best
        }
}
