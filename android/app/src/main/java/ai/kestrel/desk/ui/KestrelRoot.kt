package ai.kestrel.desk.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kestrel.desk.DeskViewModel
import ai.kestrel.desk.UiState
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk

private data class RailItem(val label: String, val icon: ImageVector)

private val RAIL = listOf(
    RailItem("Desk", Icons.Rounded.Radar),
    RailItem("Crew", Icons.Rounded.Groups),
    RailItem("Book", Icons.Rounded.ReceiptLong),
    RailItem("Lab", Icons.Rounded.Science),
    RailItem("Academy", Icons.Rounded.PlayCircle),
)

@Composable
fun KestrelRoot(viewModel: DeskViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snapshot = ui.snapshot
    when {
        ui.booting -> BootScreen()
        snapshot == null -> OfflinePairScreen(
            ui = ui,
            onRetry = viewModel::refresh,
            onForget = viewModel::resetLocalDesk,
        )
        else -> {
            val setupRequired = !snapshot.account.connected ||
                snapshot.account.status in setOf("unpaired", "disconnected", "error", "connecting")
            if (setupRequired) {
                BrokerSetupScreen(ui = ui, viewModel = viewModel)
            } else {
                MainShell(ui = ui, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun BootScreen() {
    KestrelBackground {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                KestrelMark(modifier = Modifier.size(82.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("KESTREL NINE", style = MaterialTheme.typography.titleLarge, letterSpacing = 4.sp, fontWeight = FontWeight.Bold)
                    Text("LIVE EXECUTION DESK", style = MaterialTheme.typography.labelSmall, color = K.Amber, letterSpacing = 2.2.sp)
                }
                CircularProgressIndicator(color = K.Amber, strokeWidth = 2.dp, modifier = Modifier.size(22.dp).padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun OfflinePairScreen(ui: UiState, onRetry: () -> Unit, onForget: () -> Unit) {
    KestrelBackground {
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            KestrelMark(modifier = Modifier.size(76.dp))
            Spacer(Modifier.height(22.dp))
            Text("Local desk offline", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                ui.error ?: "The local execution desk is not running. Start it from the terminal with ./scripts/run_mobile.sh.",
                style = MaterialTheme.typography.bodyMedium,
                color = K.Muted,
            )
            Spacer(Modifier.height(6.dp))
            MonoText(ui.baseUrl, size = 11.sp, color = K.Faint, maxLines = 2)
            Spacer(Modifier.height(24.dp))
            KButton(text = "Retry connection", onClick = onRetry, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.Radar)
            Spacer(Modifier.height(10.dp))
            Text(
                "Run in Horus/Termux:  ./scripts/run_mobile.sh",
                style = MaterialTheme.typography.bodySmall,
                color = K.Faint,
            )
            Spacer(Modifier.height(6.dp))
            GhostButton(text = "Reset to local desk", onClick = onForget, modifier = Modifier.fillMaxWidth(), color = K.Muted)
        }
    }
}

@Composable
private fun MainShell(ui: UiState, viewModel: DeskViewModel) {
    val snapshot = ui.snapshot ?: return
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var webUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var webTitle by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(ui.noticeNonce) {
        ui.notice?.let {
            snackbar.showSnackbar(it, withDismissAction = true)
            viewModel.clearNotice()
        }
    }
    LaunchedEffect(tab) {
        if (tab == 2) viewModel.loadTrades()
    }
    BackHandler(enabled = webUrl != null) { webUrl = null }

    if (webUrl != null) {
        WebScreen(url = webUrl!!, title = webTitle, onBack = { webUrl = null })
        return
    }

    KestrelBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(ui = ui, onSettings = { showSettings = true })
                if (ui.offline) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(K.Coral.copy(alpha = 0.12f))
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PulseDot(K.Coral)
                        Text(
                            "LIVE LINK INTERRUPTED · retrying the desk",
                            style = MaterialTheme.typography.labelSmall,
                            color = K.Coral,
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> DeskScreen(ui = ui, viewModel = viewModel)
                        1 -> CrewScreen(ui = ui)
                        2 -> BookScreen(ui = ui, viewModel = viewModel)
                        3 -> LabScreen(ui = ui)
                        else -> AcademyScreen(onWatch = { title, url ->
                            webTitle = title
                            webUrl = url
                        })
                    }
                }
                BottomRail(selected = tab, onSelect = { tab = it })
            }
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
                    .navigationBarsPadding(),
            )
            if (ui.busy) {
                Dialog(
                    onDismissRequest = {},
                    properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                ) {
                    Panel(modifier = Modifier.fillMaxWidth(), accent = K.Amber, padding = 22.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            CircularProgressIndicator(color = K.Amber, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                            Column {
                                Text(ui.busyLabel ?: "Working...", style = MaterialTheme.typography.titleMedium)
                                Text("Talking to the live execution desk", style = MaterialTheme.typography.bodySmall, color = K.Muted)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(ui = ui, viewModel = viewModel, onDismiss = { showSettings = false })
    }
}

@Composable
private fun TopBar(ui: UiState, onSettings: () -> Unit) {
    val snapshot = ui.snapshot
    val account = snapshot?.account
    val armed = account?.armed == true
    val halted = account?.dailyHalted == true
    val pillText = when {
        ui.offline -> "OFFLINE"
        halted -> "RISK LATCH"
        armed -> "ARMED"
        else -> "STANDBY"
    }
    val pillColor = when {
        ui.offline -> K.Coral
        halted -> K.Coral
        armed -> K.Mint
        else -> K.Amber
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KestrelMark(modifier = Modifier.size(36.dp))
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "KESTREL NINE",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = SpaceGrotesk, letterSpacing = 2.4.sp),
                color = K.Bone,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "LIVE DESK · v${snapshot?.version ?: "0.1.0"}",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                color = K.Faint,
            )
        }
        StatusPill(text = pillText, color = pillColor, pulsing = armed && !ui.offline)
        Spacer(Modifier.width(4.dp))
        IconButton(
            onClick = onSettings,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(K.Surface2.copy(alpha = 0.7f)),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = K.Muted, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun BottomRail(selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(K.Surface.copy(alpha = 0.98f))
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RAIL.forEachIndexed { index, item ->
            val active = index == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(index) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (active) K.Amber.copy(alpha = 0.14f) else Color.Transparent)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Icon(
                        item.icon,
                        contentDescription = item.label,
                        tint = if (active) K.Amber else K.Faint,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Text(
                    item.label,
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp),
                    color = if (active) K.Bone else K.Faint,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
