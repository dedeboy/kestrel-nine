package ai.kestrel.desk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.UiState
import ai.kestrel.desk.data.AgentDto
import ai.kestrel.desk.data.LearningEventDto
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import java.util.Locale

@Composable
fun CrewScreen(ui: UiState) {
    val snapshot = ui.snapshot ?: return
    val agents = snapshot.agents
    val coordinator = agents.firstOrNull { it.id == "coordinator" }
    val voters = agents.filter { it.id in listOf("trend", "momentum", "reversion", "breakout", "orderflow") }
    val control = agents.filter { it.id in listOf("risk", "execution", "memory") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Nine specialists. One book.", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Five agents form independent directional views. Three control agents can veto, route and learn. The Conductor turns the argument into a single auditable call.",
                style = MaterialTheme.typography.bodyMedium,
                color = K.Muted,
            )
        }

        if (coordinator != null) {
            AgentCard(agent = coordinator, featured = true, currency = snapshot.account.currency)
        }

        SectionLabel(
            text = "Voting crew",
            trailing = { Text("5 independent reads", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        voters.forEach { AgentCard(agent = it, currency = snapshot.account.currency) }

        SectionLabel(
            text = "Control crew",
            trailing = { Text("hard rules · no override", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        control.forEach { AgentCard(agent = it, currency = snapshot.account.currency) }

        SectionLabel(
            text = "Learning feed",
            trailing = { Text("${snapshot.ledger.learningEvents} updates remembered", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        Panel(padding = 16.dp) {
            val events = snapshot.learningEvents.take(7)
            if (events.isEmpty()) {
                Text("No learning updates yet. Each closed trade updates every voting agent according to whether it agreed, and by how much P&L was made or lost.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    events.forEachIndexed { index, event ->
                        LearningRow(event, snapshot.account.currency)
                        if (index != events.lastIndex) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(K.LineSoft))
                        }
                    }
                }
            }
        }
        Text(
            "Weights move gradually (bounded 0.35× to 2.5×) and are scoped per agent and per symbol. No reset button exists; history is permanent.",
            style = MaterialTheme.typography.bodySmall,
            color = K.Faint,
        )
    }
}

@Composable
private fun AgentCard(agent: AgentDto, currency: String, featured: Boolean = false) {
    val accent = if (featured) K.Amber else signalColor(agent.signal)
    val parts = agent.callsign.split("·").map { it.trim() }
    val code = parts.firstOrNull().orEmpty()
    val call = parts.lastOrNull().orEmpty().ifBlank { agent.name.uppercase(Locale.US) }
    val isVoter = agent.id in listOf("trend", "momentum", "reversion", "breakout", "orderflow")
    val showConfidence = isVoter || agent.id == "coordinator"
    Panel(accent = accent.takeIf { agent.signal != "neutral" && agent.signal != "standby" && agent.signal != "holding" }, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accent.copy(alpha = 0.13f))
                        .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(code, style = MaterialTheme.typography.titleSmall.copy(fontFamily = SpaceGrotesk), color = accent, fontWeight = FontWeight.Bold)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(call, style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.7.sp), fontWeight = FontWeight.Bold)
                        if (featured) {
                            Text("CONDUCTOR", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = K.Amber, letterSpacing = 1.2.sp)
                        }
                    }
                    Text("${agent.name} · ${agent.role}", style = MaterialTheme.typography.bodySmall, color = K.Muted, maxLines = 2)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    StatusPill(agent.signal, accent, pulsing = agent.signal == "long" || agent.signal == "short")
                    Text("weight ×${String.format(Locale.US, "%.2f", agent.weight)}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = K.Faint)
                }
            }
            if (showConfidence) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    ConfidenceBar(fraction = agent.confidence.toFloat(), color = accent, modifier = Modifier.weight(1f), height = 5.dp)
                    MonoText(pct(agent.confidence * 100.0, 0), size = 11.sp, color = accent, weight = FontWeight.Bold)
                }
            }
            Text(agent.rationale, style = MaterialTheme.typography.bodyMedium, color = if (agent.signal == "standby" || agent.signal == "neutral") K.Muted else K.Bone)
            if (isVoter && agent.features.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    agent.features.entries.take(3).forEach { entry ->
                        FeatureChip(entry.key, entry.value)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                if (agent.id in listOf("risk", "execution", "memory", "coordinator")) {
                    StatInline("SCOPE", agent.focusSymbol.ifBlank { "desk" }, K.Muted)
                } else {
                    StatInline("ACCURACY", if (agent.wins + agent.losses > 0) pct(agent.accuracy) else "--", if (agent.accuracy >= 50.0) K.Mint else K.Muted)
                    StatInline("PNL", signedMoney(agent.pnl, currency), if (agent.pnl >= 0) K.Mint else K.Coral)
                    StatInline("W/L", "${agent.wins}/${agent.losses}", K.Muted)
                }
                Spacer(Modifier.weight(1f))
                if (isVoter) {
                    Text("learned weight", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = K.Faint)
                }
            }
        }
    }
}

@Composable
private fun FeatureChip(key: String, value: Double) {
    val formatted = when {
        kotlin.math.abs(value) >= 100.0 -> String.format(Locale.US, "%.0f", value)
        kotlin.math.abs(value) >= 10.0 -> String.format(Locale.US, "%.1f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
    Text(
        "$key $formatted",
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.1.sp),
        color = K.Muted,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(K.Surface2)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun StatInline(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = K.Faint, letterSpacing = 0.9.sp)
        MonoText(value, size = 10.5.sp, color = color, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun LearningRow(event: LearningEventDto, currency: String) {
    val up = event.weightAfter >= event.weightBefore
    val accent = if (up) K.Mint else K.Coral
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).background(accent.copy(alpha = 0.11f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (up) "+" else "-", style = MaterialTheme.typography.titleMedium, color = accent, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${event.agent.uppercase(Locale.US)} · ${event.symbol} · ${event.note}", style = MaterialTheme.typography.titleSmall)
            MonoText(
                String.format(Locale.US, "weight %.3f → %.3f · outcome %+.2fR", event.weightBefore, event.weightAfter, event.outcome),
                size = 10.sp,
                color = K.Muted,
            )
        }
        MonoText(signedMoney(event.pnl, currency), size = 10.5.sp, color = if (event.pnl >= 0) K.Mint else K.Coral, weight = FontWeight.SemiBold)
    }
}
