package com.clearpath.blocker.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.clearpath.blocker.engine.DomainCheck
import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.model.MAX_MESSAGE
import com.clearpath.blocker.model.PAUSE_CHOICES
import com.clearpath.blocker.model.QUICK_MESSAGES
import com.clearpath.blocker.service.BrowserRegistry
import com.clearpath.blocker.service.Diagnostics
import com.clearpath.blocker.service.FoundBy
import com.clearpath.blocker.ui.components.CheckboxRow
import com.clearpath.blocker.ui.components.Haptics
import com.clearpath.blocker.ui.components.Heading
import com.clearpath.blocker.ui.components.LabeledField
import com.clearpath.blocker.ui.components.OptionSelector
import com.clearpath.blocker.ui.components.PrimaryButton
import com.clearpath.blocker.ui.components.QuietButton
import com.clearpath.blocker.ui.components.TextAction
import com.clearpath.blocker.ui.components.pressFeedback
import com.clearpath.blocker.ui.components.rememberMotionEnabled
import com.clearpath.blocker.ui.theme.Clearpath
import com.clearpath.blocker.ui.theme.ClearpathType
import com.clearpath.blocker.ui.theme.DesignTokens
import com.clearpath.blocker.ui.theme.Easings
import com.clearpath.blocker.viewmodel.Sheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Square full-width sheet with a title, a Close button and an optional pinned footer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SquareSheet(
    title: String,
    subtitle: String? = null,
    onClose: () -> Unit,
    scroll: ScrollState = rememberScrollState(),
    footer: (@Composable ColumnScope.(slideAway: (() -> Unit) -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.(slideAway: (() -> Unit) -> Unit) -> Unit,
) {
    val c = Clearpath.colors
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Slides the sheet out first, then runs the action that removes it.
    val slideAway: (() -> Unit) -> Unit = { then -> scope.launch { sheet.hide() }.invokeOnCompletion { then() } }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        shape = RectangleShape,
        containerColor = c.surface,
        contentColor = c.text,
        tonalElevation = 0.dp,
        scrimColor = Color(DesignTokens.SCRIM),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 24.dp),
    ) {
        Column(Modifier.imePadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, style = ClearpathType.sheetTitle, color = c.text)
                    if (subtitle != null) Text(subtitle, style = ClearpathType.meta, color = c.textSecondary)
                }
                TextAction("Close", { slideAway(onClose) })
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scroll)
                    .then(if (footer == null) Modifier.navigationBarsPadding() else Modifier)
                    .padding(bottom = 16.dp),
            ) { content(slideAway) }
            if (footer != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind { drawRect(c.divider, size = Size(size.width, 1.dp.toPx())) }
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) { footer(slideAway) }
            }
        }
    }
}

