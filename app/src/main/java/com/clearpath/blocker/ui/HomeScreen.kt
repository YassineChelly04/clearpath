package com.clearpath.blocker.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearpath.blocker.R
import com.clearpath.blocker.data.CorePresets
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.model.SiteRule
import com.clearpath.blocker.service.Health
import com.clearpath.blocker.ui.components.GateIndicator
import com.clearpath.blocker.ui.components.Haptics
import com.clearpath.blocker.ui.components.Heading
import com.clearpath.blocker.ui.components.PrimaryButton
import com.clearpath.blocker.ui.components.QuietButton
import com.clearpath.blocker.ui.components.TextAction
import com.clearpath.blocker.ui.components.cappedAt
import com.clearpath.blocker.ui.components.isLargeText
import com.clearpath.blocker.ui.components.pressFeedback
import com.clearpath.blocker.ui.components.rememberMotionEnabled
import com.clearpath.blocker.ui.theme.Clearpath
import com.clearpath.blocker.ui.theme.ClearpathType
import com.clearpath.blocker.ui.theme.DesignTokens
import com.clearpath.blocker.ui.theme.Easings
import com.clearpath.blocker.viewmodel.Message
import com.clearpath.blocker.viewmodel.RowState
import com.clearpath.blocker.viewmodel.StatusText
import com.clearpath.blocker.viewmodel.SystemState
import com.clearpath.blocker.viewmodel.enforcing
import com.clearpath.blocker.viewmodel.modeLabel
import com.clearpath.blocker.viewmodel.rowState
import kotlinx.coroutines.delay

class HomeActions(
    val toggle: (SiteRule) -> Boolean,
    val edit: (SiteRule?) -> Unit,
    val tools: () -> Unit,
    val turnOnAccessibility: () -> Unit,
    val openBattery: () -> Unit,
    val resume: () -> Unit,
    val lock: (LockLength) -> Boolean,
    val dismissLockFinished: () -> Unit,
    val lockTargetNames: () -> List<String>,
    val clockIn: (Long) -> String,
    val messageAction: (Message) -> Unit,
    val messageDone: (Message) -> Unit,
)

@Composable
fun HomeScreen(
    state: AppState,
    status: StatusText,
    system: SystemState,
    tries: (String) -> Int,
    pausedUntil: String?,
    message: Message?,
    actions: HomeActions,
) {
    val c = Clearpath.colors
    val list = rememberLazyListState()
    val statusHidden by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val enforcing = system.health.enforcing()
    val lock = state.lock
    val lockUi = when {
        lock != null -> {
            LockUi.Running(
                lock.remainingMs, (lock.remainingMs.toFloat() / state.lockTotalMs.coerceAtLeast(1)).coerceIn(0f, 1f),
                actions.clockIn(lock.remainingMs), enforcing,
            )
        }
        state.lockFinished -> LockUi.Finished
        !enforcing -> LockUi.Unavailable(lockReason(system.health))
        else -> LockUi.Ready
    }
    val core = state.rules.filter { it.builtIn }
    val custom = state.rules.filterNot { it.builtIn }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        TopBar(status.headline, statusHidden, actions.tools)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("status") { StatusBlock(status, state.pause != null && lock == null, actions.resume) }
            item("setup") { SetupBlock(system, actions.turnOnAccessibility, actions.openBattery) }
            item("lock") {
                LockBlock(lockUi, actions.lockTargetNames, actions.clockIn, actions.lock, actions.dismissLockFinished)
            }
            item("core-heading") {
                SectionHeading("Core sites")
                Text(
                    "Tap a gate to block or open a site. Tap its name to change how it works.",
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    style = ClearpathType.body, color = c.textSecondary,
                )
            }
            itemsIndexed(core, key = { _, r -> r.id }) { i, rule ->
                SiteRow(rule, rowState(rule, state, enforcing), tries(rule.id), pausedUntil, i, i > 0, actions)
            }
            item("custom-heading") { SectionHeading("Custom websites") }
            if (custom.isEmpty()) {
                item("empty") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("No custom sites yet", style = ClearpathType.title, color = c.text)
                        Text(
                            "Add any website to block or pause in Samsung Internet.",
                            style = ClearpathType.body, color = c.textSecondary,
                        )
                    }
                }
            }
            itemsIndexed(custom, key = { _, r -> r.id }) { i, rule ->
                SiteRow(
                    rule, rowState(rule, state, enforcing), tries(rule.id), pausedUntil, core.size + i, i > 0, actions,
                    Modifier.animateItem(fadeInSpec = tween(200), placementSpec = tween(200, easing = Easings.move), fadeOutSpec = tween(150)),
                )
            }
        }
        MessageBar(message, actions.messageAction, actions.messageDone)
        Box(
            Modifier
                .fillMaxWidth()
                .background(c.surface)
                .drawBehind { drawRect(c.divider, size = Size(size.width, 1.dp.toPx())) }
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            PrimaryButton("Add website", { actions.edit(null) })
        }
    }
}

