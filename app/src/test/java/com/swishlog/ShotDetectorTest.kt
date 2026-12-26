package com.swishlog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotDetectorTest {
    // Rim 100 px wide on the line y = 500.
    private val rim = Rim(Pt(400f, 500f), Pt(500f, 500f))

    private fun run(vararg points: Pair<Int, Int>, stepMs: Long = 33): List<Shot> {
        val detector = ShotDetector(rim)
        val shots = points.mapIndexedNotNull { i, (x, y) ->
            detector.add(BallSample(i * stepMs, x.toFloat(), y.toFloat()))
        }
        return shots + listOfNotNull(detector.finish())
    }

    @Test fun cleanMake() {
        val shot = run(100 to 600, 200 to 400, 350 to 300, 430 to 420, 450 to 520, 450 to 580).single()
        assertEquals(Call.MAKE, shot.guess)
        assertTrue(shot.sure)
    }

    @Test fun clearMiss() {
        val shot = run(100 to 600, 300 to 300, 520 to 400, 580 to 520, 620 to 600).single()
        assertEquals(Call.MISS, shot.guess)
        assertTrue(shot.sure)
    }

    @Test fun edgeOfRimIsUnsure() {
        assertFalse(run(200 to 400, 350 to 300, 495 to 420, 495 to 520, 495 to 600).single().sure)
    }

    @Test fun rattleCountsOnce() {
        val shot = run(200 to 400, 440 to 420, 470 to 510, 480 to 440, 540 to 430, 590 to 520, 600 to 600).single()
        assertEquals(Call.MISS, shot.guess)
    }

    @Test fun ballLostAtTheHoopIsUnsure() {
        assertFalse(run(200 to 400, 350 to 300, 440 to 450).single().sure)
    }

    @Test fun longGapAtTheRimIsUnsure() {
        assertFalse(run(200 to 400, 350 to 300, 440 to 420, 450 to 600, stepMs = 300).single().sure)
    }

    @Test fun dribblingIsNotAShot() {
        assertTrue(run(100 to 600, 100 to 800, 100 to 600, 100 to 800).isEmpty())
    }

    @Test fun ballTossedFarFromTheHoopIsNotAShot() {
        assertTrue(run(0 to 600, 0 to 300, 0 to 600, 0 to 800).isEmpty())
    }

    @Test fun everyFrameIsNeededOnlyNearTheRim() {
        val detector = ShotDetector(rim)
        fun after(tMs: Long, x: Int, y: Int): Boolean {
            detector.add(BallSample(tMs, x.toFloat(), y.toFloat()))
            return detector.needsEveryFrame(tMs)
        }
        assertFalse(detector.needsEveryFrame(0))
        assertFalse("below the rim", after(0, 200, 600))
        assertTrue("rising past the rim", after(100, 250, 400))
        assertFalse("high above", after(200, 350, 150))
        assertTrue("coming down", after(300, 430, 350))
        assertTrue("just below the rim", after(333, 450, 520))
        assertFalse("ball out of sight", detector.needsEveryFrame(900))
        assertFalse("shot decided", after(366, 450, 600))
    }

    @Test fun tiltedRimLine() {
        val detector = ShotDetector(Rim(Pt(500f, 540f), Pt(400f, 500f)))
        val shots = listOf(200 to 400, 350 to 300, 450 to 450, 450 to 560, 450 to 620).mapIndexedNotNull { i, (x, y) ->
            detector.add(BallSample(i * 33L, x.toFloat(), y.toFloat()))
        }
        assertEquals(Call.MAKE, shots.single().guess)
        assertNull(detector.finish())
    }

    @Test fun sampleSessionScoresAsDesigned() {
        val detector = ShotDetector(SampleSession.rim)
        val shots = SampleSession.shots.flatten().mapNotNull(detector::add) + listOfNotNull(detector.finish())
        val session = Session(1, 0, SampleSession.LENGTH_MS, shots, isSample = true)
        assertEquals(50, session.attempts)
        assertEquals(32, session.made)
        assertEquals(64, session.percent)
        assertEquals(5, session.bestStreak)
        assertEquals(listOf(13, 26, 40), session.toCheck)
    }

    @Test fun correctionsChangeTheScore() {
        val session = Session(1, 0, 0, listOf(
            Shot(0, Call.MISS, sure = false, correction = Call.MAKE),
            Shot(1, Call.MAKE, sure = false, correction = Call.NOT_A_SHOT),
            Shot(2, Call.MISS, sure = true),
        ))
        assertEquals(1, session.made)
        assertEquals(2, session.attempts)
        assertTrue(session.toCheck.isEmpty())
    }
}
