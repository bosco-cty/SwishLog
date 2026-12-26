package com.swishlog

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun sessionName(session: Session): String {
    if (session.isSample) return "Sample session"
    val day = Instant.ofEpochMilli(session.createdAtMs).atZone(ZoneId.systemDefault()).toLocalDate()
    val pattern = if (day.isAfter(LocalDate.now().minusDays(7))) "EEEE" else "EEEE d MMM"
    return day.format(DateTimeFormatter.ofPattern(pattern))
}

@Composable
fun HomeScreen(model: AppModel, modifier: Modifier) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::openVideo) }
    val sessions = model.sessions
    Column(modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Header("SwishLog")
        LazyColumn(Modifier.weight(1f).padding(vertical = 16.dp)) {
            if (sessions.isEmpty()) {
                item {
                    Text("No sessions yet", Modifier.padding(top = 48.dp, bottom = 12.dp), style = big(48.sp))
                    Text("Choose a video of you shooting. Keep the phone still and the hoop in view the whole time.", color = Muted, fontSize = 18.sp)
                }
            } else {
                item { LatestCard(sessions.first()) { model.openResults(sessions.first().id) } }
                if (sessions.size > 1) item {
                    Text("Earlier", Modifier.padding(top = 24.dp, bottom = 10.dp), color = Muted, fontWeight = FontWeight.SemiBold)
                }
                items(sessions.drop(1), key = { it.id }) { session ->
                    HorizontalDivider(color = Line)
                    Row(
                        Modifier.fillMaxWidth().clickable { model.openResults(session.id) }.heightIn(min = 64.dp),
                        Arrangement.SpaceBetween, Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(sessionName(session), fontWeight = FontWeight.SemiBold)
                            Text("${session.made} of ${session.attempts} made", color = Muted, fontSize = 14.sp)
                        }
                        Text("${session.percent}%", style = big(32.sp))
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton("Track a video", Modifier.fillMaxWidth()) {
                picker.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly))
            }
            if (sessions.none { it.isSample }) {
                ActionButton("Try the sample session", Modifier.fillMaxWidth(), primary = false) { model.trackSample() }
            }
        }
    }
}

@Composable
private fun LatestCard(session: Session, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Raised).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 20.dp),
        Arrangement.spacedBy(18.dp),
    ) {
        Text(if (session.isSample) "Sample session" else "Last session, ${sessionName(session)}", color = Muted, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${session.percent}%", style = big(104.sp))
            Text("${session.made} of ${session.attempts}\nmade", fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(1.5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            session.shots.takeLast(100).forEach { ShotDot(it.call, it.needsCheck, 14.dp) }
        }
    }
}
