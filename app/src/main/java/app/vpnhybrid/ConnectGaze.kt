package app.vpnhybrid

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private data class Mood(val x: Float, val y: Float, val tall: Float, val wide: Float, val open: Float)

private val rest = Mood(0f, 0f, 0.92f, 0.88f, 1f)
private val curious = Mood(0.62f, -0.12f, 0.86f, 1.02f, 1f)
private val downcast = Mood(0f, 0.48f, 0.58f, 0.96f, 0.82f)

private val connectingMoods = listOf(
    Mood(0.55f, -0.06f, 0.90f, 0.96f, 1f),
    Mood(0.02f, -0.48f, 1.28f, 1.00f, 1f),
    Mood(-0.40f, 0.16f, 0.42f, 0.98f, 0.70f),
    Mood(-0.55f, -0.22f, 1.04f, 0.94f, 1f),
    Mood(0.08f, 0.12f, 0.88f, 1.00f, 1f),
)

@Composable
fun GazeButton(phase: Tunnel.Phase, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val connecting = phase == Tunnel.Phase.Connecting
    val connected = phase == Tunnel.Phase.Connected
    val grow by animateFloatAsState(
        targetValue = when {
            connecting || pressed -> 1.18f
            connected -> 1.12f
            else -> 0.90f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "grow",
    )
    val clock = rememberInfiniteTransition(label = "gaze")
    val turn by clock.animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    val pulse by clock.animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(4400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse",
    )
    val ring by clock.animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "ring",
    )
    val idleTurn by clock.animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(17000, easing = LinearEasing), RepeatMode.Restart),
        label = "idle",
    )
    val target = when {
        connected -> moodAt(turn)
        connecting || pressed -> curious
        phase == Tunnel.Phase.Error -> downcast
        else -> rest
    }
    val spread by animateFloatAsState(
        if (connected || connecting) 0.44f else 0.36f,
        tween(480),
        label = "spread",
    )
    val idle = if (phase == Tunnel.Phase.Idle && !pressed) idlePose(idleTurn) else IdlePose(0f, 0f, 0f)
    val lookX by animateFloatAsState(target.x, tween(380), label = "x")
    val lookY by animateFloatAsState(target.y, tween(380), label = "y")
    val tall by animateFloatAsState(target.tall, tween(460), label = "tall")
    val wide by animateFloatAsState(target.wide, tween(460), label = "wide")
    val moodOpen by animateFloatAsState(target.open, tween(280), label = "open")
    Canvas(
        modifier
            .semantics { role = Role.Button }
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released) onClick()
                    },
                )
            },
    ) {
        val radius = size.minDimension * 0.33f
        val look = Offset(lookX, lookY)
        val lids = if (tall > 1.18f || idle.laugh > 0.12f) 1f else blink(turn)
        val face = Offset(
            center.x + look.x * radius * 0.04f + idle.side * radius * 0.07f,
            center.y + look.y * radius * 0.028f,
        )
        if (connected) {
            val outer = size.minDimension * 0.47f
            repeat(2) { index ->
                val shift = (pulse + index * 0.5f) % 1f
                drawCircle(
                    Color(0xFFBDBDC4).copy(alpha = (1f - shift) * 0.95f),
                    radius = radius + (outer - radius) * shift,
                    style = Stroke(width = 5.5f),
                )
            }
        } else if (connecting) {
            rotate(ring) {
                drawArc(
                    Color(0xFF8E8E96),
                    startAngle = 16f,
                    sweepAngle = 74f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius * 1.22f, center.y - radius * 1.22f),
                    size = Size(radius * 2.44f, radius * 2.44f),
                    style = Stroke(width = 3.4f, cap = StrokeCap.Round),
                )
            }
        } else {
            drawCircle(Color(0xFF8E8E96).copy(alpha = 0.7f), radius = radius * 1.16f, style = Stroke(width = 2.2f))
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF2C2C32), Color(0xFF121214), Color(0xFF050506)),
                center = Offset(face.x - radius * 0.32f, face.y - radius * 0.40f),
                radius = radius * 1.45f,
            ),
            radius = radius,
            center = face,
        )
        drawCircle(
            Color.White.copy(alpha = 0.10f),
            radius = radius * 0.11f,
            center = Offset(face.x - radius * 0.34f, face.y - radius * 0.42f),
        )
        val mask = Path().apply {
            addOval(Rect(face.x - radius, face.y - radius, face.x + radius, face.y + radius))
        }
        clipPath(mask) {
            capsuleEye(face, radius, -1f, look, tall, wide, moodOpen * lids, grow, spread, 1f, idle.laugh, idle.side)
            capsuleEye(face, radius, 1f, look, tall, wide, moodOpen * lids, grow, spread, 1f + idle.peer * 0.38f, idle.laugh, idle.side)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.capsuleEye(
    face: Offset,
    radius: Float,
    side: Float,
    look: Offset,
    tall: Float,
    wide: Float,
    open: Float,
    grow: Float,
    spread: Float,
    extra: Float,
    laugh: Float,
    glance: Float,
) {
    val toward = (side * glance).coerceAtLeast(0f)
    val width = radius * 0.40f * wide.coerceIn(0.88f, 1.02f) * grow * extra * (1f + laugh * 0.08f) * (1f - toward * 0.42f)
    val height = radius * 0.50f * tall * grow * open.coerceIn(0.08f, 1f) * extra * (1f - laugh * 0.78f) * (1f - abs(glance) * 0.14f)
    val cx = face.x + side * radius * spread + look.x * radius * 0.04f + glance * radius * 0.16f
    val cy = face.y - radius * 0.04f + look.y * radius * 0.12f - laugh * radius * 0.04f
    rotate(look.x * 7f + side * laugh * 16f + glance * 8f, Offset(cx, cy)) {
        val round = min(width, height) / 2f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(cx - width / 2f, cy - height / 2f),
            size = Size(width, height),
            cornerRadius = CornerRadius(round, round),
        )
    }
}

