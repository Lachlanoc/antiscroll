package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlin.math.roundToInt

/** A scrolling page whose content stays readable on tablets. */
@Composable
fun ScreenColumn(modifier: Modifier = Modifier, maxWidth: Dp = 640.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth(), colors = colors) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
fun SupportingText(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Text so large that names no longer fit beside icons and buttons, so rows should stack instead. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** Text in a bar of fixed height, which may grow with the phone's text size only up to [max]. */
@Composable
fun LimitedFontScale(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(max)),
        content = content,
    )
}

/** Names the group of rows or tiles below it. */
@Composable
fun GroupHeading(text: String) = Text(
    text,
    Modifier.padding(top = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The icons of [apps], and a sentence that names them for everyone who does not know the icons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppList(apps: List<TargetApp>, sentence: String) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { apps.forEach { AppIcon(it, size = 28.dp) } }
    SupportingText(sentence)
}

/** Rows that belong together, drawn as one block with thin gaps. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
    verticalArrangement = Arrangement.spacedBy(3.dp),
    content = content,
)

/**
 * A row, for use in a [RowGroup], that opens another page. [selected] is null when that page
 * replaces this one, and otherwise says whether it is the page now open beside the row.
 */
@Composable
fun NavigationRow(
    title: String,
    supporting: String,
    onClick: () -> Unit,
    @DrawableRes icon: Int? = null,
    selected: Boolean? = null,
    needsAttention: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected == true) colors.secondaryContainer else colors.surfaceContainer)
            .then(
                if (selected == null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick)
                },
            )
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                supporting,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    needsAttention -> colors.error
                    selected == true -> colors.onSecondaryContainer
                    else -> colors.onSurfaceVariant
                },
            )
        }
        if (selected == null) {
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

/** The whole row is one switch, for touch and for screen readers. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    contentPadding: PaddingValues = PaddingValues(),
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null && !isLargeText()) icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) SupportingText(supporting)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A [SwitchRow] for use in a [RowGroup]. */
@Composable
fun GroupSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    supporting: String? = null,
    icon: (@Composable () -> Unit)? = null,
) = SwitchRow(
        title,
        checked,
        onCheckedChange,
        Modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        supporting,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        icon = icon,
    )

/** The largest text on a page. Grows less than other text, so that long words still fit. */
@Composable
fun Headline(text: String, modifier: Modifier = Modifier) = LimitedFontScale(1.4f) {
    Text(
        text,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
    )
}

/**
 * Saves when the user lets go. A change of [resetKey] returns the slider to [value], for when the
 * new value was not saved.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingSlider(
    title: String,
    value: Int,
    range: IntRange,
    resetKey: Any,
    valueLabel: @Composable (Int) -> String,
    onCommit: (Int) -> Unit,
    step: Int = 1,
) {
    var draft by remember(value, resetKey) { mutableIntStateOf(value) }
    val label = valueLabel(draft)
    Column {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
            Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        }
        Slider(
            value = draft.toFloat(),
            onValueChange = { draft = ((it / step).roundToInt() * step).coerceIn(range) },
            onValueChangeFinished = { if (draft != value) onCommit(draft) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = label
            },
        )
    }
}

/**
 * A text setting with its own Save button, so that Strict Mode is not triggered by every letter.
 * [resetKey] works as in [SettingSlider].
 */
@Composable
fun SettingTextField(
    label: String,
    value: String,
    supporting: String,
    onSave: (String) -> Unit,
    placeholder: String? = null,
    resetKey: Any = Unit,
) {
    var draft by rememberSaveable(value, resetKey) { mutableStateOf(value) }
    Column {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.replace('\n', ' ').take(MAX_MESSAGE_LENGTH) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            supportingText = { Text(supporting) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            maxLines = 4,
        )
        if (draft.trim() != value) {
            TextButton(onClick = { onSave(draft.trim()) }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

private const val MAX_MESSAGE_LENGTH = 200

@Composable
fun ConfirmDialog(title: String, body: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) {
                Text(confirmLabel, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
