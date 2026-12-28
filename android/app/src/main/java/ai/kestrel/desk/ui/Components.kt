package ai.kestrel.desk.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.ui.theme.JetBrainsMono
import ai.kestrel.desk.ui.theme.K
import ai.kestrel.desk.ui.theme.SpaceGrotesk
import java.text.DecimalFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun KestrelBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(K.Void, K.Deep, K.Void)))
            .drawBehind {
                val step = 34.dp.toPx()
                val gridColor = K.LineSoft.copy(alpha = 0.36f)
                var x = 0f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                val glow = size.width * 0.85f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(K.Amber.copy(alpha = 0.11f), Color.Transparent),
                        center = Offset(size.width * 0.94f, size.height * 0.03f),
                        radius = glow,
                    ),
                    radius = glow,
                    center = Offset(size.width * 0.94f, size.height * 0.03f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(K.Blue.copy(alpha = 0.06f), Color.Transparent),
                        center = Offset(size.width * 0.05f, size.height * 0.72f),
                        radius = glow * 0.8f,
                    ),
                    radius = glow * 0.8f,
                    center = Offset(size.width * 0.05f, size.height * 0.72f),
                )
            }
    ) {
        content()
    }
}

@Composable
fun KestrelMark(modifier: Modifier = Modifier, color: Color = K.Amber, eye: Color = K.Bone) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val o = Offset(w * 0.16f, h * 0.62f)
        for (i in 0 until 9) {
            val t = i / 8f
            val angle = Math.toRadians((-40f + t * 78f).toDouble())
            val length = w * (0.82f - abs(t - 0.28f) * 0.26f)
            val end = Offset(o.x + (cos(angle) * length).toFloat(), o.y + (sin(angle) * length).toFloat())
            val sw = w * (0.060f - 0.018f * abs(t - 0.35f))
            drawLine(color = color, start = o, end = end, strokeWidth = sw, cap = StrokeCap.Round)
        }
        drawCircle(color = eye, radius = w * 0.074f, center = o)
        drawCircle(color = K.Void, radius = w * 0.028f, center = o)
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    padding: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(K.Surface.copy(alpha = 0.94f))
            .border(1.dp, accent?.copy(alpha = 0.42f) ?: K.Line, shape)
    ) {
        Box(modifier = Modifier.padding(padding)) { content() }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall,
            color = K.Muted,
            letterSpacing = 1.7.sp,
        )
        trailing?.invoke()
    }
}

@Composable
fun PulseDot(color: Color, size: Dp = 7.dp, pulsing: Boolean = true) {
    if (!pulsing) {
        Box(Modifier.size(size).clip(CircleShape).background(color))
        return
    }
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, pulsing: Boolean = false) {
    val shape = RoundedCornerShape(100.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.11f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PulseDot(color = color, size = 6.dp, pulsing = pulsing)
        Text(
            text = text.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 13.sp,
    color: Color = K.Bone,
    weight: FontWeight = FontWeight.Medium,
    maxLines: Int = 1,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontFamily = JetBrainsMono,
        fontWeight = weight,
        fontSize = size,
        lineHeight = size * 1.25f,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign,
    )
}

@Composable
fun KButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = K.Amber,
    contentColor: Color = K.Void,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    height: Dp = 52.dp,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(height),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = contentColor,
            disabledContainerColor = color.copy(alpha = 0.25f),
            disabledContentColor = contentColor.copy(alpha = 0.55f),
        ),
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = contentColor,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = K.Bone,
    borderColor: Color = K.Line,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 48.dp,
) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(K.Surface2.copy(alpha = 0.7f))
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = K.Mint,
    baseline: Float? = null,
    strokeWidth: Dp = 2.dp,
) {
    Canvas(modifier = modifier) {
        if (values.size < 2) {
            val y = size.height / 2f
            drawLine(K.Line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            return@Canvas
        }
        val all = if (baseline != null) values + baseline else values
        var lo = all.minOrNull() ?: 0f
        var hi = all.maxOrNull() ?: 1f
        if (hi - lo < 1e-6f) {
            lo -= 1f
            hi += 1f
        }
        val pad = (hi - lo) * 0.12f
        lo -= pad
        hi += pad
        fun point(i: Int): Offset {
            val x = size.width * i / (values.size - 1).toFloat()
            val y = size.height * (1f - (values[i] - lo) / (hi - lo))
            return Offset(x, y)
        }
        val line = Path()
        val first = point(0)
        line.moveTo(first.x, first.y)
        for (i in 1 until values.size) {
            val p = point(i)
            val prev = point(i - 1)
            val midX = (prev.x + p.x) / 2f
            line.cubicTo(midX, prev.y, midX, p.y, p.x, p.y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.0f))),
        )
        drawPath(path = line, color = color, style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round))
        if (baseline != null) {
            val y = size.height * (1f - (baseline - lo) / (hi - lo))
            drawLine(K.Muted.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
    }
}