private data class IdlePose(val peer: Float, val laugh: Float, val side: Float)

private fun idlePose(turn: Float): IdlePose {
    val peerEnd = 0.54f
    val laughEnd = 0.75f
    if (turn < peerEnd) {
        return IdlePose(sin((turn / peerEnd) * PI).toFloat(), 0f, 0f)
    }
    if (turn < laughEnd) {
        val giggle = abs(sin(((turn - peerEnd) / (laughEnd - peerEnd)) * 2.0 * PI)).toFloat()
        return IdlePose(0f, giggle, 0f)
    }
    return IdlePose(0f, 0f, sideGlance((turn - laughEnd) / (1f - laughEnd)))
}

private fun sideGlance(u: Float): Float {
    val marks = floatArrayOf(0f, 0.16f, 0.40f, 0.58f, 0.84f, 1f)
    val aims = floatArrayOf(0f, -1f, -1f, 1f, 1f, 0f)
    val t = u.coerceIn(0f, 1f)
    var index = 0
    while (index < marks.lastIndex && t > marks[index + 1]) index++
    val span = (marks[index + 1] - marks[index]).coerceAtLeast(0.001f)
    val local = ((t - marks[index]) / span).coerceIn(0f, 1f)
    val eased = local * local * (3f - 2f * local)
    return aims[index] + (aims[index + 1] - aims[index]) * eased
}

private fun moodAt(turn: Float): Mood {
    val slot = (turn * connectingMoods.size).coerceIn(0f, connectingMoods.size - 0.001f)
    val index = slot.toInt()
    val local = slot - index
    val travel = ((local - 0.72f) / 0.28f).coerceIn(0f, 1f)
    val eased = travel * travel * (3f - 2f * travel)
    return connectingMoods[index].mix(connectingMoods[(index + 1) % connectingMoods.size], eased)
}

private fun Mood.mix(other: Mood, t: Float) = Mood(
    x + (other.x - x) * t,
    y + (other.y - y) * t,
    tall + (other.tall - tall) * t,
    wide + (other.wide - wide) * t,
    open + (other.open - open) * t,
)

private fun blink(turn: Float): Float {
    val beat = (turn * 2f) % 1f
    if (beat > 0.08f) return 1f
    val u = beat / 0.08f
    val lid = if (u < 0.45f) u / 0.45f else (1f - u) / 0.55f
    return 1f - lid * 0.92f
}
