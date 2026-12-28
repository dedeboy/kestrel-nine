package ai.kestrel.desk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.DeskViewModel
import ai.kestrel.desk.UiState
import ai.kestrel.desk.ui.theme.K
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.roundToInt

private val SETTINGS_SYMBOLS = listOf(
    "XAUUSD", "XAGUSD", "BTCUSD", "ETHUSD", "SOLUSD", "XRPUSD", "LTCUSD", "BNBUSD", "DOGEUSD",
    "EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCAD", "NZDUSD", "USDCHF", "EURJPY", "GBPJPY", "EURGBP",
    "US30", "NAS100", "SPX500",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(ui: UiState, viewModel: DeskViewModel, onDismiss: () -> Unit) {
    val snapshot = ui.snapshot ?: return
    val account = snapshot.account
    val config = snapshot.config
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var riskPct by rememberSaveable { mutableStateOf(config.riskPerTradePct.toFloat()) }
    var dailyLoss by rememberSaveable { mutableStateOf(config.maxDailyLossPct.toFloat()) }
    var minConsensus by rememberSaveable { mutableStateOf((config.minConsensus * 100).toFloat()) }
    var cycleMs by rememberSaveable { mutableStateOf(config.targetCycleMs.toFloat()) }
    var maxOpen by rememberSaveable { mutableStateOf(config.maxOpenPositions) }
    var minAgree by rememberSaveable { mutableStateOf(config.minAgreeingAgents) }
    var trailing by rememberSaveable { mutableStateOf(config.trailingEnabled) }
    var partialTp by rememberSaveable { mutableStateOf(config.partialTpEnabled) }
    var cooldown by rememberSaveable { mutableStateOf(config.cooldownSeconds) }
    var symbols by remember { mutableStateOf(config.symbols.toSet()) }
    var customSymbol by remember { mutableStateOf("") }
    var symbolError by remember { mutableStateOf<String?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = K.Surface,
        contentColor = K.Bone,
        dragHandle = {
            Box(modifier = Modifier.padding(top = 10.dp).size(width = 42.dp, height = 4.dp).clip(RoundedCornerShape(100.dp)).background(K.Line))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Desk controls", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Tighten the guardrails. Every change is written to the permanent event ledger.", style = MaterialTheme.typography.bodySmall, color = K.Muted)
            }

            // Account card
            Panel(padding = 15.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(account.broker.ifBlank { account.providerName }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("${account.providerName} · ${account.server}", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                        }
                        StatusPill(if (account.accountType == "REAL") "REAL FUNDS" else "BROKER ${account.accountType}", if (account.accountType == "REAL") K.Mint else K.Amber, pulsing = false)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyValue("LOGIN", account.login, K.Bone, Modifier.weight(1f))
                        KeyValue("EQUITY", money(account.equity, account.currency), K.Bone, Modifier.weight(1f))
                        KeyValue("FREE MARGIN", money(account.freeMargin, account.currency), K.Bone, Modifier.weight(1f))
                    }
                }
            }

            SectionLabel("Risk engine")
            Panel(padding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsSlider(
                        label = "Risk per trade",
                        valueText = String.format(Locale.US, "%.1f%% of equity", riskPct),
                        value = riskPct,
                        range = 0.1f..2.0f,
                        steps = 18,
                        accent = K.Amber,
                        onChange = { riskPct = (it * 10).roundToInt() / 10f },
                    )
                    SettingsSlider(
                        label = "Daily loss latch",
                        valueText = String.format(Locale.US, "%.2f%% · disarms desk", dailyLoss),
                        value = dailyLoss,
                        range = 0.5f..5.0f,
                        steps = 17,
                        accent = K.Coral,
                        onChange = { dailyLoss = (it * 4).roundToInt() / 4f },
                    )
                    SettingsSlider(
                        label = "Minimum consensus",
                        valueText = String.format(Locale.US, "%.0f%% weighted agreement", minConsensus),
                        value = minConsensus,
                        range = 25f..75f,
                        steps = 9,
                        accent = K.Mint,
                        onChange = { minConsensus = (it / 5f).roundToInt() * 5f },
                    )
                    SettingsSlider(
                        label = "In-process decision budget",
                        valueText = String.format(Locale.US, "%.1f ms · hard ceiling 9 ms", cycleMs),
                        value = cycleMs,
                        range = 3f..9f,
                        steps = 11,
                        accent = K.Blue,
                        onChange = { cycleMs = (it * 2f).roundToInt() / 2f },
                    )
                    Spacer(Modifier.height(4.dp))
                    SettingsCounter("Max open positions", maxOpen, 1..10, onChange = { maxOpen = it })
                    SettingsCounter("Agents required to agree", minAgree, 2..5, suffix = "of 5", onChange = { minAgree = it })
                    SettingsCounter("Cooldown after close", cooldown, 0..120, step = 5, suffix = "seconds", onChange = { cooldown = it })
                }
            }

            SectionLabel("Profit protection")
            Panel(padding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow(
                        title = "Bank partial profit",
                        body = "At ${config.partialTpR}R, close ${pct(config.partialTpFraction * 100.0, 0)} and let the rest run.",
                        checked = partialTp,
                        onChange = { partialTp = it },
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(K.LineSoft))
                    ToggleRow(
                        title = "Adaptive trail",
                        body = "After ${config.trailStartR}R, trail ${pct((1 - config.trailLockRatio) * 100.0, 0)} of peak profit and never give back a winner.",
                        checked = trailing,
                        onChange = { trailing = it },
                    )
                    Text(
                        "Break-even arms at ${config.breakevenR}R. Talon also closes a stale loser after ${config.timeStopSeconds / 60} minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = K.Faint,
                    )
                }
            }

            SectionLabel("Universe · ${symbols.size} symbols", trailing = { Text("max 40", style = MaterialTheme.typography.labelSmall, color = K.Faint) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SETTINGS_SYMBOLS.forEach { symbol ->
                    SelectableSymbol(symbol, symbol in symbols) {
                        symbols = if (symbol in symbols) {
                            if (symbols.size > 1) symbols - symbol else symbols
                        } else if (symbols.size < 40) symbols + symbol else symbols
                    }
                }
                symbols.filter { it !in SETTINGS_SYMBOLS }.forEach { symbol ->
                    SelectableSymbol(symbol, true) { symbols = symbols - symbol }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                KTextField(
                    value = customSymbol,
                    onValueChange = { customSymbol = it.uppercase(Locale.US).filter { ch -> ch.isLetterOrDigit() || ch in "._-#" }.take(24); symbolError = null },
                    label = "Add broker symbol",
                    placeholder = "e.g. US30 or XAUUSDm",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.weight(1f),
                    isError = symbolError != null,
                    supportingText = symbolError,
                )
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(K.Surface3)
                        .border(1.dp, K.Line, RoundedCornerShape(15.dp))
                        .clickable {
                            val candidate = customSymbol.trim().uppercase(Locale.US)
                            when {
                                candidate.length < 2 -> symbolError = "Symbol is too short"
                                symbols.contains(candidate) -> symbolError = "Already selected"
                                symbols.size >= 40 -> symbolError = "Maximum 40 symbols"
                                else -> {
                                    symbols = symbols + candidate
                                    customSymbol = ""
                                    symbolError = null
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add symbol", tint = K.Amber)
                }
            }
            Text("Symbols are mapped to your broker's exact names (including suffixes) when saved.", style = MaterialTheme.typography.bodySmall, color = K.Faint)

            KButton(
                text = "Save desk controls",
                onClick = {
                    val patch = buildJsonObject {
                        put("symbols", buildJsonArray { symbols.sorted().forEach { add(JsonPrimitive(it)) } })
                        put("risk_per_trade_pct", riskPct.toDouble())
                        put("max_daily_loss_pct", dailyLoss.toDouble())
                        put("min_consensus", (minConsensus / 100.0))
                        put("target_cycle_ms", cycleMs.toDouble())
                        put("max_open_positions", maxOpen)
                        put("min_agreeing_agents", minAgree)
                        put("cooldown_seconds", cooldown)
                        put("trailing_enabled", trailing)
                        put("partial_tp_enabled", partialTp)
                    }
                    viewModel.updateSettings(patch)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = symbols.isNotEmpty() && !ui.busy,
                icon = Icons.Rounded.Check,
            )

            SectionLabel("Broker link")
            Panel(padding = 15.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text(
                        "Disconnecting stops the agents but keeps every trade, weight and strategy version on the desk. Open positions remain protected by their broker-side stops.",
                        style = MaterialTheme.typography.bodySmall,
                        color = K.Muted,
                    )
                    GhostButton(
                        text = "Disconnect broker",
                        onClick = { confirmDisconnect = true },
                        modifier = Modifier.fillMaxWidth(),
                        color = K.Coral,
                        borderColor = K.Coral.copy(alpha = 0.4f),
                        icon = Icons.Rounded.LinkOff,
                        enabled = !ui.busy,
                    )
                }
            }

        }
    }

    if (confirmDisconnect) {
        ConfirmDialog(
            title = "Disconnect broker?",
            body = "The desk will stop streaming quotes and disarms. Trade memory stays permanent. Open positions keep their broker stops.",
            confirmText = "Disconnect",
            danger = true,
            onConfirm = {
                confirmDisconnect = false
                viewModel.disconnectBroker()
                onDismiss()
            },
            onDismiss = { confirmDisconnect = false },
        )
    }
}

@Composable
private fun SettingsSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    accent: Color,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            MonoText(valueText, size = 10.5.sp, color = accent)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = K.Surface3,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().height(36.dp),
        )
    }
}

