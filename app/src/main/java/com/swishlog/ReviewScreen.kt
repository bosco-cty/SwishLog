package com.swishlog

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ReviewScreen(model: AppModel, screen: Screen.Review, modifier: Modifier) {
    val session = model.session(screen.sessionId) ?: return
    val index = screen.shots.getOrNull(screen.position)
    Column(modifier.padding(vertical = 16.dp), Arrangement.spacedBy(16.dp)) {
        Box(Modifier.padding(horizontal = 20.dp)) { Header(if (screen.shots.size == 1) "Check a shot" else "Check shots", model::back) }
        if (index == null) {
            val count = screen.shots.size
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) {
                Text(if (count == 1) "Shot checked" else "All $count shots checked", Modifier.padding(top = 80.dp), style = big(56.sp))
                Text("Your score is now ${session.made} of ${session.attempts}.", color = Muted, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                ActionButton("Back to results", Modifier.fillMaxWidth()) { model.back() }
            }
        } else {
            // A fresh clip for every shot.
            key(index) { Clip(model, session, screen, index) }
        }
    }
}

@Composable
private fun ColumnScope.Clip(model: AppModel, session: Session, screen: Screen.Review, index: Int) {
    val shot = session.shots[index]
    var progress by remember { mutableFloatStateOf(0f) }
    var plays by remember { mutableIntStateOf(0) }
    LaunchedEffect(plays) {
        // Real clips report their own progress; the drawn replay is animated here.
        if (session.video == null) animate(0f, 1f, animationSpec = tween(2600, easing = LinearEasing)) { value, _ -> progress = value }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.SpaceBetween) {
            Text("Shot ${index + 1} of ${session.shots.size}", color = Muted)
            if (screen.shots.size > 1) Text("${screen.position + 1} of ${screen.shots.size} to check", color = Muted)
        }
        val video = session.video
        if (video != null) {
            VideoClip(
                video, startMs = maxOf(0, shot.atMs - 1300), endMs = shot.atMs + 700, plays, { progress = it },
                Modifier.fillMaxWidth().aspectRatio(390f / 330f).semantics { contentDescription = "Replay of the shot" },
            )
        } else {
            Canvas(Modifier.fillMaxWidth().aspectRatio(390f / 330f).semantics { contentDescription = "Replay of the ball at the hoop" }) {
                drawCourt(Rect(250f, 18f, 350f, 103f)) {
                    // Only the last part of the flight, when the ball is near the hoop.
                    val path = shot.path.takeLast(20)
                    drawBall(path.take(1 + (progress * (path.size - 1)).toInt()), 5.5f)
                }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            FilledIconButton(
                { plays++ }, Modifier.size(48.dp).semantics { contentDescription = "Replay clip" },
                colors = IconButtonDefaults.filledIconButtonColors(Raised, Ink),
            ) {
                Canvas(Modifier.size(20.dp)) {
                    val u = size.width / 20
                    drawPath(Path().apply { moveTo(5 * u, 3 * u); lineTo(17 * u, 10 * u); lineTo(5 * u, 17 * u); close() }, Ink)
                }
            }
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.weight(1f), color = Ink, trackColor = Line,
                strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            )
            Text("Slow motion", color = Muted, fontSize = 15.sp)
        }
        val name = when (shot.call) { Call.MAKE -> "make"; Call.MISS -> "miss"; Call.NOT_A_SHOT -> "not a shot" }
        Text(
            (if (shot.correction != null) "You said: $name." else if (shot.sure) "Scored as: $name." else "Best guess: $name.") + " Did it go in?",
            Modifier.padding(horizontal = 20.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium,
        )
    }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val shape = RoundedCornerShape(14.dp)
            Button({ model.answer(Call.MAKE) }, Modifier.weight(1f).height(92.dp), shape = shape) { Text("Make", style = big(34.sp)) }
            OutlinedButton(
                { model.answer(Call.MISS) }, Modifier.weight(1f).height(92.dp), shape = shape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink), border = BorderStroke(2.dp, Ring),
            ) { Text("Miss", style = big(34.sp)) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            TextButton({ model.answer(Call.NOT_A_SHOT) }, Modifier.heightIn(min = 48.dp)) { Text("This wasn’t a shot", color = Muted, fontSize = 16.sp) }
            if (screen.shots.size > 1) {
                TextButton({ model.answer(null) }, Modifier.heightIn(min = 48.dp)) { Text("Skip", color = Muted, fontSize = 16.sp) }
            }
        }
    }
}
