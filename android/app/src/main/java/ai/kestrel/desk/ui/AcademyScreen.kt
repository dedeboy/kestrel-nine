package ai.kestrel.desk.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import java.net.URLEncoder

private enum class Art { EA, CONSENSUS, RISK, ROUTER, GOLD, CRYPTO, LATENCY, LEDGER }

private data class Lesson(
    val eyebrow: String,
    val title: String,
    val blurb: String,
    val query: String,
    val accent: Color,
    val art: Art,
)

private val LESSONS = listOf(
    Lesson("EA ANATOMY", "Inside an EA that survives", "Inputs, chart graphics, risk panels and the order logic behind modern Expert Advisors.", "expert advisor EA design graphics MetaTrader 5", K.Amber, Art.EA),
    Lesson("TEAM DESIGN", "Inside a multi-agent desk", "How specialist bots form independent views, disagree and still reach one decision.", "multi agent AI trading bot architecture", K.Blue, Art.CONSENSUS),
    Lesson("CAPITAL GUARD", "Risk first: the loss latch", "Position sizing, drawdown limits, early break-even, stepped trailing stops and time stops.", "scalping risk management expert advisor", K.Coral, Art.RISK),
    Lesson("LIVE ROUTING", "How MT5 orders actually move", "Terminal, Expert Advisor, cloud API and broker: the real path of a live market order.", "MetaTrader 5 live order execution API", K.Mint, Art.ROUTER),
    Lesson("METALS", "Gold scalping: reading the tape", "XAUUSD microstructure, spread behaviour and volatility around sessions.", "XAUUSD gold scalping strategy expert advisor", K.Amber, Art.GOLD),
    Lesson("CRYPTO", "Crypto scalping that never sleeps", "BTC and ETH pairs, weekend liquidity and volatility traps on MT5.", "bitcoin crypto scalping bot MetaTrader 5", K.Violet, Art.CRYPTO),
    Lesson("SYSTEMS", "Engineering fast decisions", "Event loops, tick pipelines, budgets and how to measure latency honestly.", "low latency trading system architecture", K.Blue, Art.LATENCY),
    Lesson("MEMORY", "Reading the ledger", "How an append-only trade journal becomes a learning system without rewriting history.", "trading journal analytics trading bot", K.Mint, Art.LEDGER),
)

@Composable
fun AcademyScreen(onWatch: (String, String) -> Unit) {
    val featured = LESSONS.first()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Field notes.", style = MaterialTheme.typography.headlineLarge)
            Text("Watch how Expert Advisors, multi-agent desks and live execution are built. Curated video searches open inside the app.", style = MaterialTheme.typography.bodyMedium, color = K.Muted)
        }

        // Featured lesson
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(K.Surface)
                .border(1.dp, K.Amber.copy(alpha = 0.42f), RoundedCornerShape(24.dp))
                .clickable { onWatch(featured.title, youtubeSearch(featured.query)) },
        ) {
            Column {
                Box(modifier = Modifier.fillMaxWidth().height(172.dp)) {
                    LessonArt(art = featured.art, accent = K.Amber, modifier = Modifier.fillMaxSize())
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp)
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(K.Amber),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Watch", tint = K.Void, modifier = Modifier.size(28.dp))
                    }
                    StatusPill("START HERE", K.Amber, modifier = Modifier.align(Alignment.TopStart).padding(14.dp), pulsing = false)
                }
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(featured.eyebrow, style = MaterialTheme.typography.labelSmall, color = K.Amber, letterSpacing = 1.6.sp)
                    Text(featured.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(featured.blurb, style = MaterialTheme.typography.bodyMedium, color = K.Muted)
                    Spacer(Modifier.height(2.dp))
                    Text("Open video search  →", style = MaterialTheme.typography.labelLarge, color = K.Amber)
                }
            }
        }

        SectionLabel(
            text = "Video library",
            trailing = { Text("${LESSONS.size} guided searches", style = MaterialTheme.typography.labelSmall, color = K.Faint) },
        )
        LESSONS.drop(1).forEach { lesson ->
            LessonCard(lesson = lesson, onClick = { onWatch(lesson.title, youtubeSearch(lesson.query)) })
        }

        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.Surface2.copy(alpha = 0.55f)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 4.dp).size(6.dp).clip(CircleShape).background(K.Faint))
            Text(
                "Videos are public YouTube content opened through an in-app browser. Kestrel does not host, own or endorse any creator's claims. Watch for education, not as a promise of profit.",
                style = MaterialTheme.typography.bodySmall,
                color = K.Faint,
            )
        }
    }
}

