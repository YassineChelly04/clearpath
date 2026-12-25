package com.clearpath.blocker.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.ui.components.Haptics
import com.clearpath.blocker.ui.components.Heading
import com.clearpath.blocker.ui.components.QuietButton
import com.clearpath.blocker.ui.components.TextAction
import com.clearpath.blocker.ui.components.cappedAt
import com.clearpath.blocker.ui.components.drawGate
import com.clearpath.blocker.ui.components.rememberMotionEnabled
import com.clearpath.blocker.ui.format.Phrases
import com.clearpath.blocker.ui.theme.Clearpath
import com.clearpath.blocker.ui.theme.ClearpathType
import com.clearpath.blocker.ui.theme.DesignTokens
import com.clearpath.blocker.ui.theme.Easings
import com.clearpath.blocker.ui.theme.GateGeometry
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the strict lock section shows. */
sealed interface LockUi {
    data object Ready : LockUi
    data class Unavailable(val reason: String) : LockUi
    data class Running(val remainingMs: Long, val fraction: Float, val opensAt: String, val enforcing: Boolean) : LockUi
    data object Finished : LockUi
}

@Composable
fun LockBlock(
    ui: LockUi,
    targetNames: () -> List<String>,
    clockIn: (Long) -> String,
    onLock: (LockLength) -> Boolean,
    onDismissFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by rememberSaveable { mutableStateOf<LockLength?>(null) }
    // Animate only transitions seen on screen, never the first frame of the app.
    val firstFrame = remember { ui }
    var sawRunning by remember { mutableStateOf(ui is LockUi.Running) }
    LaunchedEffect(ui::class) {
        if (ui is LockUi.Running) sawRunning = true
        if (ui !is LockUi.Ready) confirming = null
    }
    val motion = rememberMotionEnabled()
    Column(
        modifier
            .fillMaxWidth()
            .animateContentSize(if (motion) tween(200, easing = Easings.move) else snap())
            .padding(horizontal = 16.dp),
    ) {
        when (ui) {
            is LockUi.Running -> RunningPanel(ui, animateIn = motion && firstFrame !is LockUi.Running)
            LockUi.Finished -> FinishedPanel(animateOpen = motion && sawRunning, onAgain = onDismissFinished)
            else -> {
                val length = confirming
                if (length == null || ui !is LockUi.Ready) {
                    IdleLock((ui as? LockUi.Unavailable)?.reason) { confirming = it }
                } else {
                    BackHandler { confirming = null }
                    ConfirmLock(length, targetNames(), clockIn(length.millis), { onLock(length) }) { confirming = null }
                }
            }
        }
    }
}

@Composable
private fun IdleLock(unavailable: String?, onChoose: (LockLength) -> Unit) {
    val c = Clearpath.colors
    Heading("Strict lock")
    Spacer(Modifier.height(4.dp))
    Text(
        unavailable ?: "Shuts your sites until time runs out.\nYou can\u2019t undo it.",
        style = ClearpathType.body, color = c.textSecondary,
    )
    Spacer(Modifier.height(12.dp))
    val sources = remember { List(2) { MutableInteractionSource() } }
    val pressedLeft by sources[0].collectIsPressedAsState()
    val pressedRight by sources[1].collectIsPressedAsState()
    val path = remember { Path() }
    val enabled = unavailable == null
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawGate(
                    path, 1f, 3.dp.toPx(), 0f,
                    leafColor(enabled, pressedLeft, DesignTokens.Leaf.TOP, c.surfaceHigh),
                    leafColor(enabled, pressedRight, DesignTokens.Leaf.RIGHT, c.surfaceHigh),
                )
            },
    ) {
        LockLength.entries.forEachIndexed { i, length ->
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clickable(sources[i], indication = null, enabled = enabled, role = Role.Button) { onChoose(length) }
                    .semantics { contentDescription = "Strict lock for ${length.label}" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    length.label, Modifier.clearAndSetSemantics { }, style = ClearpathType.title,
                    color = if (enabled) Color(DesignTokens.Leaf.ON) else c.textSecondary,
                )
            }
        }
    }
}

private fun leafColor(enabled: Boolean, pressed: Boolean, rest: Long, disabled: Color) = when {
    !enabled -> disabled
    pressed -> Color(DesignTokens.Leaf.DEEP)
    else -> Color(rest)
}

