package com.swishlog

import android.content.Context
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.util.stream.IntStream
import kotlin.math.roundToInt

/** A square part of the picture, in pixels of the video as it is displayed. May hang over the edge. */
data class Square(val left: Float, val top: Float, val size: Float)

/** Decodes a video and hands over a small square cut-out of each frame, ready for [BallFinder]. */
class FrameReader(context: Context, uri: Uri) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val format: MediaFormat
    private val rotation: Int
    val width: Int
    val height: Int
    val durationMs: Long

    private val picture = FloatArray(3 * SIZE * SIZE)
    private var source: Source? = null
    private var lumaCopy = ByteArray(0)
    private var uCopy = ByteArray(0)
    private var vCopy = ByteArray(0)

    /** Mean brightness of each [MotionGrid] cell in the current frame. */
    val brightness = FloatArray(MotionGrid.CELLS * MotionGrid.CELLS)

    init {
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
            }
            extractor.selectTrack(track)
            format = extractor.getTrackFormat(track)
        } catch (e: Exception) {
            extractor.release()
            throw e
        }
        rotation = format.getInteger(MediaFormat.KEY_ROTATION, 0)
        val w = format.getInteger(MediaFormat.KEY_WIDTH)
        val h = format.getInteger(MediaFormat.KEY_HEIGHT)
        width = if (rotation % 180 == 0) w else h
        height = if (rotation % 180 == 0) h else w
        durationMs = format.getLong(MediaFormat.KEY_DURATION, 0L) / 1000
    }

    /** The current frame's cut-out. Only valid inside the onFrame callback of [read]; reused every time. */
    fun picture(): FloatArray {
        checkNotNull(source) { "No frame is open" }.cutOut()
        return picture
    }

    /** Calls [onFrame] about 30 times per second of video, until the end or until it returns false. */
    fun read(square: Square, onFrame: (tMs: Long) -> Boolean) {
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUV420Flexible)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            decode(codec, square, onFrame)
        } finally {
            codec.release()
        }
    }

    private fun decode(codec: MediaCodec, square: Square, onFrame: (Long) -> Boolean) {
        val info = MediaCodec.BufferInfo()
        var allSent = false
        var lastUs = Long.MIN_VALUE / 2
        while (true) {
            // Keep the decoder fully fed, so it can work ahead.
            while (!allSent) {
                val slot = codec.dequeueInputBuffer(0)
                if (slot < 0) break
                val size = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
                if (size < 0) {
                    codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    allSent = true
                } else {
                    codec.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
            val slot = codec.dequeueOutputBuffer(info, 5_000)
            if (slot < 0) continue
            var keepGoing = true
            if (info.size > 0 && info.presentationTimeUs - lastUs >= FRAME_STEP_US) {
                lastUs = info.presentationTimeUs
                val image = checkNotNull(codec.getOutputImage(slot)) { "This video format can't be read" }
                image.use {
                    source = Source(it, square).apply { measureBrightness() }
                    keepGoing = onFrame(info.presentationTimeUs / 1000)
                    source = null
                }
            }
            codec.releaseOutputBuffer(slot, false)
            if (!keepGoing || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    /** The planes of the frame being looked at, with everything the pixel loops need as plain numbers. */
    private inner class Source(image: Image, private val square: Square) {
        private val crop = image.cropRect
        private val w = crop.width()
        private val h = crop.height()
        private val left = crop.left
        private val top = crop.top
        // 10-bit HDR keeps the useful bits in the second byte of each pair.
        private val high = if (image.format == ImageFormat.YCBCR_P010) 1 else 0
        private val planes = image.planes
        private val yBuf = planes[0].buffer
        private val uBuf = planes[1].buffer
        private val vBuf = planes[2].buffer
        private val yRow = planes[0].rowStride
        private val yPixel = planes[0].pixelStride
        private val cRow = planes[1].rowStride
        private val cPixel = planes[1].pixelStride
        private val step = square.size / SIZE

        /**
         * Where each cut-out column and row sits in the stored frame. In a sideways video, columns
         * run along the stored y axis instead of x. OUTSIDE marks parts beyond the picture's edge.
         */
        private val sideways = rotation % 180 != 0
        private val cols = positions(square.left, width, flip = rotation == 90 || rotation == 180)
        private val rows = positions(square.top, height, flip = rotation == 180 || rotation == 270)

        private fun positions(start: Float, length: Int, flip: Boolean) = IntArray(SIZE) { i ->
            val at = kotlin.math.floor(start + (i + 0.5f) * step).toInt()
            if (at < 0 || at >= length) OUTSIDE else if (flip) length - 1 - at else at
        }

        /** A quick look at every fourth pixel, enough to tell whether anything moved. */
        fun measureBrightness() {
            brightness.fill(0f)
            val cell = SIZE / MotionGrid.CELLS
            for (row in 0 until SIZE step 4) for (col in 0 until SIZE step 4) {
                if (rows[row] == OUTSIDE || cols[col] == OUTSIDE) continue
                val x = left + if (sideways) rows[row] else cols[col]
                val y = top + if (sideways) cols[col] else rows[row]
                val luma = yBuf.get(y * yRow + x * yPixel + high).toInt() and 0xFF
                brightness[row / cell * MotionGrid.CELLS + col / cell] += luma
            }
            val samples = (cell / 4) * (cell / 4)
            for (i in brightness.indices) brightness[i] /= samples.toFloat()
        }

        /** Crops, rotates, scales and converts to the normalized colours the model expects. */
        fun cutOut() {
            val blend = step.roundToInt().coerceIn(1, 4) // average neighbours when shrinking a lot
            val area = SIZE * SIZE
            val maxX = left + w - blend
            val maxY = top + h - blend
            val perSample = 1.1644f / (blend * blend)

            // The decoder's memory is very slow to read byte by byte, so copy the part we need first.
            val xs = (if (sideways) rows else cols).filter { it != OUTSIDE }
            val ys = (if (sideways) cols else rows).filter { it != OUTSIDE }
            if (xs.isEmpty() || ys.isEmpty()) return picture.fill(0f)
            val x0 = minOf(left + xs.min(), maxX) and 1.inv() // even, to line up with the half-size colour planes
            val x1 = minOf(left + xs.max(), maxX) + blend
            val y0 = minOf(top + ys.min(), maxY) and 1.inv()
            val y1 = minOf(top + ys.max(), maxY) + blend
            val lumaRow = (x1 - x0) * yPixel
            val chromaRow = ((x1 - x0 + 1) / 2) * cPixel
            val luma = lumaCopy.fit(lumaRow * (y1 - y0)).also { lumaCopy = it }
            val chromaRows = (y1 - y0 + 1) / 2
            val us = uCopy.fit(chromaRow * chromaRows).also { uCopy = it }
            val vs = vCopy.fit(chromaRow * chromaRows).also { vCopy = it }
            copyRows(yBuf, y0 * yRow + x0 * yPixel, yRow, luma, lumaRow, y1 - y0)
            copyRows(uBuf, y0 / 2 * cRow + x0 / 2 * cPixel, cRow, us, chromaRow, chromaRows)
            copyRows(vBuf, y0 / 2 * cRow + x0 / 2 * cPixel, cRow, vs, chromaRow, chromaRows)

            // Rows don't affect each other, so share them between processor cores.
            IntStream.range(0, SIZE).parallel().forEach { row ->
                for (col in 0 until SIZE) {
                    val out = row * SIZE + col
                    val r = rows[row]
                    val c = cols[col]
                    if (r == OUTSIDE || c == OUTSIDE) {
                        picture[out] = 0f
                        picture[out + area] = 0f
                        picture[out + 2 * area] = 0f
                        continue
                    }
                    val x = minOf(left + if (sideways) r else c, maxX) - x0
                    val y = minOf(top + if (sideways) c else r, maxY) - y0
                    var sum = 0
                    for (j in 0 until blend) for (i in 0 until blend) {
                        sum += luma[(y + j) * lumaRow + (x + i) * yPixel + high].toInt() and 0xFF
                    }
                    val chroma = (y / 2) * chromaRow + (x / 2) * cPixel + high
                    val u = (us[chroma].toInt() and 0xFF) - 128f
                    val v = (vs[chroma].toInt() and 0xFF) - 128f
                    val light = sum * perSample - 1.1644f * 16f
                    picture[out] = (light + 1.7927f * v).coerceIn(0f, 255f) * (1f / 255f / 0.229f) - 0.485f / 0.229f
                    picture[out + area] = (light - 0.2132f * u - 0.5329f * v).coerceIn(0f, 255f) * (1f / 255f / 0.224f) - 0.456f / 0.224f
                    picture[out + 2 * area] = (light + 2.1124f * u).coerceIn(0f, 255f) * (1f / 255f / 0.225f) - 0.406f / 0.225f
                }
            }
        }
    }

    private fun ByteArray.fit(size: Int) = if (this.size >= size) this else ByteArray(size)

    private fun copyRows(from: ByteBuffer, start: Int, stride: Int, to: ByteArray, length: Int, count: Int) {
        for (i in 0 until count) {
            from.position(start + i * stride)
            // The last row of a colour plane can stop one byte short.
            from.get(to, i * length, minOf(length, from.remaining()))
        }
    }

    override fun close() = extractor.release()

    private companion object {
        const val SIZE = BallFinder.SIZE
        const val OUTSIDE = -1
        const val FRAME_STEP_US = 30_000L
    }
}
