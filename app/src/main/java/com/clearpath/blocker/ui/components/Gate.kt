package com.clearpath.blocker.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.clearpath.blocker.ui.theme.Clearpath
import com.clearpath.blocker.ui.theme.DesignTokens
import com.clearpath.blocker.ui.theme.Easings
import com.clearpath.blocker.ui.theme.GateGeometry

/** False when the user removed animations in system settings. Read when a surface opens. */
@Composable
fun rememberMotionEnabled(): Boolean = remember { ValueAnimator.areAnimatorsEnabled() }

fun DrawScope.drawGate(
    path: Path,
    closed: Float,
    gap: Float,
    keep: Float,
    left: Color,
    right: Color = left,
) {
    val g = GateGeometry(size.width, size.height, gap, keep, closed)
    val h = size.height
    path.rewind()
    path.moveTo(0f, 0f)
    path.lineTo(g.left, 0f)
    path.lineTo(g.left + g.mitre, h / 2f)
    path.lineTo(g.left, h)
    path.lineTo(0f, h)
    path.close()
    drawPath(path, left)
    path.rewind()
    path.moveTo(size.width, 0f)
    path.lineTo(g.right, 0f)
    path.lineTo(g.right + g.mitre, h / 2f)
    path.lineTo(g.right, h)
    path.lineTo(size.width, h)
    path.close()
    drawPath(path, right)
}

/** The 56x28 gate drawing. Semantics belong to the row zone that contains it. */
@Composable
fun GateIndicator(
    closed: Float,
    working: Boolean,
    bolted: Boolean,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
) {
    val c = Clearpath.colors
    val motion = rememberMotionEnabled()
    val position by animateFloatAsState(
        targetValue = closed,
        animationSpec = if (motion) tween(DesignTokens.Motion.GATE, delayMillis, Easings.move) else snap(),
        label = "gate",
    )
    val leaf by animateColorAsState(
        targetValue = if (working) c.gate else c.control,
        animationSpec = if (motion) tween(DesignTokens.Motion.GATE, delayMillis, Easings.move) else snap(),
        label = "leaf",
    )
    val nudge by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed || !motion) snap() else tween(DesignTokens.Motion.PRESS_OUT),
        label = "nudge",
    )
    val path = remember { Path() }
    Canvas(modifier.size(56.dp, 28.dp)) {
        drawRect(c.surfaceHigh)
        // On touch the leaves lean 2dp toward the state a tap would produce.
        val lean = nudge * 0.1f * if (closed >= 0.5f) -1f else 1f
        drawGate(path, (position + lean).coerceIn(0f, 1f), 2.dp.toPx(), 6.dp.toPx(), leaf)
        if (bolted) {
            val bolt = Size(24.dp.toPx(), 4.dp.toPx())
            drawRect(c.onGate, Offset((size.width - bolt.width) / 2, (size.height - bolt.height) / 2), bolt)
        }
    }
}
