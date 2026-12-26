package com.swishlog

import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ground = Color(0xFF0E1012)
val Raised = Color(0xFF191C20)
val Line = Color(0xFF343A41)
val Ink = Color(0xFFF5F6F7)
val Muted = Color(0xFFA9B0B8)
val Ring = Color(0xFF8A929B)
val Orange = Color(0xFFFF7A1F)
val OnOrange = Color(0xFF14100C)

/** The condensed bold face that ships with Android. */
val Condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))

fun big(size: TextUnit) =
    TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size)

@Composable
fun SwishTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Orange, onPrimary = OnOrange, background = Ground, onBackground = Ink,
        surface = Ground, onSurface = Ink, onSurfaceVariant = Muted, outline = Line,
    ),
    content = content,
)

@Composable
fun Header(title: String, onBack: (() -> Unit)? = null) {
    Row(Modifier.offset(x = if (onBack != null) (-12).dp else 0.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onBack, Modifier.semantics { contentDescription = "Back" }) {
                Canvas(Modifier.size(24.dp)) {
                    val u = size.width / 24
                    val arrow = Path().apply { moveTo(15 * u, 5 * u); lineTo(8 * u, 12 * u); lineTo(15 * u, 19 * u) }
                    drawPath(arrow, Ink, style = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        Text(title, Modifier.semantics { heading() }, style = big(30.sp))
    }
}

@Composable
fun ActionButton(label: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, modifier.heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(12.dp),
        colors = if (primary) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(Raised, Ink),
        border = if (primary) null else BorderStroke(1.dp, Line),
    ) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
}

/** Solid = make, hollow = miss, dashed = not sure, faint line = not a shot. */
@Composable
fun ShotDot(call: Call, unsure: Boolean, size: Dp) = Canvas(Modifier.size(size)) {
    val stroke = 2.dp.toPx()
    val radius = this.size.minDimension / 2 - stroke
    val color = if (call == Call.MAKE) Orange else Ring
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
    when {
        call == Call.NOT_A_SHOT -> drawLine(Line, Offset(stroke, center.y), Offset(this.size.width - stroke, center.y), stroke)
        unsure -> drawCircle(color, radius, style = Stroke(stroke, pathEffect = dash))
        call == Call.MAKE -> drawCircle(color, radius + stroke / 2)
        else -> drawCircle(color, radius, style = Stroke(stroke))
    }
}

/** The drawn court used by the sample session. [view] is the part of the 390 x 220 scene to show. */
fun DrawScope.drawCourt(view: Rect, overlay: DrawScope.() -> Unit) {
    val scale = maxOf(size.width / view.width, size.height / view.height)
    clipRect {
        withTransform({
            translate(size.width / 2 - view.center.x * scale, size.height / 2 - view.center.y * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            val far = 2000f
            drawRect(Color(0xFF27333D), Offset(-far, -far), Size(2 * far, far + 118))
            drawRect(Color(0xFF1D272F), Offset(-far, 118f), Size(2 * far, 30f))
            drawRect(Color(0xFF3B4650), Offset(-far, 148f), Size(2 * far, far))
            fun line(c: Long, w: Float, vararg p: Float, cap: StrokeCap = StrokeCap.Butt) {
                for (i in 0..p.size - 4 step 2) drawLine(Color(c), Offset(p[i], p[i + 1]), Offset(p[i + 2], p[i + 3]), w, cap)
            }
            line(0xFF74818C, 2f, 0f, 196f, 390f, 196f)
            line(0xFF74818C, 2f, 250f, 148f, 214f, 220f)
            line(0xFFAAB4BD, 5f, 338f, 168f, 338f, 62f, 318f, 62f)
            line(0xFFEEF1F3, 5f, 318f, 34f, 318f, 78f)
            line(0xFFE2E7EA, 1.3f, 292f, 71f, 297f, 92f, 310f, 92f, 315f, 71f)
            line(0xFFE2E7EA, 1f, 299f, 71f, 305f, 92f)
            line(0xFFE2E7EA, 1f, 308f, 71f, 302f, 92f)
            drawOval(Color(0xFFE4572E), Offset(291.5f, 68.4f), Size(24f, 5.2f), style = Stroke(2.6f))
            val body = 0xFF0F1519
            line(body, 15f, 92f, 128f, 92f, 158f, cap = StrokeCap.Round)
            line(body, 8f, 89f, 162f, 84f, 198f, cap = StrokeCap.Round)
            line(body, 8f, 96f, 162f, 101f, 198f, cap = StrokeCap.Round)
            line(body, 6f, 95f, 126f, 108f, 108f, 112f, 92f, cap = StrokeCap.Round)
            drawCircle(Color(body), 8.5f, Offset(93f, 108f))
            overlay()
        }
    }
}

fun DrawScope.drawBall(trail: List<BallSample>, radius: Float) {
    trail.dropLast(1).forEachIndexed { i, s ->
        if ((trail.size - i) % 3 == 0) drawCircle(Orange.copy(alpha = 0.3f + 0.6f * i / trail.size), radius * 0.4f, Offset(s.x, s.y))
    }
    trail.lastOrNull()?.let { drawCircle(Orange, radius, Offset(it.x, it.y)) }
}
