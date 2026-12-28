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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dataset
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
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
import ai.kestrel.desk.data.StrategyDto
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

@Composable
fun LabScreen(ui: UiState) {
    val snapshot = ui.snapshot ?: return
    val ledger = snapshot.ledger
    val config = snapshot.config
    val activeStrategies = snapshot.strategies.filter { it.active == 1 }.sortedBy { it.symbol }
    val archived = snapshot.strategies.filter { it.active != 1 }.sortedByDescending { it.version }.take(6)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Learning floor.", style = MaterialTheme.typography.headlineLarge)
            Text("The crew improves only from realised broker P&L. No simulated rewards, no fabricated accuracy, no memory reset.", style = MaterialTheme.typography.bodyMedium, color = K.Muted)
        }

        Panel(accent = K.Blue.copy(alpha = 0.55f), padding = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(K.Blue.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Dataset, contentDescription = null, tint = K.Blue, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Permanent memory vault", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("SQLite ledger with update/delete triggers", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                    }
                    StatusPill("APPEND-ONLY", K.Mint, pulsing = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    VaultCell("TRADES", ledger.trades.toString(), K.Bone, Modifier.weight(1f))
                    VaultCell("EVENTS", ledger.events.toString(), K.Bone, Modifier.weight(1f))
                    VaultCell("LEARNINGS", ledger.learningEvents.toString(), K.Mint, Modifier.weight(1f))
                    VaultCell("VERSIONS", ledger.strategies.toString(), K.Amber, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(K.Blue.copy(alpha = 0.07f)).padding(11.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = K.Blue, modifier = Modifier.size(15.dp).padding(top = 1.dp))
                    Text(
                        "Retention: permanent. There is no clear-memory button, no reset endpoint and no pruning job. Backups preserve the same append-only tables.",
                        style = MaterialTheme.typography.bodySmall,
                        color = K.Muted,
                    )
                }
            }
        }

        SectionLabel(
            text = "Strategy shelf",
            trailing = { Text("promote every 25 closed trades", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        if (activeStrategies.isEmpty()) {
            Text("Strategies are created the first time a symbol is evaluated.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                activeStrategies.forEach { strategy ->
                    StrategyCard(strategy, snapshot.account.currency, archived = false)
                }
            }
        }
        if (archived.isNotEmpty()) {
            SectionLabel(text = "Retained versions")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                archived.forEach { strategy -> StrategyCard(strategy, snapshot.account.currency, archived = true) }
            }
        }

        SectionLabel(text = "How the crew learns")
        Panel(padding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                LearningStep("01", "Attribute", "When a trade closes, each voting agent is credited or penalised by the realised R-multiple, depending on whether it agreed with the executed side.", K.Amber)
                LearningStep("02", "Adjust", "Weights move by a bounded exponential update scaled by confidence. They stay between 0.35× and 2.5× and are stored per agent, per symbol.", K.Mint)
                LearningStep("03", "Promote", "Every 25 closed trades the current weight set is frozen into a new strategy version. Older versions stay in the ledger forever.", K.Blue)
            }
        }

        SectionLabel(text = "Hard guardrails in force")
        Panel(padding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GuardRow("Risk per trade", "${String.format(Locale.US, "%.2f", config.riskPerTradePct)}% equity")
                GuardRow("Daily loss latch", "${String.format(Locale.US, "%.2f", config.maxDailyLossPct)}% · disarms until next UTC day")
                GuardRow("Max open positions", "${config.maxOpenPositions} total · ${config.maxPositionsPerSymbol} per symbol")
                GuardRow("Consensus gate", "${pct(config.minConsensus * 100.0, 0)} weighted · ${config.minAgreeingAgents} agents minimum")
                GuardRow("In-process budget", "${config.targetCycleMs.toInt()} ms · entries skipped if exceeded")
                GuardRow("Profit bank", if (config.partialTpEnabled) "partial ${pct(config.partialTpFraction * 100.0, 0)} at ${config.partialTpR}R" else "partial bank off")
                GuardRow("Trail", if (config.trailingEnabled) "starts ${config.trailStartR}R · locks ${pct((1 - config.trailLockRatio) * 100.0, 0)} of peak" else "trail off")
                GuardRow("Cooldown", "${config.cooldownSeconds}s per symbol after a close")
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun VaultCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(13.dp)).background(K.Surface2.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonoText(value, size = 17.sp, color = color, weight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.8.sp), color = K.Faint)
    }
}

@Composable
private fun StrategyCard(strategy: StrategyDto, currency: String, archived: Boolean) {
    val accent = if (archived) K.Muted else K.Amber
    val weights = extractWeights(strategy)
    Panel(accent = if (archived) null else K.Amber.copy(alpha = 0.45f), padding = 15.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("FUSION · ${strategy.symbol}", style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.6.sp), fontWeight = FontWeight.Bold)
                        StatusPill(if (archived) "ARCHIVE v${strategy.version}" else "LIVE v${strategy.version}", accent, pulsing = false)
                    }
                    Text(strategy.name, style = MaterialTheme.typography.bodySmall, color = K.Muted, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End) {
                    MonoText(signedMoney(strategy.pnl, currency), size = 12.sp, color = if (strategy.pnl >= 0) K.Mint else K.Coral, weight = FontWeight.Bold)
                    Text("${strategy.trades} trades", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = K.Faint)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MiniStat("WIN RATE", if (strategy.trades > 0) pct(strategy.winRate) else "--", if (strategy.winRate >= 50) K.Mint else K.Muted)
                MiniStat("WINS", "${strategy.wins}", K.Muted)
                MiniStat("WEIGHT", "×${String.format(Locale.US, "%.2f", strategy.weight)}", K.Amber)
            }
            if (weights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("LEARNED AGENT WEIGHTS", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 1.1.sp), color = K.Faint)
                    weights.entries.sortedByDescending { it.value }.take(5).forEach { (agent, weight) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(agent.substringAfter("·").trim().ifBlank { agent }.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = K.Muted, modifier = Modifier.width(62.dp))
                            ConfidenceBar(fraction = (weight / 2.5).toFloat().coerceIn(0f, 1f), color = if (weight >= 1.0) K.Mint else K.Coral, modifier = Modifier.weight(1f), height = 4.dp)
                            MonoText(String.format(Locale.US, "×%.2f", weight), size = 9.sp, color = K.Bone, modifier = Modifier.width(38.dp))
                        }
                    }
                }
            } else {
                Text("Weights appear after the first closed trade.", style = MaterialTheme.typography.bodySmall, color = K.Faint)
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.8.sp), color = K.Faint)
        MonoText(value, size = 11.sp, color = color, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun LearningStep(number: String, title: String, body: String, accent: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f)).border(1.dp, accent.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            MonoText(number, size = 9.sp, color = accent, weight = FontWeight.Bold)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Muted)
        }
    }
}

@Composable
private fun GuardRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = K.Muted)
        Text(value, style = MaterialTheme.typography.labelLarge, color = K.Bone, fontWeight = FontWeight.Medium)
    }
}

private fun extractWeights(strategy: StrategyDto): Map<String, Double> {
    val params = strategy.params as? JsonObject ?: return emptyMap()
    val weights = params["weights"] as? JsonObject ?: return emptyMap()
    return weights.mapNotNull { (key, value) ->
        val number = runCatching { value.jsonPrimitive.doubleOrNull }.getOrNull()
        if (number != null) key to number else null
    }.toMap()
}
