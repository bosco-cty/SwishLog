package com.swishlog

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val CLOSE_UP_SHAPE = 1.45f

/** The part of the frame shown in the close-up: around the hoop, about three rim widths across. */
private fun closeUpOf(points: List<Pt>, frame: Bitmap): Rect {
    val x = points.map { it.x }.average().toFloat()
    val y = points.map { it.y }.average().toFloat()
    val rim = if (points.size == 2) abs(points[0].x - points[1].x) else 0f
    val width = maxOf(rim * 3f, frame.width * 0.12f)
    return Rect(Offset(x - width / 2, y - width / CLOSE_UP_SHAPE / 2), Size(width, width / CLOSE_UP_SHAPE))
}

private fun List<Pt>.nearest(at: Offset) = indices.minBy { hypot(this[it].x - at.x, this[it].y - at.y) }

/** The first two taps place the ends of the rim; later taps move whichever end is closer. */
private fun List<Pt>.tapped(at: Offset): List<Pt> {
    val point = Pt(at.x, at.y)
    if (size < 2) return this + point
    val moving = nearest(at)
    return mapIndexed { i, p -> if (i == moving) point else p }
}

@Composable
fun MarkHoopScreen(model: AppModel, modifier: Modifier) {
    val frame = model.frame ?: return
    val image = remember(frame) { frame.asImageBitmap() }
    val points = model.hoopPoints
    // Changes on taps only, so the picture holds still while a dot is being dragged.
    var closeUp by remember(frame) { mutableStateOf(points.takeIf { it.isNotEmpty() }?.let { closeUpOf(it, frame) }) }

    fun place(at: Offset) {
        val inside = Offset(at.x.coerceIn(0f, frame.width.toFloat()), at.y.coerceIn(0f, frame.height.toFloat()))
        model.hoopPoints = model.hoopPoints.tapped(inside)
        closeUp = closeUpOf(model.hoopPoints, frame)
    }

    val hint = when (points.size) {
        0 -> "Tap the left edge of the rim. Shots are judged against the line you mark."
        1 -> "Now tap the right edge. You can tap in the close-up too."
        else -> "Check that the line sits right on the rim."
    }
    Column(modifier.padding(vertical = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
            Box(Modifier.padding(horizontal = 20.dp)) { Header("Mark the hoop", model::back) }
            Text(hint, Modifier.padding(horizontal = 20.dp), color = Muted)
            Canvas(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(frame.width.toFloat() / frame.height)
                    .semantics { contentDescription = "First frame of your video. Tap both edges of the rim." }
                    .pointerInput(frame) {
                        detectTapGestures { place(it * (frame.width / size.width.toFloat())) }
                    },
            ) {
                val scale = size.width / frame.width
                drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                closeUp?.let { drawRect(Orange, it.topLeft * scale, it.size * scale, style = Stroke(2.dp.toPx())) }
                points.forEach { drawCircle(Orange, 3.dp.toPx(), Offset(it.x, it.y) * scale) }
            }
            closeUp?.let { view ->
                Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
                    Text("Close-up", fontWeight = FontWeight.SemiBold)
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(CLOSE_UP_SHAPE).clip(RoundedCornerShape(14.dp)).background(Raised)
                            .semantics { contentDescription = "Close-up of the rim" }
                            .pointerInput(view) {
                                detectTapGestures { place(view.topLeft + it * (view.width / size.width)) }
                            }
                            .pointerInput(view) {
                                var moving = -1
                                detectDragGestures(onDragStart = { start ->
                                    val at = view.topLeft + start * (view.width / size.width)
                                    moving = if (model.hoopPoints.isEmpty()) -1 else model.hoopPoints.nearest(at)
                                }) { change, drag ->
                                    change.consume()
                                    val step = drag * (view.width / size.width)
                                    model.hoopPoints = model.hoopPoints.mapIndexed { i, p ->
                                        if (i != moving) p
                                        else Pt((p.x + step.x).coerceIn(view.left, view.right), (p.y + step.y).coerceIn(view.top, view.bottom))
                                    }
                                }
                            },
                    ) {
                        val scale = size.width / view.width
                        clipRect {
                            drawImage(
                                image,
                                dstOffset = IntOffset((-view.left * scale).roundToInt(), (-view.top * scale).roundToInt()),
                                dstSize = IntSize((frame.width * scale).roundToInt(), (frame.height * scale).roundToInt()),
                            )
                            val dots = points.map { (Offset(it.x, it.y) - view.topLeft) * scale }
                            if (dots.size == 2) drawLine(Orange, dots[0], dots[1], 3.dp.toPx())
                            dots.forEach {
                                drawCircle(OnOrange, 13.dp.toPx(), it)
                                drawCircle(Orange, 10.dp.toPx(), it)
                            }
                        }
                    }
                    Text("Drag a dot to fine-tune it.", color = Muted, fontSize = 15.sp)
                }
            }
        }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), Arrangement.spacedBy(12.dp)) {
            ActionButton("Clear", primary = false, enabled = points.isNotEmpty()) {
                model.hoopPoints = emptyList()
                closeUp = null
            }
            val ready = points.size == 2 && abs(points[0].x - points[1].x) >= 4f
            ActionButton("Find my shots", Modifier.weight(1f), enabled = ready) { model.trackVideo() }
        }
    }
}