@Composable
private fun LessonCard(lesson: Lesson, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(K.Surface.copy(alpha = 0.94f))
            .border(1.dp, K.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().height(116.dp)) {
                LessonArt(art = lesson.art, accent = lesson.accent, modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(K.Void.copy(alpha = 0.72f))
                        .border(1.dp, lesson.accent.copy(alpha = 0.75f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Watch", tint = lesson.accent, modifier = Modifier.size(24.dp))
                }
                Text(
                    lesson.eyebrow,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 1.4.sp),
                    color = lesson.accent,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                )
            }
            Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(lesson.title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = SpaceGrotesk), fontWeight = FontWeight.SemiBold)
                Text(lesson.blurb, style = MaterialTheme.typography.bodySmall, color = K.Muted)
            }
        }
    }
}

private fun youtubeSearch(query: String): String =
    "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8")

@Composable
private fun LessonArt(art: Art, accent: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Base wash
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(accent.copy(alpha = 0.20f), K.Surface.copy(alpha = 0.0f), K.Blue.copy(alpha = 0.10f)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            )
        )
        // Fine grid
        val step = 22.dp.toPx()
        var gx = 0f
        while (gx < w) {
            drawLine(accent.copy(alpha = 0.055f), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
            gx += step
        }
        var gy = 0f
        while (gy < h) {
            drawLine(accent.copy(alpha = 0.055f), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
            gy += step
        }
        when (art) {
            Art.EA -> {
                val left = w * 0.10f
                val top = h * 0.20f
                val panelW = w * 0.46f
                val panelH = h * 0.62f
                drawRoundRect(K.Void.copy(alpha = 0.72f), Offset(left, top), Size(panelW, panelH), CornerRadius(12.dp.toPx(), 12.dp.toPx()))
                drawRoundRect(accent.copy(alpha = 0.55f), Offset(left, top), Size(panelW, panelH), CornerRadius(12.dp.toPx(), 12.dp.toPx()), style = Stroke(1.3.dp.toPx()))
                for (i in 0 until 5) {
                    val y = top + h * 0.11f + i * h * 0.085f
                    drawLine(if (i == 0) accent else K.Muted.copy(alpha = 0.55f), Offset(left + panelW * 0.10f, y), Offset(left + panelW * (0.42f + (i % 3) * 0.13f), y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
                // candles
                val baseX = w * 0.66f
                val candles = listOf(0.20f, 0.34f, 0.28f, 0.48f, 0.44f, 0.62f, 0.58f)
                candles.forEachIndexed { i, frac ->
                    val x = baseX + i * w * 0.036f
                    val topY = h * (0.78f - frac * 0.62f)
                    val bottomY = h * (0.80f - frac * 0.50f)
                    val col = if (i % 3 == 1) K.Coral.copy(alpha = 0.75f) else accent.copy(alpha = 0.85f)
                    drawLine(col, Offset(x, topY - h * 0.06f), Offset(x, bottomY + h * 0.06f), strokeWidth = 1.2.dp.toPx())
                    drawRoundRect(col, Offset(x - 3.2.dp.toPx(), topY), Size(6.4.dp.toPx(), (bottomY - topY).coerceAtLeast(4f)), CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()))
                }
            }
            Art.CONSENSUS -> {
                val cx = w * 0.26f
                val cy = h * 0.50f
                val points = listOf(
                    Offset(cx - w * 0.06f, cy - h * 0.26f), Offset(cx + w * 0.06f, cy - h * 0.14f),
                    Offset(cx + w * 0.08f, cy), Offset(cx + w * 0.05f, cy + h * 0.15f),
                    Offset(cx - w * 0.07f, cy + h * 0.26f),
                )
                val hub = Offset(w * 0.55f, cy)
                points.forEachIndexed { i, p ->
                    drawLine(if (i == 2) K.Mint.copy(alpha = 0.8f) else accent.copy(alpha = 0.5f), p, hub, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(K.Void, 9.dp.toPx(), p)
                    drawCircle(if (i == 2) K.Mint else accent, 9.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                    drawCircle(if (i == 2) K.Mint else accent, 3.dp.toPx(), p)
                }
                drawCircle(K.Void, 13.dp.toPx(), hub)
                drawCircle(accent, 13.dp.toPx(), hub, style = Stroke(2.2.dp.toPx()))
                // arrow to right
                val tip = Offset(w * 0.86f, cy)
                drawLine(K.Mint, hub, tip, strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(tip.x - 12.dp.toPx(), tip.y - 7.dp.toPx())
                    lineTo(tip.x - 12.dp.toPx(), tip.y + 7.dp.toPx())
                    close()
                }
                drawPath(head, K.Mint)
            }
            Art.RISK -> {
                val pts = listOf(0.18f to 0.36f, 0.28f to 0.24f, 0.38f to 0.34f, 0.50f to 0.60f, 0.60f to 0.74f, 0.70f to 0.62f, 0.82f to 0.42f, 0.92f to 0.26f)
                val path = Path()
                pts.forEachIndexed { i, (px, py) ->
                    val x = w * px
                    val y = h * py
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                drawLine(K.Coral.copy(alpha = 0.7f), Offset(w * 0.12f, h * 0.82f), Offset(w * 0.92f, h * 0.82f), strokeWidth = 1.5.dp.toPx())
                drawLine(K.Coral.copy(alpha = 0.4f), Offset(w * 0.12f, h * 0.82f), Offset(w * 0.92f, h * 0.82f), strokeWidth = 7.dp.toPx())
                // shield ring
                drawCircle(accent.copy(alpha = 0.14f), 21.dp.toPx(), Offset(w * 0.82f, h * 0.58f))
                drawCircle(accent.copy(alpha = 0.8f), 21.dp.toPx(), Offset(w * 0.82f, h * 0.58f), style = Stroke(2.dp.toPx()))
                drawLine(accent, Offset(w * 0.82f - 8.dp.toPx(), h * 0.58f), Offset(w * 0.82f - 2.dp.toPx(), h * 0.58f + 6.dp.toPx()), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                drawLine(accent, Offset(w * 0.82f - 2.dp.toPx(), h * 0.58f + 6.dp.toPx()), Offset(w * 0.82f + 9.dp.toPx(), h * 0.58f - 7.dp.toPx()), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
            Art.ROUTER -> {
                val startX = w * 0.12f
                val nodes = listOf(0.34f, 0.5f, 0.66f)
                val hub = Offset(w * 0.46f, h * 0.5f)
                nodes.forEach { f ->
                    val p = Offset(startX, h * f)
                    drawCircle(K.Void, 8.dp.toPx(), p)
                    drawCircle(accent, 8.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                    drawLine(accent.copy(alpha = 0.55f), p, hub, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
                drawRoundRect(K.Void, Offset(hub.x - 14.dp.toPx(), hub.y - 18.dp.toPx()), Size(28.dp.toPx(), 36.dp.toPx()), CornerRadius(7.dp.toPx(), 7.dp.toPx()))
                drawRoundRect(accent, Offset(hub.x - 14.dp.toPx(), hub.y - 18.dp.toPx()), Size(28.dp.toPx(), 36.dp.toPx()), CornerRadius(7.dp.toPx(), 7.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                val end = Offset(w * 0.84f, h * 0.5f)
                drawLine(K.Mint, hub, end, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(K.Mint.copy(alpha = 0.16f), 14.dp.toPx(), end)
                drawCircle(K.Mint, 14.dp.toPx(), end, style = Stroke(2.dp.toPx()))
                drawLine(K.Mint, Offset(end.x - 5.dp.toPx(), end.y), Offset(end.x - 1.dp.toPx(), end.y + 4.dp.toPx()), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(K.Mint, Offset(end.x - 1.dp.toPx(), end.y + 4.dp.toPx()), Offset(end.x + 6.dp.toPx(), end.y - 4.dp.toPx()), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
            Art.GOLD -> {
                val n = 8
                val baseY = h * 0.58f
                for (i in 0 until n) {
                    val x = w * 0.14f + i * (w * 0.70f / (n - 1))
                    val high = h * (0.28f + (i % 3) * 0.05f)
                    val low = h * (0.78f - (i % 4) * 0.04f)
                    val top = h * (0.40f - i * 0.016f + (i % 2) * 0.04f)
                    val bottom = top + h * 0.18f
                    val col = if (i % 2 == 0) accent else K.Bone.copy(alpha = 0.75f)
                    drawLine(col.copy(alpha = 0.75f), Offset(x, high), Offset(x, low), strokeWidth = 1.5.dp.toPx())
                    drawRoundRect(col, Offset(x - 5.dp.toPx(), top), Size(10.dp.toPx(), (bottom - top).coerceAtLeast(8f)), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
                }
                drawLine(accent.copy(alpha = 0.35f), Offset(w * 0.08f, baseY), Offset(w * 0.92f, baseY), strokeWidth = 1.2.dp.toPx())
            }
            Art.CRYPTO -> {
                val c = Offset(w * 0.5f, h * 0.5f)
                val r = h * 0.27f
                val hex = Path()
                for (i in 0 until 6) {
                    val angle = Math.toRadians(60.0 * i - 30.0)
                    val p = Offset(c.x + (Math.cos(angle) * r).toFloat(), c.y + (Math.sin(angle) * r).toFloat())
                    if (i == 0) hex.moveTo(p.x, p.y) else hex.lineTo(p.x, p.y)
                }
                hex.close()
                drawPath(hex, accent.copy(alpha = 0.14f))
                drawPath(hex, accent, style = Stroke(2.5.dp.toPx()))
                drawLine(accent, Offset(c.x, c.y - r * 0.45f), Offset(c.x, c.y + r * 0.45f), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(accent, Offset(c.x - r * 0.26f, c.y - r * 0.28f), Offset(c.x + r * 0.26f, c.y - r * 0.28f), strokeWidth = 2.3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(accent, Offset(c.x - r * 0.26f, c.y + r * 0.28f), Offset(c.x + r * 0.26f, c.y + r * 0.28f), strokeWidth = 2.3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(K.Blue.copy(alpha = 0.75f), 6.dp.toPx(), Offset(w * 0.22f, h * 0.30f))
                drawCircle(K.Mint.copy(alpha = 0.75f), 4.dp.toPx(), Offset(w * 0.80f, h * 0.70f))
                drawCircle(K.Bone.copy(alpha = 0.55f), 3.dp.toPx(), Offset(w * 0.78f, h * 0.26f))
            }
            Art.LATENCY -> {
                for (row in 0 until 3) {
                    val cy = h * (0.32f + row * 0.19f)
                    val path = Path()
                    path.moveTo(w * 0.08f, cy)
                    val segments = listOf(0.10f to 0.0f, 0.04f to -0.12f, 0.04f to 0.16f, 0.05f to -0.22f, 0.06f to 0.10f, 0.08f to -0.06f, 0.10f to 0.0f, 0.30f to 0.0f)
                    var x = w * 0.08f
                    segments.forEachIndexed { i, (dx, dy) ->
                        val nx = x + w * dx
                        val ny = cy + h * dy
                        if (i == 0) path.lineTo(nx, ny) else path.lineTo(nx, ny)
                        x = nx
                    }
                    drawPath(path, accent.copy(alpha = 0.85f - row * 0.2f), style = Stroke((2.3f - row * 0.3f).dp.toPx(), cap = StrokeCap.Round))
                }
                val barY = h * 0.82f
                drawRoundRect(K.Surface3, Offset(w * 0.08f, barY), Size(w * 0.84f, 3.dp.toPx()), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
                drawRoundRect(accent, Offset(w * 0.08f, barY), Size(w * 0.36f, 3.dp.toPx()), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            }
            Art.LEDGER -> {
                val rows = 5
                for (i in 0 until rows) {
                    val y = h * 0.22f + i * h * 0.12f
                    val inset = (i % 2) * w * 0.03f
                    drawRoundRect(K.Void.copy(alpha = 0.55f), Offset(w * 0.14f + inset, y), Size(w * 0.72f - inset, h * 0.075f), CornerRadius(5.dp.toPx(), 5.dp.toPx()))
                    drawCircle(if (i % 2 == 0) accent else K.Blue, 3.5.dp.toPx(), Offset(w * 0.19f + inset, y + h * 0.037f))
                    drawLine(K.Muted.copy(alpha = 0.5f), Offset(w * 0.25f + inset, y + h * 0.037f), Offset(w * (0.58f + (i % 3) * 0.08f), y + h * 0.037f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
    }
}