private fun lockReason(health: Health) = when (health) {
    Health.STARTING -> "Waiting for Android to connect Clearpath."
    Health.NOT_CONNECTED -> "Restart accessibility access first."
    else -> "Turn on accessibility access first."
}

@Composable
private fun TopBar(headline: String, showHeadline: Boolean, onTools: () -> Unit) {
    val c = Clearpath.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(c.bg)
            .statusBarsPadding()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showHeadline) {
            Text(headline, Modifier.weight(1f), style = ClearpathType.title, color = c.text)
        } else {
            Icon(painterResource(R.drawable.ic_mark), null, Modifier.size(26.dp, 20.dp), tint = c.text)
            Spacer(Modifier.width(12.dp))
            Text("Clearpath", Modifier.weight(1f), style = ClearpathType.wordmark, color = c.text)
        }
        TextAction("Tools", onTools)
    }
}

@Composable
private fun StatusBlock(status: StatusText, paused: Boolean, onResume: () -> Unit) {
    val c = Clearpath.colors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
        Text(status.headline, Modifier.semantics { heading() }, style = ClearpathType.status.cappedAt(1.3f), color = c.text)
        Spacer(Modifier.height(4.dp))
        Text(status.detail, style = ClearpathType.body, color = c.textSecondary)
        if (paused) {
            Spacer(Modifier.height(16.dp))
            QuietButton("Resume now", onResume, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SectionHeading(text: String) = Heading(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 4.dp))

@Composable
private fun SetupBlock(system: SystemState, onAccessibility: () -> Unit, onBattery: () -> Unit) {
    val stopped = system.health == Health.NOT_CONNECTED
    val complete = system.accessibilityOn && !stopped && system.batteryOk
    var visible by remember { mutableStateOf(!complete) }
    // "Done" stays readable for a moment before the block folds away.
    LaunchedEffect(complete) {
        if (complete && visible) delay(1200)
        visible = !complete
    }
    val motion = rememberMotionEnabled()
    AnimatedVisibility(
        visible,
        enter = expandVertically(if (motion) tween(200, easing = Easings.move) else snap()),
        exit = shrinkVertically(if (motion) tween(250, easing = Easings.move) else snap()),
    ) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Heading(if (stopped) "Needs attention" else "Finish setup", Modifier.padding(horizontal = 16.dp))
            SetupRow(
                "Accessibility access",
                if (stopped) "Turn it off, then on again" else "Lets Clearpath see the address bar",
                system.accessibilityOn && !stopped, false, onAccessibility, if (stopped) "Restart" else "Turn on",
            )
            SetupRow("Unrestricted battery", "Keeps your phone from closing it", system.batteryOk, true, onBattery)
        }
    }
}

@Composable
private fun SetupRow(
    title: String,
    note: String,
    done: Boolean,
    divider: Boolean,
    onClick: () -> Unit,
    action: String = "Turn on",
) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .drawBehind { if (divider) drawRect(c.divider, Offset(16.dp.toPx(), 0f), Size(size.width, 1.dp.toPx())) }
            .pressFeedback(source)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ClearpathType.title, color = c.text)
            Text(note, style = ClearpathType.meta, color = c.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            if (done) "Done" else action,
            Modifier
                .drawBehind {
                    if (!done) drawRect(c.text, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                }
                .padding(bottom = 4.dp),
            style = ClearpathType.title, color = if (done) c.gate else c.text,
        )
    }
}

