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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.DeskViewModel
import ai.kestrel.desk.UiState
import ai.kestrel.desk.data.TradeDto
import ai.kestrel.desk.data.VoteDto
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookScreen(ui: UiState, viewModel: DeskViewModel) {
    val snapshot = ui.snapshot ?: return
    var filter by remember { mutableStateOf("all") }
    val stats = snapshot.stats
    LaunchedEffect(stats.totalTrades, stats.closedTrades) { viewModel.loadTrades() }
    val filtered = ui.trades.filter {
        when (filter) {
            "open" -> it.status == "open"
            "closed" -> it.status == "closed"
            else -> true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("The book remembers.", style = MaterialTheme.typography.headlineLarge)
                Text("Every fill, vote, partial and lesson is stored permanently. Metrics below are actual broker P&L, not projected.", style = MaterialTheme.typography.bodyMedium, color = K.Muted)
            }
            IconButton(onClick = { viewModel.loadTrades() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh book", tint = K.Muted)
            }
        }

        Panel(accent = if (stats.totalPnl >= 0) K.Mint.copy(alpha = 0.55f) else K.Coral.copy(alpha = 0.55f), padding = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("REALISED P&L · ALL TIME", style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.3.sp)
                        Spacer(Modifier.height(5.dp))
                        MonoText(
                            signedMoney(stats.totalPnl, snapshot.account.currency),
                            size = 28.sp,
                            color = if (stats.totalPnl >= 0) K.Mint else K.Coral,
                            weight = FontWeight.Bold,
                        )
                    }
                    StatusPill("${stats.closedTrades} CLOSED", K.Muted, pulsing = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    BookMetric("WIN RATE", if (stats.closedTrades > 0) pct(stats.winRate) else "--", "actual", Modifier.weight(1f))
                    BookMetric("PROFIT FACTOR", if (stats.closedTrades > 0) String.format(Locale.US, "%.2f", stats.profitFactor) else "--", "gross win/loss", Modifier.weight(1f))
                    BookMetric("MAX DRAWDOWN", if (stats.closedTrades > 0) money(stats.maxDrawdown, snapshot.account.currency) else "--", "closed curve", Modifier.weight(1f))
                }
                Sparkline(
                    values = stats.realizedCurve.ifEmpty { listOf(0.0, 0.0) }.map { it.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    color = if (stats.totalPnl >= 0) K.Mint else K.Coral,
                    baseline = 0f,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("avg win ${signedMoney(stats.averageWin)}", style = MaterialTheme.typography.labelSmall, color = K.Faint)
                    Text("avg loss ${signedMoney(stats.averageLoss)}", style = MaterialTheme.typography.labelSmall, color = K.Faint)
                    Text("open ${stats.openTrades}", style = MaterialTheme.typography.labelSmall, color = K.Faint)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            listOf("all" to "All ${ui.trades.size}", "open" to "Open ${ui.trades.count { it.status == "open" }}", "closed" to "Closed ${ui.trades.count { it.status == "closed" }}").forEach { (key, label) ->
                val selected = filter == key
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) K.Void else K.Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (selected) K.Amber else K.Surface2.copy(alpha = 0.7f))
                        .border(1.dp, if (selected) K.Amber else K.Line, RoundedCornerShape(100.dp))
                        .clickable { filter = key }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }

        if (filtered.isEmpty()) {
            Panel(padding = 8.dp) {
                EmptyState(
                    icon = Icons.Rounded.ReceiptLong,
                    title = if (ui.trades.isEmpty()) "The first chapter is blank" else "Nothing in this filter",
                    body = if (ui.trades.isEmpty()) "No trades have been routed yet. When the crew clears every gate and you arm the desk, each order and its agent votes will be recorded here permanently." else "Try another filter or refresh the book.",
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                filtered.forEach { trade ->
                    TradeCard(trade = trade, currency = snapshot.account.currency, onClick = { viewModel.openTrade(trade.id) })
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(K.Mint))
            Text(
                "Append-only ledger · ${snapshot.ledger.trades} trades · ${snapshot.ledger.events} events · no delete endpoint exists",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                color = K.Faint,
            )
        }
    }

    if (ui.tradeDetail != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeTradeDetail() },
            sheetState = sheetState,
            containerColor = K.Surface,
            contentColor = K.Bone,
            dragHandle = {
                Box(modifier = Modifier.padding(top = 10.dp).size(width = 42.dp, height = 4.dp).clip(RoundedCornerShape(100.dp)).background(K.Line))
            },
        ) {
            TradeDetailSheet(trade = ui.tradeDetail, currency = snapshot.account.currency)
        }
    }
}

@Composable
private fun BookMetric(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 1.0.sp), color = K.Faint)
        MonoText(value, size = 14.sp, color = K.Bone, weight = FontWeight.Bold)
        Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = K.Faint)
    }
}

