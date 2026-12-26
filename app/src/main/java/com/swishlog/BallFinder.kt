package com.swishlog

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.CompiledModel.GpuOptions.Precision
import com.google.ai.edge.litert.CompiledModel.QualcommOptions
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.Environment.Option
import com.google.ai.edge.litert.LiteRtException

/** A possible ball. Position and width are fractions of the square picture (0 to 1). */
data class Candidate(val x: Float, val y: Float, val width: Float, val score: Float)

/**
 * RF-DETR Nano (Apache 2.0) running on the phone's AI chip and GPU. The model comes in two halves
 * with a small sorting step in between, because GPUs can't do that step.
 *
 * The big first half runs on the AI chip (NPU) where that has been tested, which takes less than
 * half the time. Everywhere else, or if the AI chip fails to start, both halves run on the GPU.
 * The first start on the AI chip takes about 30 seconds, because the phone has to prepare the
 * model for it. The result is cached.
 *
 * Create, use and close it on one thread.
 */
class BallFinder(
    context: Context,
    options: CompiledModel.Options = gpuOptions(),
    tryAiChip: Boolean = true,
) : AutoCloseable {
    private val environment = context.applicationInfo.nativeLibraryDir.let {
        Environment.create(context, mapOf(Option.DispatchLibraryDir to it, Option.CompilerPluginLibraryDir to it))
    }
    private val onAiChip = if (tryAiChip && hasTestedAiChip()) startOnAiChip(context) else null
    val usesAiChip = onAiChip != null
    private val first = onAiChip ?: CompiledModel.create(context.assets, FIRST_HALF, options, environment)
    private val second = CompiledModel.create(context.assets, "rfdetr_graphB_fp16.tflite", options, environment)
    private val firstIn = first.createInputBuffers()
    private val firstOut = first.createOutputBuffers()
    private val secondIn = second.createInputBuffers()
    private val secondOut = second.createOutputBuffers()

    private fun startOnAiChip(context: Context) = try {
        val options = CompiledModel.Options(Accelerator.NPU).apply {
            qualcommOptions = QualcommOptions(htpPerformanceMode = QualcommOptions.HtpPerformanceMode.BURST)
            disableAutoFallbackToCpu() // the GPU is a much better plan B
        }
        CompiledModel.create(context.assets, FIRST_HALF, options, environment)
    } catch (e: LiteRtException) {
        Log.w("SwishLog", "The AI chip didn't start, so the GPU does all the work", e)
        null
    }

    /** [picture] is SIZE x SIZE, as planes of normalized red, green and blue. */
    fun find(picture: FloatArray): List<Candidate> {
        firstIn[0].writeFloat(picture)
        first.run(firstIn, firstOut)
        // The converter doesn't promise an output order, so tell them apart by size.
        val out = firstOut.map { it.readFloat() }.associateBy { it.size }
        val classes = out.getValue(PROPOSALS * CLASSES)
        val coords = out.getValue(PROPOSALS * 4)
        val memory = out.getValue(PROPOSALS * 256)

        val best = FloatArray(PROPOSALS) { p ->
            var max = Float.NEGATIVE_INFINITY
            for (c in p * CLASSES until (p + 1) * CLASSES) max = maxOf(max, classes[c])
            max
        }
        val top = best.indices.sortedByDescending { best[it] }
        val points = FloatArray(QUERIES * 4) { coords[top[it / 4] * 4 + it % 4] }

        secondIn[0].writeFloat(memory)
        secondIn[1].writeFloat(points)
        second.run(secondIn, secondOut)
        val result = secondOut.map { it.readFloat() }.associateBy { it.size }
        val boxes = result.getValue(QUERIES * 4)
        val scores = result.getValue(QUERIES * CLASSES)
        check(!scores[SPORTS_BALL].isNaN()) { "The model gave a broken result on this phone" }
        return (0 until QUERIES).mapNotNull { q ->
            val score = 1f / (1f + kotlin.math.exp(-scores[q * CLASSES + SPORTS_BALL]))
            if (score < MIN_SCORE) null else Candidate(boxes[q * 4], boxes[q * 4 + 1], boxes[q * 4 + 2], score)
        }
    }

    override fun close() {
        (firstIn + firstOut + secondIn + secondOut).forEach { it.close() }
        first.close()
        second.close()
        environment.close()
    }

    companion object {
        /** Full precision is slower but required: at half precision the numbers overflow to NaN on a Galaxy S24 Ultra. */
        fun gpuOptions() = CompiledModel.Options(Accelerator.GPU).apply {
            gpuOptions = CompiledModel.GpuOptions(precision = Precision.FP32)
        }

        /** Only the Snapdragon 8 Gen 3 so far. Another chip also needs its own library files; see build.gradle.kts. */
        private fun hasTestedAiChip() = Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL == "SM8650"

        private const val FIRST_HALF = "rfdetr_graphA_fp16.tflite"
        const val SIZE = 384
        private const val PROPOSALS = 576
        private const val QUERIES = 300
        private const val CLASSES = 91
        private const val SPORTS_BALL = 37 // COCO category id
        private const val MIN_SCORE = 0.15f
    }
}
