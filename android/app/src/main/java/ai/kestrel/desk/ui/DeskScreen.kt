package ai.kestrel.desk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.DeskViewModel
import ai.kestrel.desk.UiState
import ai.kestrel.desk.data.EventDto
import ai.kestrel.desk.data.PositionDto
import ai.kestrel.desk.data.SignalDto
import ai.kestrel.desk.data.VoteDto
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

@Composable
fun DeskScreen(ui: UiState, viewModel: DeskViewModel) {
    val snapshot = ui.snapshot ?: return
    val account = snapshot.account
    val signals = snapshot.signals
    var focus by rememberSaveable { mutableStateOf(signals.firstOrNull()?.symbol ?: snapshot.desk.activeSymbols.firstOrNull().orEmpty()) }
    LaunchedEffect(signals.map { it.symbol }) {
        if (focus.isBlank() || signals.none { it.symbol == focus }) {
            focus = signals.firstOrNull()?.symbol ?: snapshot.desk.activeSymbols.firstOrNull().orEmpty()
        }
    }
    var confirmFlatten by remember { mutableStateOf(false) }
    var pendingClose by remember { mutableStateOf<String?>(null) }
    val signal = signals.firstOrNull { it.symbol == focus }
    val stateCol = stateColor(account.state)
    val pnlColor = when {
        account.dailyPnl > 0.0 -> K.Mint
        account.dailyPnl < 0.0 -> K.Coral
        else -> K.Muted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // ---------------------------------------------------------------- hero
        Panel(accent = stateCol, padding = 20.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    SectionLabel(
                        text = "Live account equity",
                        modifier = Modifier.weight(1f),
                        trailing = {
                            val tag = if (account.accountType == "REAL") "REAL FUNDS" else "BROKER ${account.accountType}"
                            val tagColor = if (account.accountType == "REAL") K.Mint else K.Amber
                            StatusPill(tag, tagColor, pulsing = false)
                        },
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = money(account.equity, account.currency),
                            size = 30.sp,
                            color = K.Bone,
                            weight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(pnlColor.copy(alpha = 0.12f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                MonoText(
                                    text = signedMoney(account.dailyPnl, account.currency),
                                    size = 11.sp,
                                    color = pnlColor,
                                    weight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                "today ${String.format(Locale.US, "%+.2f%%", account.dailyPnlPct)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = K.Muted,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("BALANCE", style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.3.sp)
                        MonoText(money(account.balance, account.currency), size = 12.sp, color = K.Muted)
                        Spacer(Modifier.height(5.dp))
                        Text("FREE MARGIN", style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.3.sp)
                        MonoText(money(account.freeMargin, account.currency), size = 12.sp, color = K.Muted)
                    }
                }
                val curve = snapshot.equityCurve.map { it.equity.toFloat() }.ifEmpty {
                    listOf(account.equity.toFloat(), account.equity.toFloat())
                }.let { values ->
                    if (values.size < 2) listOf(values.first(), values.first()) else values
                }
                Sparkline(
                    values = curve,
                    modifier = Modifier.fillMaxWidth().height(70.dp),
                    color = if (account.dailyPnl < 0) K.Coral else K.Mint,
                    baseline = account.dayStartEquity.toFloat().takeIf { it > 0f },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    MiniStat("TICKS", snapshot.desk.ticksProcessed.toString(), Modifier.weight(1f))
                    MiniStat("OPEN RISK", "${snapshot.positions.size}/${snapshot.config.maxOpenPositions}", Modifier.weight(1f))
                    MiniStat("LEVERAGE", "1:${account.leverage.toInt()}", Modifier.weight(1f))
                }

                if (account.accountType != "REAL") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(K.Amber.copy(alpha = 0.09f))
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = K.Amber, modifier = Modifier.size(15.dp))
                        Text(
                            "Broker ${account.accountType.lowercase(Locale.US)} account: orders route to your broker. Kestrel has no internal simulator.",
                            style = MaterialTheme.typography.bodySmall,
                            color = K.Amber,
                        )
                    }
                }
                if (account.dailyHalted) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(K.Coral.copy(alpha = 0.11f))
                            .border(1.dp, K.Coral.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = K.Coral, modifier = Modifier.size(17.dp))
                        Column {
                            Text("Daily loss latch is active", style = MaterialTheme.typography.titleSmall, color = K.Coral)
                            Text(
                                "The desk flattened its risk and disarmed itself. It will not re-arm until the next UTC day, even if you tap arm now.",
                                style = MaterialTheme.typography.bodySmall,
                                color = K.Muted,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (account.armed) {
                        KButton(
                            text = "STOP AGENTS",
                            onClick = { viewModel.arm(false) },
                            modifier = Modifier.weight(1f),
                            color = K.Surface3,
                            contentColor = K.Bone,
                            enabled = !ui.busy,
                            icon = Icons.Rounded.LockOpen,
                        )
                    } else {
                        KButton(
                            text = "START AGENTS",
                            onClick = { viewModel.arm(true) },
                            modifier = Modifier.weight(1f),
                            color = K.Mint,
                            contentColor = K.Void,
                            enabled = !ui.busy && !account.dailyHalted && account.tradeAllowed,
                            icon = Icons.Rounded.Bolt,
                        )
                    }
                    GhostButton(
                        text = "FLATTEN",
                        onClick = { confirmFlatten = true },
                        color = if (snapshot.positions.isEmpty()) K.Faint else K.Coral,
                        borderColor = if (snapshot.positions.isEmpty()) K.Line else K.Coral.copy(alpha = 0.5f),
                        enabled = !ui.busy && snapshot.positions.isNotEmpty(),
                        icon = Icons.Rounded.Close,
                        modifier = Modifier.width(124.dp),
                    )
                }
                Text(
                    if (account.armed) "Armed: qualified signals route real market orders. Sentinel, Talon and broker stops remain in control." else "Standby: agents keep learning on live data, but no orders are sent until you arm the desk.",
                    style = MaterialTheme.typography.bodySmall,
                    color = K.Faint,
                )
            }
        }

        // ---------------------------------------------------------------- consensus
        SectionLabel(
            text = "Consensus deck",
            trailing = {
                Text("5 voters · 3 minimum", style = MaterialTheme.typography.labelSmall, color = K.Faint)
            },
        )
        if (snapshot.desk.activeSymbols.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                snapshot.desk.activeSymbols.forEach { symbol ->
                    val selected = symbol == focus
                    val sig = signals.firstOrNull { it.symbol == symbol }
                    val dotColor = when {
                        sig == null -> K.Faint
                        sig.tradeable && sig.direction > 0 -> K.Mint
                        sig.tradeable && sig.direction < 0 -> K.Coral
                        else -> K.Muted
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) K.Amber.copy(alpha = 0.13f) else K.Surface2.copy(alpha = 0.65f))
                            .border(1.dp, if (selected) K.Amber.copy(alpha = 0.55f) else K.Line, RoundedCornerShape(100.dp))
                            .clickable { focus = symbol }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                        MonoText(symbol, size = 11.sp, color = if (selected) K.Amber else K.Muted, weight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Panel(accent = when {
            signal == null -> null
            signal.tradeable && signal.direction > 0 -> K.Mint
            signal.tradeable && signal.direction < 0 -> K.Coral
            else -> null
        }) {
            if (signal == null) {
                EmptyState(Icons.Rounded.Radar, "Reading the tape", "The five signal agents are building their first live window for this symbol.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(signal.symbol, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = SpaceGrotesk), fontWeight = FontWeight.Bold)
                                Text(signal.regime.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = K.Faint, modifier = Modifier.padding(bottom = 4.dp))
                            }
                            Text(
                                "Conductor · ${signal.agreeing} of ${signal.active} active agents agree",
                                style = MaterialTheme.typography.bodySmall,
                                color = K.Muted,
                            )
                        }
                        val label = if (signal.tradeable) signal.side?.uppercase(Locale.US) ?: "HOLD" else "HOLD"
                        val col = when {
                            signal.tradeable && signal.direction > 0 -> K.Mint
                            signal.tradeable && signal.direction < 0 -> K.Coral
                            else -> K.Muted
                        }
                        StatusPill(label, col, pulsing = signal.tradeable)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConfidenceBar(
                            fraction = signal.consensus.toFloat(),
                            color = if (signal.tradeable) (if (signal.direction >= 0) K.Mint else K.Coral) else K.Amber,
                            modifier = Modifier.weight(1f),
                            height = 7.dp,
                        )
                        MonoText(pct(signal.consensus * 100.0, 0), size = 13.sp, color = K.Bone, weight = FontWeight.Bold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                        signal.votes.forEach { vote ->
                            VoteCell(vote = vote, modifier = Modifier.weight(1f))
                        }
                        if (signal.votes.isEmpty()) {
                            Text("Waiting for votes...", style = MaterialTheme.typography.bodySmall, color = K.Faint)
                        }
                    }

                    Text(signal.reason, style = MaterialTheme.typography.bodyMedium, color = if (signal.tradeable) K.Bone else K.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                        KeyValue("Spread", price(signal.spread), K.Muted, Modifier.weight(1f))
                        KeyValue("Projected move", price(signal.projectedMove), K.Muted, Modifier.weight(1f))
                        KeyValue("Cost buffer", price(signal.costBuffer), K.Muted, Modifier.weight(1f))
                    }
                }
            }
        }

        // ---------------------------------------------------------------- latency
        SectionLabel(
            text = "Execution pulse",
            trailing = {
                val within = snapshot.latency.cycleP95Ms <= snapshot.latency.budgetMs
                StatusPill(if (within) "INSIDE BUDGET" else "OVER BUDGET", if (within) K.Mint else K.Coral, pulsing = false)
            },
        )
        Panel(padding = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    LatencyCell(
                        label = "In-process p95",
                        value = ms(snapshot.latency.cycleP95Ms),
                        sub = "decision path",
                        color = if (snapshot.latency.cycleP95Ms <= snapshot.latency.budgetMs) K.Mint else K.Coral,
                        modifier = Modifier.weight(1f),
                    )
                    LatencyCell(
                        label = "Broker round-trip p50",
                        value = ms(snapshot.latency.execP50Ms),
                        sub = "order call",
                        color = K.Blue,
                        modifier = Modifier.weight(1f),
                    )
                    LatencyCell(
                        label = "Budget",
                        value = "${snapshot.latency.budgetMs.toInt()} ms",
                        sub = "internal only",
                        color = K.Amber,
                        modifier = Modifier.weight(0.8f),
                    )
                }
                ConfidenceBar(
                    fraction = (snapshot.latency.withinBudgetPct / 100.0).toFloat(),
                    color = if (snapshot.latency.withinBudgetPct >= 99.0) K.Mint else K.Amber,
                    modifier = Modifier.fillMaxWidth(),
                    height = 6.dp,
                )
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    MonoText("p50 ${ms(snapshot.latency.cycleP50Ms)} · p99 ${ms(snapshot.latency.cycleP99Ms)} · ${snapshot.latency.cycleSamples} samples", size = 10.sp, color = K.Muted)
                    MonoText("${String.format(Locale.US, "%.1f", snapshot.latency.withinBudgetPct)}% ≤ budget", size = 10.sp, color = K.Mint)
                }
                Text(
                    "9 ms is the internal decision ceiling, measured in-process. Network and broker execution are separate and shown honestly; no app can promise a 9 ms broker fill.",
                    style = MaterialTheme.typography.bodySmall,
                    color = K.Faint,
                )
            }
        }

        // ---------------------------------------------------------------- positions
        SectionLabel(
            text = "Open book",
            trailing = { Text("${snapshot.positions.size} live · broker protected", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        if (snapshot.positions.isEmpty()) {
            Panel(padding = 10.dp) {
                EmptyState(
                    icon = Icons.Rounded.Shield,
                    title = "Flat and patient",
                    body = "No open risk. The desk only fires when ${snapshot.config.minAgreeingAgents}+ agents align, edge clears spread, and Sentinel approves.",
                    tint = K.Mint,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                snapshot.positions.forEach { position ->
                    PositionCard(position = position, currency = account.currency, onClose = { pendingClose = position.id })
                }
            }
        }

        // ---------------------------------------------------------------- tape
        SectionLabel(text = "Desk tape", trailing = { Text("append-only", style = MaterialTheme.typography.labelSmall, color = K.Faint) })
        Panel(padding = 16.dp) {
            val events = snapshot.events.takeLast(5).reversed()
            if (events.isEmpty()) {
                Text("No events yet. Live ticks and agent decisions will appear here.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    events.forEachIndexed { index, event ->
                        TapeRow(event = event)
                        if (index != events.lastIndex) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(K.LineSoft))
                        }
                    }
                }
            }
        }
    }

    if (confirmFlatten) {
        ConfirmDialog(
            title = "Flatten every position?",
            body = "This disarms the desk and sends market close orders for ${snapshot.positions.size} live position(s). Real P&L will be realised immediately.",
            confirmText = "Flatten & disarm",
            danger = true,
            onConfirm = {
                confirmFlatten = false
                viewModel.flatten()
            },
            onDismiss = { confirmFlatten = false },
        )
    }
    pendingClose?.let { id ->
        val pos = snapshot.positions.firstOrNull { it.id == id }
        ConfirmDialog(
            title = "Close ${pos?.symbol ?: "position"}?",
            body = "A market close order will be sent to your broker. This cannot be undone.",
            confirmText = "Close position",
            danger = true,
            onConfirm = {
                pendingClose = null
                viewModel.closePosition(id)
            },
            onDismiss = { pendingClose = null },
        )
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.2.sp)
        MonoText(value, size = 12.sp, color = K.Bone, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun VoteCell(vote: VoteDto, modifier: Modifier = Modifier) {
    val col = when {
        vote.direction > 0 -> K.Mint
        vote.direction < 0 -> K.Coral
        else -> K.Faint
    }
    val name = vote.callsign.substringAfter("·").trim().ifBlank { vote.agent.uppercase(Locale.US) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(K.Surface2.copy(alpha = 0.7f))
            .border(1.dp, col.copy(alpha = if (vote.direction == 0) 0.12f else 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.5.sp), color = K.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            modifier = Modifier
                .size(width = 22.dp, height = 3.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(K.Surface3),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(vote.confidence.toFloat().coerceIn(0f, 1f))
                    .height(3.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(col),
            )
        }
        MonoText(
            when {
                vote.direction > 0 -> "LONG"
                vote.direction < 0 -> "SHORT"
                else -> "FLAT"
            },
            size = 8.sp,
            color = if (vote.direction == 0) K.Faint else col,
            weight = FontWeight.Bold,
            maxLines = 1,
        )
        MonoText(pct(vote.confidence * 100.0, 0), size = 9.sp, color = K.Bone, maxLines = 1)
    }
}

@Composable
private fun LatencyCell(label: String, value: String, sub: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.9.sp), color = K.Faint, maxLines = 1)
        MonoText(value, size = 18.sp, color = color, weight = FontWeight.Bold, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = K.Faint)
    }
}