@Composable
private fun SettingsCounter(label: String, value: Int, range: IntRange, step: Int = 1, suffix: String = "", onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (suffix.isNotEmpty()) Text(suffix, style = MaterialTheme.typography.bodySmall, color = K.Faint)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CounterButton(Icons.Rounded.Remove, enabled = value - step >= range.first) { onChange((value - step).coerceIn(range)) }
            MonoText(value.toString(), size = 15.sp, color = K.Bone, weight = FontWeight.Bold, modifier = Modifier.width(30.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            CounterButton(Icons.Rounded.Add, enabled = value + step <= range.last) { onChange((value + step).coerceIn(range)) }
        }
    }
}

@Composable
private fun CounterButton(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(K.Surface3)
            .border(1.dp, K.Line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) K.Bone else K.Faint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = K.Muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = K.Void,
                checkedTrackColor = K.Amber,
                uncheckedThumbColor = K.Muted,
                uncheckedTrackColor = K.Surface3,
                uncheckedBorderColor = K.Line,
            ),
        )
    }
}

@Composable
private fun SelectableSymbol(symbol: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(100.dp)
    Text(
        symbol,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
        color = if (selected) K.Amber else K.Muted,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) K.Amber.copy(alpha = 0.13f) else K.Surface2.copy(alpha = 0.6f))
            .border(1.dp, if (selected) K.Amber.copy(alpha = 0.55f) else K.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