@Composable
fun ConfidenceBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 5.dp) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(100.dp))
            .background(K.Surface3)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .clip(RoundedCornerShape(100.dp))
                .background(color)
        )
    }
}

@Composable
fun kestrelFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = K.Amber,
    unfocusedBorderColor = K.Line,
    disabledBorderColor = K.LineSoft,
    errorBorderColor = K.Coral,
    focusedLabelColor = K.Amber,
    unfocusedLabelColor = K.Muted,
    cursorColor = K.Amber,
    focusedTextColor = K.Bone,
    unfocusedTextColor = K.Bone,
    focusedContainerColor = K.Surface2.copy(alpha = 0.5f),
    unfocusedContainerColor = K.Surface2.copy(alpha = 0.35f),
    errorContainerColor = K.Surface2.copy(alpha = 0.35f),
)

@Composable
fun KTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    isError: Boolean = false,
    singleLine: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        placeholder = placeholder?.let { { Text(it, color = K.Faint, style = MaterialTheme.typography.bodyMedium) } },
        singleLine = singleLine,
        isError = isError,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText?.let { { Text(it, color = if (isError) K.Coral else K.Muted, style = MaterialTheme.typography.bodySmall) } },
        shape = RoundedCornerShape(15.dp),
        colors = kestrelFieldColors(),
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
fun KeyValue(label: String, value: String, valueColor: Color = K.Bone, modifier: Modifier = Modifier, mono: Boolean = true) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = K.Faint, letterSpacing = 1.3.sp)
        if (mono) MonoText(value, size = 13.sp, color = valueColor, weight = FontWeight.SemiBold, maxLines = 2)
        else Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, tint: Color = K.Muted) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(K.Surface2)
                .border(1.dp, K.Line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodySmall, color = K.Muted, textAlign = TextAlign.Center)
    }
}

fun signalColor(signal: String): Color = when (signal.lowercase(Locale.US)) {
    "long", "buy", "ready", "remembering" -> K.Mint
    "short", "sell" -> K.Coral
    "guarding", "veto" -> K.Amber
    "holding", "neutral" -> K.Muted
    else -> K.Faint
}

fun stateColor(state: String): Color = when {
    state.contains("ARMED", true) -> K.Mint
    state.contains("RISK", true) -> K.Coral
    state.contains("ERROR", true) -> K.Coral
    state.contains("STANDBY", true) || state.contains("CONNECTED", true) -> K.Amber
    else -> K.Muted
}

fun signedMoney(value: Double, currency: String = "USD"): String {
    val format = DecimalFormat("#,##0.00")
    val sign = if (value > 0) "+" else if (value < 0) "-" else ""
    return "$sign${format.format(abs(value))} $currency"
}

fun money(value: Double, currency: String = "USD"): String {
    val format = DecimalFormat("#,##0.00")
    return "${format.format(value)} $currency"
}

fun compactMoney(value: Double, currency: String = "USD"): String {
    val format = DecimalFormat("#,##0.00")
    val sign = if (value > 0) "+" else if (value < 0) "-" else ""
    return "$sign${format.format(abs(value))} $currency"
}

fun price(value: Double?): String {
    if (value == null) return "--"
    val format = DecimalFormat("#,##0.#####")
    return format.format(value)
}

fun pct(value: Double, decimals: Int = 1): String = String.format(Locale.US, "%.${decimals}f%%", value)
fun ms(value: Double): String = when {
    value <= 0.0 -> "--"
    value < 10.0 -> String.format(Locale.US, "%.2f ms", value)
    value < 100.0 -> String.format(Locale.US, "%.1f ms", value)
    else -> String.format(Locale.US, "%.0f ms", value)
}

fun shortTime(iso: String?): String {
    if (iso.isNullOrBlank()) return "--:--"
    return runCatching {
        val instant = Instant.parse(iso)
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(instant)
    }.getOrDefault(iso.takeLast(8).take(5))
}

fun dateTime(iso: String?): String {
    if (iso.isNullOrBlank()) return "--"
    return runCatching {
        val instant = Instant.parse(iso)
        DateTimeFormatter.ofPattern("dd MMM · HH:mm").withZone(ZoneId.systemDefault()).format(instant)
    }.getOrDefault(iso.take(19).replace("T", " "))
}

fun eventTitle(type: String): String = type.split("_").joinToString(" ") { word ->
    word.replaceFirstChar { it.uppercase(Locale.US) }
}