@Composable
private fun PositionCard(position: PositionDto, currency: String, onClose: () -> Unit) {
    val isBuy = position.side == "BUY"
    val accent = if (isBuy) K.Mint else K.Coral
    val pnlCol = if (position.profit >= 0.0) K.Mint else K.Coral
    Panel(accent = accent.copy(alpha = 0.6f), padding = 15.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (isBuy) "L" else "S", style = MaterialTheme.typography.titleMedium, color = accent, fontWeight = FontWeight.Bold)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(position.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusPill(position.side, accent, pulsing = false)
                        if (position.partialDone) StatusPill("PARTIAL BANKED", K.Amber, pulsing = false)
                    }
                    Text("${position.volume} lots · opened ${shortTime(position.openedAt)}", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    MonoText(signedMoney(position.profit, currency), size = 14.sp, color = pnlCol, weight = FontWeight.Bold)
                    Text("live P&L", style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KeyValue("Entry", price(position.openPrice), K.Bone, Modifier.weight(1f))
                KeyValue("Now", price(position.currentPrice), K.Bone, Modifier.weight(1f))
                KeyValue("Stop", price(position.stopLoss), K.Coral, Modifier.weight(1f))
                KeyValue("Target", price(position.takeProfit), K.Mint, Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Talon manages break-even, partial bank and trail on every tick.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp), color = K.Faint, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                GhostButton(text = "CLOSE", onClick = onClose, color = K.Coral, borderColor = K.Coral.copy(alpha = 0.4f), height = 36.dp)
            }
        }
    }
}

