package ai.kestrel.desk.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.BuildConfig
import ai.kestrel.desk.DeskViewModel
import ai.kestrel.desk.UiState
import ai.kestrel.desk.data.ConnectRequest
import ai.kestrel.desk.data.ProviderDto
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

private val ACCENTS = listOf(K.Amber, K.Blue, K.Mint, K.Violet, K.Coral)
private val DEFAULT_SYMBOLS = listOf(
    "XAUUSD", "XAGUSD", "BTCUSD", "ETHUSD", "SOLUSD", "XRPUSD", "LTCUSD", "EURUSD",
    "GBPUSD", "USDJPY", "AUDUSD", "USDCAD", "NZDUSD", "USDCHF",
)
private val QUICK_SYMBOLS = listOf(
    "XAUUSD", "XAGUSD", "BTCUSD", "ETHUSD", "SOLUSD", "XRPUSD", "LTCUSD", "BNBUSD", "DOGEUSD",
    "EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCAD", "NZDUSD", "USDCHF", "EURJPY", "GBPJPY", "EURGBP",
    "US30", "NAS100", "SPX500",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrokerSetupScreen(ui: UiState, viewModel: DeskViewModel) {
    val snapshot = ui.snapshot ?: return
    val account = snapshot.account
    val providers = snapshot.providers.ifEmpty {
        listOf(ProviderDto("icmarkets", "IC Markets", "Global", listOf("ICMarketsSC-MT5", "ICMarketsSC-Demo")), ProviderDto("deriv", "Deriv", "Global", listOf("DerivSVG-Server", "Deriv-Demo")))
    }
    var step by rememberSaveable { mutableIntStateOf(if (account.login.isNotBlank() || account.providerId.isNotBlank()) 1 else 0) }
    var providerId by rememberSaveable { mutableStateOf(account.providerId.ifBlank { "" }) }
    var server by rememberSaveable { mutableStateOf(account.server) }
    var host by rememberSaveable { mutableStateOf(account.webtermHost) }
    var login by rememberSaveable { mutableStateOf(account.login) }
    var password by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }

    var riskPct by rememberSaveable { mutableStateOf(snapshot.config.riskPerTradePct.toFloat()) }
    var dailyLoss by rememberSaveable { mutableStateOf(snapshot.config.maxDailyLossPct.toFloat()) }
    var maxOpen by rememberSaveable { mutableIntStateOf(snapshot.config.maxOpenPositions) }
    var minAgree by rememberSaveable { mutableIntStateOf(snapshot.config.minAgreeingAgents) }
    var symbols by remember { mutableStateOf(snapshot.config.symbols.ifEmpty { DEFAULT_SYMBOLS.take(8) }.toSet()) }

    val selectedProvider = providers.firstOrNull { it.id == providerId }
    val inFlight = account.status == "connecting"
    val errorText = ui.error ?: account.statusDetail.takeIf { account.status == "error" && it.isNotBlank() }

    LaunchedEffect(account.status) {
        if (account.status == "error") step = 1
    }
    BackHandler(enabled = step > 0 && !inFlight) { step -= 1 }

    KestrelBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KestrelMark(modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("NEW LIVE LINK", style = MaterialTheme.typography.labelSmall, color = K.Amber, letterSpacing = 2.sp)
                    Text("Connect your MT5 account", style = MaterialTheme.typography.titleLarge)
                }
                StatusPill("STEP ${step + 1}/3", K.Muted, pulsing = false)
            }
            Spacer(Modifier.height(22.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Broker", "Account", "Risk").forEachIndexed { index, label ->
                    val active = index == step
                    val done = index < step
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (active) K.Amber else if (done) K.Mint.copy(alpha = 0.65f) else K.Line),
                        )
                        Text(
                            label.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                            color = if (active) K.Bone else K.Faint,
                        )
                    }
                }
            }
            Spacer(Modifier.height(22.dp))

            if (inFlight) {
                ConnectingPanel(account.statusDetail, account.state)
                return@Column
            }

            if (errorText != null) {
                ErrorBanner(errorText)
                Spacer(Modifier.height(12.dp))
            }

            when (step) {
                0 -> {
                    Text("Pick your broker", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "This selects your MT5 server presets. Orders always route to the real broker account you enter next.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = K.Muted,
                    )
                    Spacer(Modifier.height(18.dp))
                    providers.chunked(2).forEachIndexed { rowIndex, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            row.forEachIndexed { colIndex, provider ->
                                val index = rowIndex * 2 + colIndex
                                ProviderCard(
                                    provider = provider,
                                    index = index,
                                    selected = providerId == provider.id,
                                    accent = ACCENTS[index % ACCENTS.size],
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        providerId = provider.id
                                        if (provider.servers.isNotEmpty() && server !in provider.servers) server = provider.servers.first()
                                        if (provider.servers.isEmpty() && provider.id == "custom") server = ""
                                        viewModel.clearError()
                                    },
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    KButton(
                        text = "Continue to MT5 account",
                        onClick = { step = 1 },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = selectedProvider != null,
                        icon = Icons.Rounded.ArrowForward,
                    )
                }
                1 -> {
                    val accent = ACCENTS[(providers.indexOfFirst { it.id == providerId }.coerceAtLeast(0)) % ACCENTS.size]
                    Panel(accent = accent, padding = 16.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ProviderBadge(selectedProvider?.name ?: "MT5", accent, 42.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(selectedProvider?.name ?: "MetaTrader 5", style = MaterialTheme.typography.titleMedium)
                                Text("Master password is required for live order routing", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                            }
                            Text("LIVE", style = MaterialTheme.typography.labelSmall, color = K.Mint, letterSpacing = 1.4.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("MT5 credentials", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Enter the exact credentials from your broker terminal. Kestrel connects through your broker’s MT5 Web Terminal using only these MT5 credentials and places real orders on this account.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = K.Muted,
                    )
                    Spacer(Modifier.height(16.dp))
                    KTextField(
                        value = login,
                        onValueChange = { login = it.filter(Char::isDigit).take(16); viewModel.clearError() },
                        label = "MT5 account number",
                        placeholder = "e.g. 12345678",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(Modifier.height(10.dp))
                    KTextField(
                        value = password,
                        onValueChange = { password = it; viewModel.clearError() },
                        label = "MT5 master password",
                        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { reveal = !reveal }) {
                                Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = "Toggle password", tint = K.Muted)
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    KTextField(
                        value = server,
                        onValueChange = { server = it; viewModel.clearError() },
                        label = "MT5 server",
                        placeholder = "e.g. DerivSVG-Server or ICMarketsSC-MT5",
                        supportingText = "Use the exact server name from your MT5 login window. Any broker is supported.",
                    )
                    Spacer(Modifier.height(10.dp))
                    KTextField(
                        value = host,
                        onValueChange = { host = it; viewModel.clearError() },
                        label = "Web Terminal host (optional)",
                        placeholder = "leave blank to discover automatically",
                        supportingText = "Optional override such as mt5web.icmarkets.com. Kestrel resolves it from the server name when blank.",
                    )
                    if (selectedProvider != null && selectedProvider.servers.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("COMMON SERVERS", style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.3.sp)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            selectedProvider.servers.forEach { candidate ->
                                SelectChip(text = candidate, selected = server == candidate, accent = K.Amber) { server = candidate }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Panel(padding = 14.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = K.Amber, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                            Text(
                                "Security: credentials travel only over TLS to your desk and are encrypted at rest. The password is not kept on this phone. If the server is a broker demo, it will be labelled BROKER DEMO in the app; Kestrel never simulates fills.",
                                style = MaterialTheme.typography.bodySmall,
                                color = K.Muted,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton(text = "Back", onClick = { step = 0 }, modifier = Modifier.weight(1f), icon = Icons.Rounded.ArrowBack, color = K.Muted)
                        KButton(
                            text = "Risk controls",
                            onClick = { step = 2; viewModel.clearError() },
                            modifier = Modifier.weight(1.4f),
                            enabled = login.isNotBlank() && password.isNotBlank() && server.isNotBlank() && selectedProvider != null,
                            icon = Icons.Rounded.ArrowForward,
                        )
                    }
                }
                else -> {
                    Text("Set the guardrails", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Hard risk limits are enforced by the desk before any order reaches your broker. You can tighten them later.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = K.Muted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Panel(accent = K.Amber, padding = 18.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingSlider(
                                label = "Risk per trade",
                                valueText = String.format(java.util.Locale.US, "%.1f%% of equity", riskPct),
                                value = riskPct,
                                range = 0.1f..2.0f,
                                steps = 18,
                                onChange = { riskPct = (it * 10).roundToInt() / 10f },
                            )
                            SettingSlider(
                                label = "Daily loss latch",
                                valueText = String.format(java.util.Locale.US, "%.2f%% · disarm on breach", dailyLoss),
                                value = dailyLoss,
                                range = 0.5f..5.0f,
                                steps = 17,
                                accent = K.Coral,
                                onChange = { dailyLoss = (it * 4).roundToInt() / 4f },
                            )
                            Spacer(Modifier.height(4.dp))
                            CounterRow(label = "Max open positions", value = maxOpen, range = 1..8, onChange = { maxOpen = it })
                            CounterRow(label = "Agents required to agree", value = minAgree, range = 2..5, suffix = "of 5", onChange = { minAgree = it })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    SectionLabel("Universe · ${symbols.size} selected")
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QUICK_SYMBOLS.forEach { symbol ->
                            SelectChip(text = symbol, selected = symbol in symbols, accent = K.Amber) {
                                symbols = if (symbol in symbols) {
                                    if (symbols.size > 1) symbols - symbol else symbols
                                } else if (symbols.size < 40) symbols + symbol else symbols
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Defaults cover gold, silver, crypto and major FX. Your broker's exact symbol suffix is resolved automatically (for example XAUUSDm).",
                        style = MaterialTheme.typography.bodySmall,
                        color = K.Faint,
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton(text = "Back", onClick = { step = 1 }, modifier = Modifier.weight(1f), icon = Icons.Rounded.ArrowBack, color = K.Muted, enabled = !ui.busy)
                        KButton(
                            text = "Connect live account",
                            onClick = {
                                val patch = buildJsonObject {
                                    put("symbols", buildJsonArray { symbols.sorted().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                                    put("risk_per_trade_pct", riskPct.toDouble())
                                    put("max_daily_loss_pct", dailyLoss.toDouble())
                                    put("max_open_positions", maxOpen)
                                    put("min_agreeing_agents", minAgree)
                                }
                                viewModel.connectBroker(
                                    ConnectRequest(
                                        providerId = providerId,
                                        providerName = selectedProvider?.name ?: "MetaTrader 5",
                                        login = login.trim(),
                                        password = password,
                                        server = server.trim(),
                                        host = host.trim(),
                                    ),
                                    patch,
                                )
                            },
                            modifier = Modifier.weight(1.6f),
                            enabled = login.isNotBlank() && password.isNotBlank() && server.isNotBlank() && !ui.busy,
                            loading = ui.busy,
                            icon = Icons.Rounded.Lock,
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(K.Coral.copy(alpha = 0.10f))
            .border(1.dp, K.Coral.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = K.Coral, modifier = Modifier.size(18.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = K.Coral)
    }
}

@Composable
private fun ConnectingPanel(detail: String, state: String) {
    Panel(accent = K.Amber, padding = 22.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(color = K.Amber, strokeWidth = 2.5.dp, modifier = Modifier.size(44.dp))
            Text("Bringing your terminal online", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(
                detail.ifBlank { "Connecting to your broker’s MT5 Web Terminal, signing in and synchronizing symbols." },
                style = MaterialTheme.typography.bodyMedium,
                color = K.Muted,
                textAlign = TextAlign.Center,
            )
            StatusPill(state, K.Amber, pulsing = true)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                ConnectionStep("Account registered on your private desk", done = true)
                ConnectionStep("Web Terminal link established", done = false)
                ConnectionStep("Broker handshake and symbol sync", done = false)
                ConnectionStep("Live quote subscription", done = false)
            }
            Text(
                "This usually takes 1-3 minutes. You can lock the phone; the desk keeps working and this screen updates automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = K.Faint,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ConnectionStep(label: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(
            modifier = Modifier.size(16.dp).clip(CircleShape).background(if (done) K.Mint.copy(alpha = 0.16f) else K.Surface3),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Rounded.Check, contentDescription = null, tint = K.Mint, modifier = Modifier.size(11.dp))
            else Box(Modifier.size(5.dp).clip(CircleShape).background(K.Faint))
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (done) K.Bone else K.Muted)
    }
}

@Composable
private fun StepHeading(number: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number, style = MaterialTheme.typography.labelSmall, color = K.Amber, letterSpacing = 1.5.sp)
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ProviderBadge(name: String, accent: Color, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val initials = name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "MT" }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, style = MaterialTheme.typography.titleMedium.copy(fontFamily = SpaceGrotesk), color = accent, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProviderCard(
    provider: ProviderDto,
    index: Int,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.09f) else K.Surface.copy(alpha = 0.94f))
            .border(1.dp, if (selected) accent.copy(alpha = 0.75f) else K.Line, shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProviderBadge(provider.name, accent, 38.dp)
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, if (selected) accent else K.Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(provider.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                if (provider.servers.isEmpty()) "Custom MT5 server" else "${provider.servers.size} server presets",
                style = MaterialTheme.typography.bodySmall,
                color = K.Muted,
                maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(String.format(java.util.Locale.US, "%02d", index + 1), style = MaterialTheme.typography.labelSmall, color = K.Faint)
            Text(provider.region.uppercase(), style = MaterialTheme.typography.labelSmall, color = accent.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun SelectChip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(100.dp)
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
        color = if (selected) accent else K.Muted,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.13f) else K.Surface2.copy(alpha = 0.6f))
            .border(1.dp, if (selected) accent.copy(alpha = 0.55f) else K.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    accent: Color = K.Amber,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            MonoText(valueText, size = 11.sp, color = accent)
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
private fun CounterRow(label: String, value: Int, range: IntRange, suffix: String = "", onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (suffix.isNotEmpty()) Text(suffix, style = MaterialTheme.typography.bodySmall, color = K.Faint)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StepButton(Icons.Rounded.Remove, enabled = value > range.first) { onChange((value - 1).coerceIn(range)) }
            MonoText(value.toString(), size = 16.sp, color = K.Bone, weight = FontWeight.Bold, modifier = Modifier.width(22.dp), textAlign = TextAlign.Center)
            StepButton(Icons.Rounded.Add, enabled = value < range.last) { onChange((value + 1).coerceIn(range)) }
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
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
