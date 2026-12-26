package com.swishlog

/**
 * Made-up ball paths that run through the real [ShotDetector], so the app can be tried before
 * ball detection exists. Coordinates match the drawn court (390 x 220).
 */
object SampleSession {
    const val LENGTH_MS = 12 * 60_000L
    val rim = Rim(Pt(291.5f, 71f), Pt(315.5f, 71f))

    private const val RESULTS = "01101001101101110101011011010111110111011011001101"
    private val closeCalls = setOf(14, 27, 41)

    /** One list of ball positions per shot. */
    val shots: List<List<BallSample>> = RESULTS.mapIndexed { i, result ->
        path(number = i + 1, make = result == '1', startMs = 4_000L + i * 14_200L)
    }

    private fun path(number: Int, make: Boolean, startMs: Long): List<BallSample> {
        val close = number in closeCalls
        val along = when {
            make && close -> 0.95f
            make -> 0.35f + (number % 4) * 0.1f
            close -> -0.05f
            number % 2 == 0 -> -0.5f
            else -> 1.5f
        }
        val hoopX = rim.left.x + along * rim.width
        val drift = if (make) (0.5f - along) * 60f else if (along < 0.5f) -90f else 90f
        return (0..37).map { frame ->
            val p = frame / 30f
            val x = if (p <= 1f) 112f + (hoopX - 112f) * p else hoopX + drift * (p - 1f)
            val y = 92f - 21f * p - 300f * p * (1f - p)
            BallSample(startMs + (p * 1200).toLong(), x, y)
        }
    }
}