@Composable
private fun TapeRow(event: EventDto) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.padding(top = 5.dp).size(6.dp).clip(CircleShape).background(
                when {
                    event.type.contains("opened") || event.type.contains("armed") -> K.Mint
                    event.type.contains("reject") || event.type.contains("error") || event.type.contains("latch") || event.type.contains("failed") -> K.Coral
                    event.type.contains("approved") || event.type.contains("learning") || event.type.contains("promoted") -> K.Amber
                    else -> K.Blue
                }
            ),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(eventTitle(event.type), style = MaterialTheme.typography.titleSmall)
            val summary = eventSummary(event)
            if (summary.isNotBlank()) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = K.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        MonoText(shortTime(event.ts), size = 10.sp, color = K.Faint)
    }
}

private fun eventSummary(event: EventDto): String {
    val obj = event.payload as? JsonObject ?: return ""
    fun str(key: String): String? = (obj[key] as? JsonPrimitive)?.contentOrNull
    return when (event.type) {
        "trade_opened" -> "${str("symbol") ?: ""} ${str("side") ?: ""} ${str("volume") ?: ""} lots @ ${str("entry")?.take(9) ?: ""}"
        "trade_closed" -> "${str("symbol") ?: "Trade"} P&L ${str("pnl") ?: "?"} · ${eventTitle(str("reason") ?: "")}"
        "entry_approved" -> "${str("symbol") ?: ""} ${str("side") ?: ""} cleared at ${((str("consensus")?.toDoubleOrNull() ?: 0.0) * 100).toInt()}% consensus"
        "order_rejected" -> "${str("symbol") ?: ""} rejected: ${str("message") ?: str("code") ?: "broker error"}"
        "daily_loss_latch" -> "Equity ${str("equity") ?: "?"} hit daily floor from ${str("day_start_equity") ?: "?"}"
        "account_connected" -> "${str("broker") ?: "Broker"} connected · ${str("account_type") ?: ""} · ${str("symbols")?.take(40) ?: ""}"
        "desk_armed" -> "Live execution enabled on ${str("account_type") ?: "account"} account"
        "desk_disarmed" -> "New orders blocked; existing protection remains"
        "entry_stale" -> "${str("symbol") ?: ""} quote moved before dispatch; skipped"
        "latency_skip" -> "${str("symbol") ?: ""} missed ${str("budget_ms") ?: ""} ms internal budget"
        else -> ""
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = K.Surface,
        titleContentColor = K.Bone,
        textContentColor = K.Muted,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = K.Muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = if (danger) K.Coral else K.Amber, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = K.Muted)
            }
        },
    )
}
