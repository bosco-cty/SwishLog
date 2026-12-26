package com.swishlog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

private fun describe(shot: Shot) = when {
    shot.needsCheck -> "not sure"
    shot.call == Call.MAKE -> "make"
    shot.call == Call.MISS -> "miss"
    else -> "not a shot"
}

@Composable
fun ResultsScreen(model: AppModel, screen: Screen.Results, modifier: Modifier) {
    val session = model.session(screen.sessionId) ?: return
    val unsure = session.toCheck
    Column(modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
            Header(if (session.isSample) "Sample session" else "${sessionName(session)} session", model::back)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("${session.percent}%", style = big(132.sp))
                Text("${session.made} of ${session.attempts}\nmade", fontSize = 18.sp, fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Fact("Best streak", plural(session.bestStreak, "make", "makes"))
                Fact("Length", "${(session.lengthMs + 30_000) / 60_000} min")
            }
            Text("Every shot, in order", Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
            Column {
                session.shots.chunked(10).forEachIndexed { row, shots ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        for (i in 0 until 10) {
                            val shot = shots.getOrNull(i)
                            val number = row * 10 + i + 1
                            if (shot == null) Spacer(Modifier.weight(1f)) else Box(
                                Modifier.weight(1f).height(40.dp)
                                    .clickable(onClickLabel = "Check this shot") { model.review(session.id, listOf(number - 1)) }
                                    .semantics { contentDescription = "Shot $number, ${describe(shot)}" },
                                Alignment.CenterStart,
                            ) { ShotDot(shot.call, shot.needsCheck, 24.dp) }
                        }
                        val counted = shots.filter { it.call != Call.NOT_A_SHOT }
                        Text(
                            "${counted.count { it.call == Call.MAKE }}/${counted.size}",
                            Modifier.widthIn(min = 48.dp), style = big(22.sp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Key("Make", Call.MAKE, false)
                Key("Miss", Call.MISS, false)
                if (unsure.isNotEmpty()) Key("Not sure", Call.MAKE, true)
            }
        }
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (unsure.isNotEmpty()) {
                Text("The app wasn’t sure about ${plural(unsure.size, "shot", "shots")}. Check to make this score final.")
                ActionButton("Check ${plural(unsure.size, "shot", "shots")}", Modifier.fillMaxWidth()) { model.review(session.id, unsure) }
            }
            ActionButton("Browse all clips", Modifier.fillMaxWidth(), primary = false, enabled = session.shots.isNotEmpty()) {
                model.review(session.id, session.shots.indices.toList())
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, color = Muted)
    Text(value, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Key(label: String, call: Call, unsure: Boolean) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ShotDot(call, unsure, 16.dp)
        Text(label, color = Muted, fontSize = 14.sp)
    }
