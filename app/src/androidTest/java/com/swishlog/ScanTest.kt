package com.swishlog

import android.graphics.*
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/**
 * Runs the whole pipeline on a real phone: a drawn video with known results goes through the
 * decoder, the model and the scoring. It proves the parts fit together and how fast they are,
 * NOT how accurate the app is on real basketball footage.
 */
@RunWith(AndroidJUnit4::class)
class ScanTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "drawn-video").apply {
        mkdirs()
        File(context.cacheDir, "scan-test").deleteRecursively() // left by an older version of this test
    }
    private val scale = 3f
    private val shotMs = 2200L
    private val expected = "0110100110"

    @Test fun drawnVideo() {
        val file = drawnVideoFile()
        val rim = SampleSession.rim
        val video = Video(
            Uri.fromFile(file).toString(), 1280, 720,
            Pt(rim.left.x * scale, rim.left.y * scale), Pt(rim.right.x * scale, rim.right.y * scale),
        )
        val report = StringBuilder()
        val loading = System.nanoTime()
        BallFinder(context).use { finder ->
            report.appendLine("model loaded in ${(System.nanoTime() - loading) / 1_000_000} ms")
            val one = FloatArray(3 * BallFinder.SIZE * BallFinder.SIZE)
            repeat(5) { finder.find(one) }
            val times = List(30) { val t = System.nanoTime(); finder.find(one); (System.nanoTime() - t) / 1e6 }.sorted()
            report.appendLine("one search: median %.1f ms, slowest %.1f ms".format(times[15], times.last()))

            val start = System.nanoTime()
            val result = VideoScan(context, finder).run(video) { true }
            val ms = (System.nanoTime() - start) / 1_000_000
            report.appendLine("${result.lengthMs} ms of video took $ms ms")
            report.appendLine("frames ${result.framesSeen}, searched ${result.framesSearched}, ball found ${result.ballsFound}")
            val got = result.shots.joinToString("") { if (it.call == Call.MAKE) "1" else "0" }
            report.appendLine("expected $expected\ngot      $got\nunsure   ${result.shots.count { it.needsCheck }}")
            report.lines().forEach { Log.i("ScanTest", it) }
            assertEquals(expected, got)
        }
    }

    /** Same pictures through the GPU and the CPU, in a changing order, to catch stale or wrong answers. */
    @Test fun everyChipAgrees() {
        fun picture(x: Float, y: Float): FloatArray {
            val n = BallFinder.SIZE
            val bitmap = court(1280, 720).let { Bitmap.createBitmap(it, 621, 0, 576, 576) }
            val c = Canvas(bitmap)
            c.translate(x * 576, y * 576)
            ball(c)
            val small = Bitmap.createScaledBitmap(bitmap, n, n, true)
            val px = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
            val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
            val std = floatArrayOf(0.229f, 0.224f, 0.225f)
            return FloatArray(3 * n * n) { i ->
                val plane = i / (n * n)
                ((px[i % (n * n)] shr (16 - 8 * plane) and 255) / 255f - mean[plane]) / std[plane]
            }
        }
        val spots = listOf(0.2f to 0.2f, 0.7f to 0.3f, 0.4f to 0.5f)
        val pictures = spots.map { picture(it.first, it.second) }
        fun answers(options: CompiledModel.Options, aiChip: Boolean) = BallFinder(context, options, aiChip).use { finder ->
            assertEquals("uses the AI chip", aiChip, finder.usesAiChip)
            pictures.map { picture -> finder.find(picture).maxByOrNull { it.score } }
        }
        val gpu = answers(BallFinder.gpuOptions(), aiChip = false)
        val cpu = answers(CompiledModel.Options(Accelerator.CPU), aiChip = false)
        // On other phones the app never tries the AI chip.
        val ai = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL == "SM8650") answers(BallFinder.gpuOptions(), aiChip = true) else gpu
        spots.forEachIndexed { i, (x, y) ->
            for (found in listOf(gpu[i], cpu[i], ai[i])) {
                assertNotNull("ball at $x, $y", found)
                assertEquals(x, found!!.x, 0.01f)
                assertEquals(y, found.y, 0.01f)
            }
        }
    }

    /** The real screens, from picking a video to replaying a clip. */
    @Test fun wholeAppWithAVideo() {
        val saved = File(context.filesDir, "sessions.json")
        val before = saved.takeIf { it.exists() }?.readBytes()
        val test = InstrumentationRegistry.getInstrumentation()
        fun picture(name: String) =
            test.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/swishlog-$name.png").use {
                ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() // waits until it is done
            }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: AppModel
                scenario.onActivity { model = ViewModelProvider(it)[AppModel::class.java] }
                fun waitFor(what: String, seconds: Int, done: () -> Boolean) {
                    repeat(seconds * 10) { if (done()) return else Thread.sleep(100) }
                    error("Timed out waiting for $what, on ${model.screen}, message ${model.message}")
                }
                scenario.onActivity { model.openVideo(Uri.fromFile(drawnVideoFile())) }
                waitFor("the first frame", 5) { model.screen == Screen.MarkHoop }
                val rim = SampleSession.rim
                scenario.onActivity {
                    // The preview picture isn't the same size as the video.
                    val fit = scale * model.frame!!.width / 1280
                    model.hoopPoints = listOf(rim.left, rim.right).map { Pt(it.x * fit, it.y * fit) }
                }
                Thread.sleep(500)
                picture("app-1-mark")
                scenario.onActivity { model.trackVideo() }
                waitFor("two shots", 40) { model.tracking.shots.size >= 2 && model.tracking.trail.size > 5 }
                picture("app-2-tracking")
                waitFor("results", 50) { model.screen is Screen.Results }
                Thread.sleep(500)
                picture("app-3-results")
                val id = (model.screen as Screen.Results).sessionId
                assertEquals(expected.count { it == '1' }, model.session(id)!!.made)
                scenario.onActivity { model.review(id, listOf(1)) }
                Thread.sleep(3200)
                picture("app-4-clip")
            }
        } finally {
            if (before == null) saved.delete() else saved.writeBytes(before)
        }
    }

    /** Phones store upright videos sideways, with a note to turn them when playing. */
    @Test fun turnedVideos() {
        BallFinder(context).use { finder ->
            for (turn in listOf(90, 180, 270)) {
                val file = drawnVideoFile(turn, shots = 3)
                val rim = SampleSession.rim
                val video = Video(
                    Uri.fromFile(file).toString(), 1280, 720,
                    Pt(rim.left.x * scale, rim.left.y * scale), Pt(rim.right.x * scale, rim.right.y * scale),
                )
                FrameReader(context, Uri.fromFile(file)).use { assertEquals("turned $turn", 1280 to 720, it.width to it.height) }
                val got = VideoScan(context, finder).run(video) { true }.shots
                assertEquals("turned $turn", expected.take(3), got.joinToString("") { if (it.call == Call.MAKE) "1" else "0" })
            }
        }
    }

    private fun drawnVideoFile(turn: Int = 0, shots: Int = expected.length) = File(folder, "shots$turn-$shots.mp4").also { file ->
        if (!file.exists()) {
            val unfinished = File(folder, "unfinished.mp4")
            writeVideo(unfinished, turn, shots)
            unfinished.renameTo(file)
        }
    }

    private fun writeVideo(file: File, turn: Int, shots: Int) {
        // The size as stored, before the player turns it.
        val w = if (turn % 180 == 0) 1280 else 720
        val h = if (turn % 180 == 0) 720 else 1280
        val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType("video/avc")
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer.setOrientationHint(turn)
        val info = MediaCodec.BufferInfo()
        val court = court(1280, 720)
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val back = Matrix().apply { postRotate(-turn.toFloat()) }
        val pixels = IntArray(w * h)
        val frames = (shots * shotMs * 30 / 1000).toInt()
        var next = 0
        var track = -1
        while (true) {
            if (next <= frames) {
                val slot = codec.dequeueInputBuffer(0)
                if (slot >= 0) {
                    val us = next * 1_000_000L / 30
                    if (next == frames) codec.queueInputBuffer(slot, 0, 0, us, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else {
                        draw(bitmap, court, us / 1000)
                        Bitmap.createBitmap(bitmap, 0, 0, 1280, 720, back, false).getPixels(pixels, 0, w, 0, 0, w, h)
                        val image = codec.getInputImage(slot)!!
                        val (yp, up, vp) = image.planes
                        val row = ByteArray(w)
                        for (y in 0 until h) {
                            for (x in 0 until w) {
                                val c = pixels[y * w + x]
                                row[x] = (16 + (47 * (c shr 16 and 255) + 157 * (c shr 8 and 255) + 16 * (c and 255) shr 8)).toByte()
                            }
                            yp.buffer.position(y * yp.rowStride)
                            yp.buffer.put(row)
                        }
                        for (y in 0 until h step 2) for (x in 0 until w step 2) {
                            val c = pixels[y * w + x]
                            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                            up.buffer.put(y / 2 * up.rowStride + x / 2 * up.pixelStride, (128 + (-26 * r - 87 * g + 112 * b shr 8)).toByte())
                            vp.buffer.put(y / 2 * vp.rowStride + x / 2 * vp.pixelStride, (128 + (112 * r - 102 * g - 10 * b shr 8)).toByte())
                        }
                        codec.queueInputBuffer(slot, 0, w * h * 3 / 2, us, 0)
                    }
                    next++
                }
            }
            val out = codec.dequeueOutputBuffer(info, 2_000)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (out >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(out)!!, info)
                codec.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.release()
        muxer.stop()
        muxer.release()
    }

    private fun court(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 450f, 0xFF8FB4D6.toInt(), 0xFFD5E3EE.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFF4E6B45.toInt(); c.drawRect(0f, 330f, w.toFloat(), 450f, p)
        p.color = 0xFF8C8F92.toInt(); c.drawRect(0f, 450f, w.toFloat(), h.toFloat(), p)
        val random = Random(1)
        repeat(6000) {
            p.color = Color.argb(30, random.nextInt(256), random.nextInt(256), random.nextInt(256))
            c.drawCircle(random.nextInt(w).toFloat(), random.nextInt(h).toFloat(), 3f, p)
        }
        c.scale(scale, scale)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f; p.color = 0xFF55595E.toInt(); c.drawLine(338f, 190f, 338f, 60f, p); c.drawLine(338f, 62f, 318f, 62f, p)
        p.strokeWidth = 3f; p.color = Color.WHITE; c.drawLine(318f, 34f, 318f, 78f, p)
        p.strokeWidth = 0.7f; for (i in 0..4) c.drawLine(292f + i * 5.7f, 71f, 297f + i * 3.2f, 90f, p)
        p.strokeWidth = 1.5f; p.color = 0xFFD9481C.toInt(); c.drawOval(291.5f, 69f, 315.5f, 73f, p)
    }

    private fun draw(bitmap: Bitmap, court: Bitmap, ms: Long) {
        val c = Canvas(bitmap)
        c.drawBitmap(court, 0f, 0f, null)
        val shot = (ms / shotMs).toInt().coerceAtMost(expected.length - 1)
        val path = SampleSession.shots[shot]
        val into = ms % shotMs - 300
        val ball = path.lastOrNull { it.tMs - path.first().tMs <= into } ?: return
        if (into > path.last().tMs - path.first().tMs + 40) return
        c.translate(ball.x * scale, ball.y * scale)
        c.rotate(ms * 0.4f)
        ball(c)
    }

    private fun ball(c: Canvas) {
        val r = 19f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(-6f, -7f, 30f, 0xFFE88B45.toInt(), 0xFF9A4A1B.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, r, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f; p.color = 0xFF2A1710.toInt()
        c.drawCircle(0f, 0f, r - 0.5f, p)
        c.drawLine(-r, 0f, r, 0f, p); c.drawLine(0f, -r, 0f, r, p)
        c.drawArc(-r - 14f, -r, -4f, r, -62f, 124f, false, p); c.drawArc(4f, -r, r + 14f, r, 118f, 124f, false, p)
    }
}
