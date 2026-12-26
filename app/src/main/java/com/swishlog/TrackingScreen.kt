package com.swishlog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
fun TrackingScreen(model: AppModel, modifier: Modifier) {
    val state = model.tracking
    val video = state.video
    val image = remember(model.frame) { model.frame?.asImageBitmap() }
    // The phone must not fall asleep halfway through a long video.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val makes = state.shots.count { it.call == Call.MAKE }
    Column(modifier.padding(vertical = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp)) {
            Box(Modifier.padding(horizontal = 20.dp)) { Header("Finding shots") }
            if (video != null && image != null) {
                Canvas(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(video.width.toFloat() / video.height)
                        .semantics { contentDescription = "Your video, with the ball’s path" },
                ) {
                    drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    val scale = size.width / video.width
                    withTransform({ scale(scale, scale, Offset.Zero) }) {
                        val rim = video.rim
                        drawLine(Orange, Offset(rim.left.x, rim.left.y), Offset(rim.right.x, rim.right.y), 2.dp.toPx() / scale)
                        drawBall(state.trail, maxOf(rim.width * 0.27f, 5.dp.toPx() / scale))
                    }
                }
            } else {
                Canvas(Modifier.fillMaxWidth().aspectRatio(390f / 220f).semantics { contentDescription = "Drawn court with the ball’s path" }) {
                    drawCourt(Rect(0f, 0f, 390f, 220f)) {
                        drawLine(Orange, Offset(291.5f, 71f), Offset(315.5f, 71f), 2f)
                        drawBall(state.trail, 7f)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(
                    progress = { state.progress }, modifier = Modifier.fillMaxWidth().height(10.dp),
                    color = Orange, trackColor = Line, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    val what = if (video == null) "sample" else "video"
                    Text(if (video != null && state.progress == 0f) "Getting ready (longer the first time)" else "${(state.progress * 100).toInt()}% of the $what checked", color = Muted)
                    val length = state.lengthMs
                    Text("${clock((state.progress * length).toLong())} of ${clock(length)}", color = Muted)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${state.shots.size}", style = big(112.sp))
                    Text("shots\nso far", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 10,
                ) { state.shots.forEach { ShotDot(it.call, it.needsCheck, 24.dp) } }
                Text("${plural(makes, "make", "makes")}, ${plural(state.shots.size - makes, "miss", "misses")}", color = Muted, fontSize = 15.sp)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (video == null) ActionButton("Skip ahead to results", Modifier.fillMaxWidth(), primary = false) { model.skipAhead() }
            TextButton(model::back, Modifier.heightIn(min = 48.dp)) { Text("Cancel", color = Muted, fontSize = 16.sp) }
        }
    }
}
