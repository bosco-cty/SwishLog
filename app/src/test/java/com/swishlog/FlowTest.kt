package com.swishlog

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.math.roundToInt

/** Walks through the real screens and saves a picture of each in build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h891dp-xhdpi")
class FlowTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    private fun picture(name: String) {
        app.waitForIdle()
        val view = app.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        app.runOnUiThread { view.draw(Canvas(bitmap)) }
        val folder = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(text: String) =
        app.waitUntil(10_000) { app.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun sampleSessionFromStartToFinish() {
        picture("1-home-empty")
        app.mainClock.autoAdvance = false
        app.onNodeWithText("Try the sample session").performClick()
        app.mainClock.advanceTimeBy(100)
        app.onNodeWithText("Finding shots").assertExists()
        app.onNodeWithText("Skip ahead to results").performClick()
        app.mainClock.autoAdvance = true
        waitFor("32 of 50")
        picture("4-results")

        app.onNodeWithText("Check 3 shots").performClick()
        app.onNodeWithText("Shot 14 of 50").assertExists()
        picture("5-check")
        app.onNodeWithText("Miss").performClick()
        app.onNodeWithText("Shot 27 of 50").assertExists()
        app.onNodeWithText("Make").performClick()
        app.onNodeWithText("This wasn’t a shot").performClick()
        app.onNodeWithText("All 3 shots checked").assertExists()
        app.onNodeWithText("Your score is now 31 of 49.").assertExists()
        app.onNodeWithText("Back to results").performClick()
        app.onNodeWithText("Check 3 shots").assertDoesNotExist()
        app.onNodeWithContentDescription("Back").performClick()
        app.onNodeWithText("SwishLog").assertExists()
        picture("1-home")

        // The corrections are on disk, exactly as shown.
        val model = ViewModelProvider(app.activity)[AppModel::class.java]
        val store = SessionStore(app.activity.filesDir)
        app.waitUntil(5_000) { store.load() == model.sessions }
        assertEquals(31, store.load().single().made)
    }

    @Test fun trackingInProgress() {
        app.mainClock.autoAdvance = false
        app.onNodeWithText("Try the sample session").performClick()
        app.mainClock.advanceTimeBy(100) // lets the tap register
        val model = ViewModelProvider(app.activity)[AppModel::class.java]
        repeat(400) {
            if (model.tracking.shots.size < 23) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
        }
        app.mainClock.advanceTimeBy(100)
        assertEquals(23, model.tracking.shots.size)
        app.onNodeWithText("14 makes, 9 misses").assertExists()
        picture("3-tracking")
    }

    @Test fun markingTheHoop() {
        val model = ViewModelProvider(app.activity)[AppModel::class.java]
        val video = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF27333D.toInt())
            Canvas(this).drawRect(1435f, 340f, 1555f, 355f, Paint().apply { color = 0xFFE4572E.toInt() })
        }
        app.runOnUiThread { model.markHoopOn(video) }
        app.onNodeWithText("Find my shots").assertIsNotEnabled()
        val frame = app.onNodeWithContentDescription("First frame", substring = true)
        fun tap(x: Float, y: Float) = frame.performTouchInput { click(Offset(x / 1920 * width, y / 1080 * height)) }
        tap(1435f, 347f)
        tap(1555f, 347f)
        assertEquals(listOf(1435, 1555), model.hoopPoints.map { it.x.roundToInt() })
        picture("2-mark-hoop")

        val before = model.hoopPoints
        app.onNodeWithContentDescription("Close-up of the rim").performTouchInput {
            swipe(Offset(width * 0.67f, height / 2f), Offset(width * 0.75f, height / 2f))
        }
        assertEquals("the other dot stays put", before[0], model.hoopPoints[0])
        assertTrue("the dragged dot moves right", model.hoopPoints[1].x > before[1].x)

        app.onNodeWithText("Find my shots").assertIsEnabled()
    }
}
