package com.swishlog

import android.content.Context
import android.net.Uri

/** The player's video and where they marked the rim, in pixels of the displayed video. */
data class Video(val uri: String, val width: Int, val height: Int, val left: Pt, val right: Pt) {
    val rim: Rim get() = Rim(left, right)
}

/** Finds and scores every shot in a video. */
class VideoScan(private val context: Context, private val finder: BallFinder) {
    class Progress(val atMs: Long, val shots: List<Shot>, val trail: List<BallSample>)

    class Result(val shots: List<Shot>, val lengthMs: Long, val framesSeen: Int, val framesSearched: Int, val ballsFound: Int)

    /** [onProgress] is called for every frame looked at; return false from it to stop early. */
    fun run(video: Video, onProgress: (Progress) -> Boolean): Result {
        val rim = video.rim
        val centerX = (rim.left.x + rim.right.x) / 2
        val centerY = (rim.left.y + rim.right.y) / 2
        // Only the area around the hoop matters, and zooming in keeps the ball big enough to see.
        val square = Square(centerX - VIEW_RIMS / 2 * rim.width, centerY - ABOVE_RIMS * rim.width, VIEW_RIMS * rim.width)
        val motion = MotionGrid()
        val tracker = BallTracker(1f / VIEW_RIMS)
        val detector = ShotDetector(rim)
        val shots = mutableListOf<Shot>()
        val trail = ArrayDeque<BallSample>()
        var seen = 0
        var searched = 0
        var sinceSearch = SEARCH_EVERY
        var found = 0

        return FrameReader(context, Uri.parse(video.uri)).use { reader ->
            reader.read(square) { tMs ->
                seen++
                sinceSearch++
                val step = if (detector.needsEveryFrame(tMs)) 1 else SEARCH_EVERY
                if (motion.update(reader.brightness) && sinceSearch >= step) {
                    sinceSearch = 0
                    searched++
                    tracker.pick(tMs, finder.find(reader.picture()), motion)?.let { ball ->
                        found++
                        val sample = BallSample(tMs, square.left + ball.x * square.size, square.top + ball.y * square.size)
                        trail.addLast(sample)
                        detector.add(sample)?.let(shots::add)
                    }
                }
                while (trail.isNotEmpty() && tMs - trail.first().tMs > 700) trail.removeFirst()
                onProgress(Progress(tMs, shots.toList(), trail.toList()))
            }
            detector.finish()?.let(shots::add)
            Result(shots, reader.durationMs, seen, searched, found)
        }
    }

    private companion object {
        const val VIEW_RIMS = 8f
        const val ABOVE_RIMS = 5f

        /** With no ball near the rim, checking every third frame (10 times a second) is enough to notice one. */
        const val SEARCH_EVERY = 3
    }
}