@Composable
private fun TradeCard(trade: TradeDto, currency: String, onClick: () -> Unit) {
    val isBuy = trade.side == "BUY"
    val sideCol = if (isBuy) K.Mint else K.Coral
    val open = trade.status == "open"
    val pnlCol = if (trade.pnl >= 0) K.Mint else K.Coral
    Panel(modifier = Modifier.clickable(onClick = onClick), accent = if (open) K.Amber.copy(alpha = 0.55f) else null, padding = 15.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(sideCol.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (isBuy) "L" else "S", color = sideCol, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(trade.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusPill(trade.side, sideCol, pulsing = false)
                        if (open) StatusPill("OPEN", K.Amber, pulsing = true)
                    }
                    Text("${trade.volume} lots · ${dateTime(trade.openedAt)}", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    MonoText(if (open) "live" else signedMoney(trade.pnl, currency), size = 13.sp, color = if (open) K.Amber else pnlCol, weight = FontWeight.Bold)
                    Text(trade.closeReason?.let { eventTitle(it) } ?: "running", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = K.Faint, maxLines = 1)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = K.Faint, modifier = Modifier.size(18.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("in ${price(trade.entryPrice)}", style = MaterialTheme.typography.labelSmall, color = K.Muted)
                if (trade.exitPrice != null) Text("out ${price(trade.exitPrice)}", style = MaterialTheme.typography.labelSmall, color = K.Muted)
                if (trade.stopLoss != null) Text("SL ${price(trade.stopLoss)}", style = MaterialTheme.typography.labelSmall, color = K.Faint)
                if (trade.partialVolume > 0) Text("banked ${trade.partialVolume}", style = MaterialTheme.typography.labelSmall, color = K.Amber)
            }
        }
    }
}

@Composable
private fun TradeDetailSheet(trade: TradeDto, currency: String) {
    val isBuy = trade.side == "BUY"
    val sideCol = if (isBuy) K.Mint else K.Coral
    val pnlCol = if (trade.pnl >= 0) K.Mint else K.Coral
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(sideCol.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (isBuy) "L" else "S", color = sideCol, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("${trade.symbol} · ${trade.side}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("#${trade.id} · ${trade.strategy} v${trade.strategyVersion}", style = MaterialTheme.typography.bodySmall, color = K.Muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                MonoText(signedMoney(trade.pnl, currency), size = 16.sp, color = pnlCol, weight = FontWeight.Bold)
                Text(if (trade.status == "open") "OPEN POSITION" else "REALISED · ${trade.pnlSource}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = K.Faint)
            }
        }

        Panel(padding = 15.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyValue("Entry", price(trade.entryPrice), K.Bone, Modifier.weight(1f))
                    KeyValue("Exit", if (trade.exitPrice != null) price(trade.exitPrice) else "--", K.Bone, Modifier.weight(1f))
                    KeyValue("Volume", "${trade.volume} lots", K.Bone, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyValue("Risk at entry", money(trade.riskAmount, currency), K.Muted, Modifier.weight(1f))
                    KeyValue("Stop", price(trade.stopLoss), K.Coral, Modifier.weight(1f))
                    KeyValue("Target", price(trade.takeProfit), K.Mint, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyValue("Opened", dateTime(trade.openedAt), K.Muted, Modifier.weight(1f))
                    KeyValue("Closed", if (trade.closedAt != null) dateTime(trade.closedAt) else "--", K.Muted, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyValue("Exit reason", trade.closeReason?.let { eventTitle(it) } ?: "running", K.Amber, Modifier.weight(1f))
                    KeyValue("Partial bank", if (trade.partialVolume > 0) "${trade.partialVolume} lots" else "none", K.Amber, Modifier.weight(1f))
                }
            }
        }

        SectionLabel("Agent votes at entry")
        if (trade.votes.isEmpty()) {
            Text("No vote snapshot was stored for this trade.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                trade.votes.forEach { vote -> VoteDetailRow(vote) }
            }
        }

        SectionLabel("Ledger trail")
        if (trade.events.isEmpty()) {
            Text("Events are loaded from the append-only trade ledger.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                trade.events.forEach { event ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 5.dp).size(6.dp).clip(CircleShape).background(K.Amber))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(eventTitle(event.type), style = MaterialTheme.typography.titleSmall)
                            val info = (event.payload as? kotlinx.serialization.json.JsonObject)?.entries?.take(4)?.joinToString(" · ") { "${it.key}=${it.value}" } ?: ""
                            if (info.isNotBlank()) {
                                MonoText(info, size = 9.5.sp, color = K.Faint, weight = FontWeight.Normal, maxLines = 3)
                            }
                        }
                        MonoText(shortTime(event.ts), size = 9.sp, color = K.Faint)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun VoteDetailRow(vote: VoteDto) {
    val col = when {
        vote.direction > 0 -> K.Mint
        vote.direction < 0 -> K.Coral
        else -> K.Faint
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(K.Surface2.copy(alpha = 0.65f))
            .border(1.dp, K.Line, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(col.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (vote.direction > 0) "L" else if (vote.direction < 0) "S" else "–", color = col, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(vote.callsign.ifBlank { vote.agent.uppercase(Locale.US) }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                MonoText(pct(vote.confidence * 100.0, 0), size = 10.sp, color = col)
            }
            Text(vote.rationale, style = MaterialTheme.typography.bodySmall, color = K.Muted)
        }
    }
}
