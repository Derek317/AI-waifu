package dev.aichan.companion.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Night = Color(0xFF16092F)
private val Gold = Color(0xFFFFE3A3)
private const val RAYS = 14
private const val SPARKS = 26

/** Her cute picture on its way out of the ring: how large it was there and where its middle was. [clock] is in milliseconds. */
internal class Calling(val picture: ImageBitmap?, val size: Dp, val fromY: Float) {
    val clock = Animatable(0f)
}

private fun DrawScope.restY() = size.height / 6

/** Leaves room in the top third for the halo, below the status bar. */
private fun DrawScope.restSize() = size.height / 3 * 0.64f

/** The sky she rises into, down to [bottom]. */
internal fun DrawScope.callingSky(ms: Float, bottom: Float) {
    val now = callFrame(ms)
    val center = Offset(size.width / 2, restY())
    clipRect(bottom = bottom) {
        drawRect(Brush.radialGradient(listOf(Brand, Night), center, bottom), alpha = now.dim)
        if (now.aura > 0) aura(center, restSize(), ms, now.aura)
    }
}

/** She rises to the top third, stays in her aura and leaves through the top; see [callFrame]. Lies over the chat. */
@Composable
internal fun CallingScene(calling: Calling) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = with(LocalDensity.current) { maxHeight.toPx() }
        Box(
            Modifier.align(Alignment.TopCenter).size(calling.size).graphicsLayer {
                val now = callFrame(calling.clock.value)
                translationY = lerp(lerp(calling.fromY, height / 6, now.rise), -size.height, now.leave) - size.height / 2
                val scale = lerp(1f, height / 3 * 0.64f / size.height, now.rise)
                scaleX = scale
                scaleY = scale
            },
        ) {
            calling.picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) }
        }
        Canvas(Modifier.fillMaxSize()) { halo(Offset(size.width / 2, restY()), restSize(), callFrame(calling.clock.value).aura) } // before her hair
    }
}

private fun DrawScope.aura(center: Offset, size: Float, ms: Float, strength: Float) {
    val reach = size * 1.25f
    // Two sets of rays that turn against each other.
    for ((turn, width, alpha) in listOf(Triple(ms * 0.018f, 0.10f, 0.42f), Triple(-ms * 0.011f, 0.16f, 0.22f))) {
        val ray = Path().apply {
            moveTo(center.x, center.y)
            lineTo(center.x + reach * cos(-width), center.y + reach * sin(-width))
            lineTo(center.x + reach * cos(width), center.y + reach * sin(width))
            close()
        }
        val light = Brush.radialGradient(listOf(Gold.copy(alpha = alpha * strength), Color.Transparent), center, reach)
        repeat(RAYS) { i -> rotate(turn + i * 360f / RAYS, center) { drawPath(ray, light) } }
    }
    val breath = 1 + 0.04f * sin(ms / 260f)
    drawCircle(
        Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.95f * strength),
            0.45f to Gold.copy(alpha = 0.6f * strength),
            1f to Color.Transparent,
            center = center,
            radius = size * 0.72f * breath,
        ),
        size * 0.72f * breath,
        center,
    )
    // Sparks that rise and go out, each on its own fixed path.
    repeat(SPARKS) { i ->
        val seed = (i * 0.618f) % 1f
        val life = (ms / 1300f + seed) % 1f
        val side = sin(i * 12.9898f) // spread without a pattern
        val x = center.x + side * size * 0.75f + sin(life * 2 * PI.toFloat() + i) * size * 0.03f
        val y = center.y + size * (0.6f - 1.1f * life)
        val glow = sin(life * PI.toFloat()) * strength
        drawCircle(Gold.copy(alpha = glow), (1.5f + 2.5f * seed).dp.toPx(), Offset(x, y))
    }
}

/** Above her head: a soft wide stroke under a thin bright one. */
private fun DrawScope.halo(center: Offset, size: Float, strength: Float) {
    if (strength <= 0) return
    val halo = Size(size * 0.52f, size * 0.13f)
    val corner = Offset(center.x - halo.width / 2, center.y - size * 0.6f)
    for ((stroke, color) in listOf(9.dp to Gold.copy(alpha = 0.45f * strength), 3.dp to Color.White.copy(alpha = strength))) {
        drawOval(color, corner, halo, style = Stroke(stroke.toPx()))
    }
}