@Composable
private fun ConfirmLock(length: LockLength, names: List<String>, until: String, onLock: () -> Boolean, onCancel: () -> Unit) {
    val c = Clearpath.colors
    var letGo by remember { mutableStateOf(false) }
    val listed = joinNames(names)
    val verb = if (names.size == 1) "stays" else "stay"
    val them = if (names.size == 1) "it" else "them"
    Heading("Lock for ${length.label}?")
    Spacer(Modifier.height(4.dp))
    Text(
        "$listed $verb shut until $until. Nothing in Clearpath can open $them early.",
        style = ClearpathType.body, color = c.text,
    )
    Spacer(Modifier.height(12.dp))
    HoldToLock("Lock $listed until $until. This can\u2019t be undone", onLock) { letGo = true }
    if (letGo) {
        Text(
            "Keep holding to lock", Modifier.fillMaxWidth().padding(top = 8.dp),
            style = ClearpathType.meta, color = c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
    TextAction("Cancel", onCancel, Modifier.fillMaxWidth())
}

fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

private const val SCROLL_GRACE_MS = 150L

/**
 * The hold is measured with the system clock, never an animator: with animations switched off an animator
 * ends at once, and one touch would start a lock that cannot be undone.
 */
@Composable
private fun HoldToLock(label: String, onLock: () -> Boolean, onReleasedEarly: () -> Unit) {
    val c = Clearpath.colors
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val motion = rememberMotionEnabled()
    var progress by remember { mutableFloatStateOf(0f) }
    val path = remember { Path() }
    val lock by rememberUpdatedState(onLock)
    val early by rememberUpdatedState(onReleasedEarly)
    fun commit(): Boolean {
        val done = lock()
        if (done) Haptics.confirm(view) else Haptics.reject(view)
        return done
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick("lock") { commit() }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val start = SystemClock.uptimeMillis()
                    var committed = false
                    val job: Job = scope.launch {
                        while (isActive && !committed) {
                            withFrameNanos { }
                            val f = (SystemClock.uptimeMillis() - start).toFloat() / DesignTokens.Motion.HOLD_TO_LOCK
                            if (f >= 1f) {
                                committed = true
                                progress = 1f
                                if (!commit()) progress = 0f
                            } else {
                                // Reduced motion: four plain steps instead of a slide.
                                progress = if (motion) f else (f * 4).toInt() / 4f
                            }
                        }
                    }
                    // After a short press the finger may drift: keep the list from taking over the gesture.
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val held = SystemClock.uptimeMillis() - start
                        if (held > SCROLL_GRACE_MS || committed) change.consume() else if (change.isConsumed) break
                    }
                    if (!committed) {
                        job.cancel()
                        progress = 0f
                        if (SystemClock.uptimeMillis() - start > SCROLL_GRACE_MS) early()
                    }
                }
            }
            .drawBehind { drawRect(c.surfaceHigh) }
            .drawWithContent {
                drawContent()
                drawGate(path, progress, 0f, 28.dp.toPx(), c.gate)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("Hold to lock", style = ClearpathType.title, color = c.text)
    }
}

@Composable
private fun RunningPanel(ui: LockUi.Running, animateIn: Boolean) {
    val c = Clearpath.colors
    val bolt = remember { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(Unit) { if (animateIn) bolt.animateTo(1f, tween(200, 150, Easings.move)) }
    val path = remember { Path() }
    val left = if (ui.enforcing) Color(DesignTokens.Leaf.TOP) else c.surfaceHigh
    val right = if (ui.enforcing) Color(DesignTokens.Leaf.RIGHT) else c.surfaceHigh
    val ink = if (ui.enforcing) Color(DesignTokens.Leaf.ON) else c.text
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 144.dp)
            .drawBehind {
                // One pixel of overlap hides the seam between the two fills.
                val g = GateGeometry(size.width, size.height, 0f, 0f, 1f)
                drawRect(left, size = Size(g.left + 1f, size.height))
                drawGate(path, 1f, 0f, 0f, left, right)
                val h = 6.dp.toPx()
                drawRect(ink, Offset(0f, size.height - h), Size(size.width * ui.fraction * bolt.value, h))
            }
            .padding(16.dp)
            .clearAndSetSemantics {
                contentDescription =
                    "Strict lock is on. ${Phrases.spokenDuration(ui.remainingMs)} left. Opens ${Phrases.at(ui.opensAt)}"
            },
    ) {
        Text("Strict lock is on", style = ClearpathType.bodyStrong, color = ink)
        Spacer(Modifier.height(4.dp))
        Text(Phrases.countdown(ui.remainingMs), style = ClearpathType.timer.cappedAt(1.15f), color = ink, maxLines = 1)
        Text("Opens ${Phrases.at(ui.opensAt)}", style = ClearpathType.body, color = ink)
    }
}

@Composable
private fun FinishedPanel(animateOpen: Boolean, onAgain: () -> Unit) {
    val gate = remember { Animatable(if (animateOpen) 1f else 0f) }
    LaunchedEffect(Unit) { gate.animateTo(0f, tween(450, easing = Easings.move)) }
    val path = remember { Path() }
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Heading("Lock finished. The locked sites are open.")
            Spacer(Modifier.height(12.dp))
            QuietButton("Lock again", onAgain, Modifier.fillMaxWidth())
        }
        if (gate.value > 0.001f) {
            Canvas(Modifier.matchParentSize()) {
                val m = size.height / 2 * DesignTokens.MITRE
                drawGate(
                    path, gate.value, 0f, -m,
                    Color(DesignTokens.Leaf.TOP), Color(DesignTokens.Leaf.RIGHT),
                )
            }
        }
    }
}
