package com.clearpath.blocker.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.clearpath.blocker.ui.theme.Clearpath
import com.clearpath.blocker.ui.theme.ClearpathType

/** Square press tint and focus outline. Replaces Material's rounded ripple everywhere. */
fun Modifier.pressFeedback(source: MutableInteractionSource, tint: Color? = null): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val c = Clearpath.colors
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.08f else 0f, tween(if (pressed) 0 else 100), label = "press",
    )
    val focus = if (focused) Modifier.border(2.dp, c.text) else Modifier
    this.drawBehind { if (alpha > 0f) drawRect(tint ?: c.text, alpha = alpha) }.then(focus)
}

/** True from the font scale where side-by-side controls stack. */
@Composable
fun isLargeText(from: Float = 1.3f): Boolean = LocalDensity.current.fontScale >= from

/** Limits how far very large styles grow with the system font size. */
@Composable
fun TextStyle.cappedAt(scale: Float): TextStyle {
    val actual = LocalDensity.current.fontScale
    if (actual <= scale) return this
    return copy(fontSize = fontSize * (scale / actual), lineHeight = lineHeight * (scale / actual))
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.semantics { heading() },
        style = ClearpathType.heading, color = Clearpath.colors.text,
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill by animateColorAsState(
        when {
            !enabled -> c.surfaceHigh
            pressed -> c.primaryPressed
            else -> c.primary
        },
        tween(if (pressed) 0 else 100), label = "primary",
    )
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(fill)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ClearpathType.title, color = if (enabled) c.onPrimary else c.textSecondary)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .background(c.surfaceHigh)
            .pressFeedback(source)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, style = ClearpathType.title, textAlign = TextAlign.Center,
            color = if (enabled) c.text else c.textSecondary,
        )
    }
}

@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val c = Clearpath.colors
    val color = if (destructive) c.destructive else c.text
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressFeedback(source, color)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ClearpathType.title, color = color)
    }
}

/** Equal square segments; stacks vertically at large font sizes. */
@Composable
fun <T> OptionSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val group = modifier.fillMaxWidth().selectableGroup()
    if (isLargeText()) {
        Column(group, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { (value, label) ->
                Segment(label, value == selected, enabled, Modifier.fillMaxWidth()) { onSelect(value) }
            }
        }
    } else {
        Row(group, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { (value, label) ->
                Segment(label, value == selected, enabled, Modifier.weight(1f)) { onSelect(value) }
            }
        }
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (selected) c.primary else c.surfaceHigh, tween(100), label = "segment")
    Box(
        modifier
            .heightIn(min = 48.dp)
            .background(fill)
            .pressFeedback(source)
            .selectable(selected, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = ClearpathType.bodyStrong, textAlign = TextAlign.Center, maxLines = 2,
            color = if (selected) c.onPrimary else if (enabled) c.text else c.textSecondary,
        )
    }
}

@Composable
fun CheckboxRow(
    title: String,
    note: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (checked) c.primary else Color.Transparent, tween(100), label = "check")
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .pressFeedback(source)
            .toggleable(checked, source, indication = null, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ClearpathType.title, color = if (enabled) c.text else c.textSecondary)
            Text(note, style = ClearpathType.meta, color = c.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Text(if (checked) "On" else "Off", Modifier.clearAndSetSemantics { }, style = ClearpathType.state, color = c.text)
        Spacer(Modifier.width(12.dp))
        Canvas(Modifier.size(24.dp)) {
            val stroke = 2.dp.toPx()
            drawRect(fill)
            if (checked) {
                val u = size.width / 24f
                val tick = Path().apply {
                    moveTo(6 * u, 12.5f * u)
                    lineTo(10.5f * u, 17 * u)
                    lineTo(18.5f * u, 8 * u)
                }
                drawPath(tick, c.onPrimary, style = Stroke(2.5f * u, cap = StrokeCap.Square))
            } else {
                drawRect(
                    c.control, Offset(stroke / 2, stroke / 2),
                    Size(size.width - stroke, size.height - stroke), style = Stroke(stroke),
                )
            }
        }
    }
}

/** Label, square field with a 2dp underline, and a reserved helper line so nothing jumps. */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    helper: AnnotatedString,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    placeholder: String = "",
    errorText: String? = null,
    helperEmphasis: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val c = Clearpath.colors
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val underline by animateColorAsState(
        when {
            errorText != null -> c.destructive
            focused || helperEmphasis -> c.text
            else -> c.control
        },
        tween(100), label = "underline",
    )
    Column(modifier.fillMaxWidth()) {
        Text(label, style = ClearpathType.bodyStrong, color = c.text)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = ClearpathType.field.copy(color = c.text),
            cursorBrush = SolidColor(c.text),
            interactionSource = source,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier = fieldModifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    if (errorText != null) error(errorText)
                },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .heightIn(min = 56.dp)
                        .background(c.surfaceHigh)
                        .drawBehind {
                            val t = 2.dp.toPx()
                            drawRect(underline, Offset(0f, size.height - t), Size(size.width, t))
                        }
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = ClearpathType.field, color = c.textSecondary)
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            errorText?.let(::AnnotatedString) ?: helper,
            Modifier.heightIn(min = 20.dp),
            style = ClearpathType.meta,
            color = when {
                errorText != null -> c.destructive
                helperEmphasis -> c.text
                else -> c.textSecondary
            },
        )
    }
}