@Composable
private fun SiteRow(
    rule: SiteRule,
    row: RowState,
    tries: Int,
    pausedUntil: String?,
    index: Int,
    divider: Boolean,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val c = Clearpath.colors
    val view = LocalView.current
    val editSource = remember { MutableInteractionSource() }
    val gateSource = remember { MutableInteractionSource() }
    val gatePressed by gateSource.collectIsPressedAsState()
    val meta = when {
        row == RowState.PAUSED -> "Until $pausedUntil"
        else -> {
            val mode = if (row == RowState.LOCKED) "Hard block" else modeLabel(rule)
            if (tries > 0) "$mode, $tries today" else mode
        }
    }
    val toggle: () -> Unit = {
        if (row == RowState.OFF) {
            // Nothing is enforced now, so a tap must not quietly switch the rule off.
            actions.turnOnAccessibility()
        } else {
            val turningOn = !rule.enabled
            if (actions.toggle(rule)) Haptics.toggle(view, turningOn) else Haptics.reject(view)
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 72.dp)
            .background(c.bg)
            .drawBehind { if (divider) drawRect(c.divider, Offset(68.dp.toPx(), 0f), Size(size.width, 1.dp.toPx())) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .heightIn(min = 72.dp)
                .pressFeedback(editSource)
                .clickable(editSource, indication = null, onClickLabel = "edit", role = Role.Button) { actions.edit(rule) }
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteTile(rule)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    rule.name, style = ClearpathType.title, color = c.text, maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
                Text(meta, style = ClearpathType.meta, color = c.textSecondary)
            }
        }
        val word: @Composable () -> Unit = {
            Text(row.word, style = ClearpathType.state, color = if (row.working) c.gate else c.textSecondary, maxLines = 1)
        }
        val gate: @Composable () -> Unit = {
            GateIndicator(
                row.closed, row.working, row == RowState.LOCKED, gatePressed,
                delayMillis = if (row == RowState.LOCKED) 200 + minOf(index, 4) * 40 else 0,
            )
        }
        val zone = Modifier
            .width(136.dp)
            .fillMaxHeight()
            .heightIn(min = 72.dp)
            .pressFeedback(gateSource)
            .clickable(gateSource, indication = null, onClick = toggle)
            .clearAndSetSemantics {
                role = Role.Switch
                contentDescription = "Block ${rule.name}"
                stateDescription = row.word
                toggleableState = ToggleableState(rule.enabled)
                onClick {
                    toggle()
                    true
                }
            }
            .padding(end = 16.dp)
        if (isLargeText(from = 1.1f)) {
            Column(zone, Arrangement.Center, Alignment.End) {
                word()
                Spacer(Modifier.height(4.dp))
                gate()
            }
        } else {
            Row(zone, Arrangement.End, Alignment.CenterVertically) {
                word()
                Spacer(Modifier.width(8.dp))
                gate()
            }
        }
    }
}

/** A coloured square with the site's sign: core sites in their own colour, custom sites in a fixed one. */
@Composable
private fun SiteTile(rule: SiteRule) {
    val dark = Clearpath.colors.bg.luminance() < 0.5f
    val (icon, fill) = when (rule.id) {
        CorePresets.INSTAGRAM -> R.drawable.ic_instagram to DesignTokens.Site.INSTAGRAM
        CorePresets.FACEBOOK -> R.drawable.ic_facebook to DesignTokens.Site.FACEBOOK
        CorePresets.X -> R.drawable.ic_x to if (dark) DesignTokens.Site.X_DARK else DesignTokens.Site.X_LIGHT
        else -> null to DesignTokens.Site.CUSTOM[rule.name.hashCode().mod(DesignTokens.Site.CUSTOM.size)]
    }
    val ink = if (rule.id == CorePresets.X && dark) Color(DesignTokens.Site.X_LIGHT) else Color.White
    Box(Modifier.size(40.dp).background(Color(fill)).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = ink)
        } else {
            Text(
                rule.name.take(1).uppercase(), style = ClearpathType.heading.cappedAt(1f), color = ink,
                maxLines = 1, softWrap = false,
            )
        }
    }
}

@Composable
private fun MessageBar(message: Message?, onAction: (Message) -> Unit, onDone: (Message) -> Unit) {
    val c = Clearpath.colors
    val motion = rememberMotionEnabled()
    // Keeps the last text on screen while the bar slides away.
    var shown by remember { mutableStateOf(message) }
    if (message != null) shown = message
    val accessibility = androidx.compose.ui.platform.LocalAccessibilityManager.current
    LaunchedEffect(message) {
        if (message != null) {
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    6_000, containsText = true, containsControls = message.action != null,
                ) ?: 6_000,
            )
            onDone(message)
        }
    }
    AnimatedVisibility(
        message != null,
        Modifier.clipToBounds(),
        enter = slideInVertically(if (motion) tween(200, easing = Easings.enter) else snap()) { it } +
            expandVertically(if (motion) tween(200, easing = Easings.enter) else snap()),
        exit = slideOutVertically(if (motion) tween(150, easing = Easings.exit) else snap()) { it } +
            shrinkVertically(if (motion) tween(150, easing = Easings.exit) else snap()),
    ) {
        val m = shown ?: return@AnimatedVisibility
        val source = remember { MutableInteractionSource() }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(c.primary)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                m.text, Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp),
                style = ClearpathType.body, color = c.onPrimary,
            )
            if (m.action != null) {
                Box(
                    Modifier
                        .heightIn(min = 56.dp)
                        .pressFeedback(source, c.onPrimary)
                        .clickable(source, indication = null, role = Role.Button) { onAction(m) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(m.action, style = ClearpathType.bodyStrong, color = c.onPrimary)
                }
            }
        }
    }
}