@Composable
fun EditorSheet(
    editor: Sheet.Editor,
    lockedUntil: String?,
    check: (Sheet.Editor) -> DomainCheck,
    ruleName: (String) -> String,
    onEdit: ((Sheet.Editor) -> Sheet.Editor) -> Unit,
    onSave: () -> String?,
    onDelete: () -> String?,
    onClose: () -> Unit,
) {
    val c = Clearpath.colors
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val motion = rememberMotionEnabled()
    val rule = editor.draft
    val editable = lockedUntil == null
    val result = remember(editor.domainInput, rule.id) { check(editor) }
    val problem = if (rule.builtIn) null else domainProblem(editor.domainInput, result, ruleName)
    // Errors wait until typing stops, and clear on the next key.
    var showProblem by remember { mutableStateOf(false) }
    LaunchedEffect(editor.domainInput) {
        showProblem = false
        if (editor.domainInput.isNotBlank()) {
            delay(600)
            showProblem = true
        }
    }
    var saveError by remember { mutableStateOf<String?>(null) }
    var messageMissing by remember { mutableStateOf(false) }

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val requester = remember { FocusRequester() }

    fun save(slideAway: (() -> Unit) -> Unit) {
        saveError = null
        when {
            problem != null -> {
                showProblem = true
                scope.launch { scroll.animateScrollTo(0) }
                runCatching { requester.requestFocus() }
            }
            rule.message.isBlank() -> messageMissing = true
            else -> {
                saveError = onSave()
                if (saveError == null) {
                    Haptics.confirm(view)
                    slideAway(onClose)
                    return
                }
            }
        }
        Haptics.reject(view)
    }

    SquareSheet(
        title = if (editor.isNew) "Add website" else rule.name,
        subtitle = lockedUntil,
        onClose = onClose,
        scroll = scroll,
        footer = if (!editable) null else {
            { slideAway ->
                saveError?.let {
                    Text(it, Modifier.padding(bottom = 8.dp), style = ClearpathType.meta, color = c.destructive)
                }
                PrimaryButton("Save", { save(slideAway) })
            }
        },
    ) { slideAway ->
        if (rule.builtIn) {
            Text(
                "Covers ${joinNames(rule.domains.toList())}, with every subdomain.",
                Modifier.padding(horizontal = 16.dp), style = ClearpathType.body, color = c.textSecondary,
            )
            Spacer(Modifier.height(24.dp))
        } else {
            LaunchedEffect(Unit) {
                if (editor.isNew && editor.domainInput.isEmpty()) {
                    delay(DesignTokens.Motion.SHEET_IN.toLong())
                    runCatching { requester.requestFocus() }
                }
            }
            LabeledField(
                label = "Website",
                value = editor.domainInput,
                onValueChange = { text -> onEdit { it.copy(domainInput = text) } },
                helper = domainPreview(result, ruleName),
                helperEmphasis = problem == null,
                errorText = problem.takeIf { showProblem },
                placeholder = "reddit.com",
                enabled = editable,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.padding(horizontal = 16.dp),
                fieldModifier = Modifier.focusRequester(requester),
            )
            Spacer(Modifier.height(24.dp))
        }

        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("When you open it", style = ClearpathType.bodyStrong, color = c.text)
            Spacer(Modifier.height(8.dp))
            OptionSelector(
                listOf(Mode.HARD_BLOCK to "Hard block", Mode.PAUSE_CHECK to "Pause check", Mode.QUIET_BANNER to "Quiet banner"),
                rule.mode, { m -> onEdit { it.copy(draft = it.draft.copy(mode = m)) } }, enabled = editable,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (rule.mode) {
                    Mode.HARD_BLOCK -> "Covers the page until you leave."
                    Mode.PAUSE_CHECK -> "Waits a moment, then lets you go on."
                    Mode.QUIET_BANNER -> "Shows a 4-second note. The page stays usable."
                },
                style = ClearpathType.body, color = c.textSecondary,
            )
        }
        Reveal(rule.mode == Mode.PAUSE_CHECK, motion) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp)) {
                Text("Wait", style = ClearpathType.bodyStrong, color = c.text)
                Spacer(Modifier.height(8.dp))
                OptionSelector(
                    PAUSE_CHOICES.map { it to "$it s" }, rule.pauseSeconds,
                    { s -> onEdit { it.copy(draft = it.draft.copy(pauseSeconds = s)) } }, enabled = editable,
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        val left = MAX_MESSAGE - rule.message.length
        LabeledField(
            label = "Message",
            value = rule.message,
            onValueChange = { text ->
                messageMissing = false
                onEdit { it.copy(draft = it.draft.copy(message = text.take(MAX_MESSAGE))) }
            },
            helper = AnnotatedString(if (left <= 20) "$left left" else "Shown when you open the site"),
            errorText = if (messageMissing) "Write a message or choose one below" else null,
            enabled = editable,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (editable) {
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                QUICK_MESSAGES.forEach { text ->
                    QuickMessage(text, rule.message == text) {
                        messageMissing = false
                        onEdit { it.copy(draft = it.draft.copy(message = text)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Reveal(rule.mode == Mode.HARD_BLOCK, motion) {
            CheckboxRow(
                "Allow 2 min", "Adds a short exception to the block screen", rule.allowTwoMinutes,
                { on -> onEdit { it.copy(draft = it.draft.copy(allowTwoMinutes = on)) } }, enabled = editable,
            )
        }
        CheckboxRow(
            "Spoken cue", "Reads the message aloud", rule.speak,
            { on -> onEdit { it.copy(draft = it.draft.copy(speak = on)) } }, enabled = editable,
        )
        if (!editor.isNew && !rule.builtIn && editable) {
            TextAction(
                "Delete website",
                {
                    saveError = onDelete()
                    if (saveError == null) slideAway(onClose)
                },
                destructive = true,
            )
        }
    }
}

@Composable
private fun Reveal(visible: Boolean, motion: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(
    visible,
    enter = if (motion) expandVertically(tween(200, easing = Easings.move)) + fadeIn(tween(100, 100)) else expandVertically(tween(0)),
    exit = if (motion) shrinkVertically(tween(200, easing = Easings.move)) + fadeOut(tween(100)) else shrinkVertically(tween(0)),
) { content() }

@Composable
private fun QuickMessage(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .pressFeedback(source)
            .selectable(selected, source, indication = null, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            Modifier
                .drawBehind {
                    if (selected) drawRect(c.text, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                }
                .padding(vertical = 4.dp),
            style = ClearpathType.bodyStrong, color = if (selected) c.text else c.textSecondary,
        )
    }
}

private fun domainProblem(input: String, result: DomainCheck, ruleName: (String) -> String): String? = when (result) {
    is DomainCheck.Ok, is DomainCheck.CoversExisting -> null
    is DomainCheck.AlreadyCovered -> {
        val name = ruleName(result.byRuleId)
        if (name == result.domain) "$name is already on your list" else "$name already covers ${result.domain}"
    }
    DomainCheck.Invalid -> when {
        input.isBlank() -> "Enter a website, like reddit.com"
        input.any { it.isDigit() } && input.none { it.isLetter() } || "localhost" in input ->
            "Clearpath can only block public websites"
        else -> "That isn\u2019t a full address. Try reddit.com"
    }
}

private fun domainPreview(result: DomainCheck, ruleName: (String) -> String): AnnotatedString {
    fun blocks(domain: String, tail: String) = buildAnnotatedString {
        append("Blocks ")
        withStyle(SpanStyle(fontFamily = ClearpathType.state.fontFamily, fontWeight = ClearpathType.state.fontWeight)) {
            append(domain)
        }
        append(tail)
    }
    return when (result) {
        is DomainCheck.Ok -> blocks(result.domain, " and everything under it")
        is DomainCheck.CoversExisting ->
            blocks(result.domain, " and everything under it, including ${joinNames(result.ruleIds.map(ruleName))}")
        else -> AnnotatedString("Type an address or paste a link")
    }
}

@Composable
fun ToolsSheet(
    diagnostics: Diagnostics,
    lockedUntil: String?,
    onPause: (Int) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Clearpath.colors
    val locked = lockedUntil != null
    val reason = lockedUntil?.let { "Not available. $it." }
    SquareSheet("Tools", onClose = onClose) { slideAway ->
        Heading("Pause all sites", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        if (reason != null) {
            Text(reason, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = ClearpathType.body, color = c.textSecondary)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            QuietButton("10 minutes", { slideAway { onPause(10) } }, Modifier.weight(1f), enabled = !locked)
            QuietButton("30 minutes", { slideAway { onPause(30) } }, Modifier.weight(1f), enabled = !locked)
        }
        Heading("Backup", Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 4.dp))
        ToolRow("Export a file", null, true, false, onExport)
        ToolRow("Import a file", reason, !locked, true, onImport)
        Heading("Diagnostics", Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 4.dp))
        if (diagnostics.browser == null) {
            Text(
                "Open a website in your browser, then come back.",
                Modifier.padding(horizontal = 16.dp), style = ClearpathType.body, color = c.textSecondary,
            )
        } else {
            var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(Unit) {
                while (true) {
                    now = SystemClock.elapsedRealtime()
                    delay(1000)
                }
            }
            Fact("Last browser", BrowserRegistry.label(diagnostics.browser))
            Fact("Last site", diagnostics.host.orEmpty())
            Fact("Found by", if (diagnostics.foundBy == FoundBy.FALLBACK) "Fallback search" else "Address bar")
            Fact("Field", diagnostics.viewId.orEmpty())
            Fact("Checked", ago(now - diagnostics.checkedAt))
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun ago(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s < 60) "$s s ago" else if (s < 3600) "${s / 60} min ago" else "${s / 3600} h ago"
}

@Composable
private fun ToolRow(label: String, note: String?, enabled: Boolean, divider: Boolean, onClick: () -> Unit) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .drawBehind { if (divider) drawRect(c.divider, Offset(16.dp.toPx(), 0f), Size(size.width, 1.dp.toPx())) }
            .pressFeedback(source)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = ClearpathType.title, color = if (enabled) c.text else c.textSecondary)
        if (note != null) Text(note, style = ClearpathType.meta, color = c.textSecondary)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    val c = Clearpath.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = ClearpathType.body, color = c.textSecondary)
        Text(
            value, Modifier.weight(1f).padding(start = 16.dp), style = ClearpathType.body, color = c.text,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
fun AccessibilityHelpSheet(onOpenSettings: () -> Unit, onOpenAppInfo: () -> Unit, onClose: () -> Unit) {
    val c = Clearpath.colors
    SquareSheet(
        "Turn on accessibility access", onClose = onClose,
        footer = { PrimaryButton("Open settings", onOpenSettings) },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                "Clearpath reads the address bar in your browser to see which site is open. It stays on this phone. Nothing is sent.",
                style = ClearpathType.body, color = c.text,
            )
            Spacer(Modifier.height(16.dp))
            listOf("1. Open Installed apps", "2. Choose Clearpath", "3. Turn it on").forEach {
                Text(it, Modifier.padding(vertical = 4.dp), style = ClearpathType.title, color = c.text)
            }
            Spacer(Modifier.height(24.dp))
            Text("Switch greyed out?", style = ClearpathType.title, color = c.text)
            Spacer(Modifier.height(4.dp))
            Text(
                "Android 13 and newer holds this back for apps installed from a file. Try the switch once, then open app info, tap the menu at top right and choose Allow restricted settings.",
                style = ClearpathType.body, color = c.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            QuietButton("Open app info", onOpenAppInfo, Modifier.fillMaxWidth().background(c.surface))
        }
    }
}
