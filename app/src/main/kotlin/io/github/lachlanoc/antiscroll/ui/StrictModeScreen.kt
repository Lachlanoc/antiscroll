package io.github.lachlanoc.antiscroll.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.StrictModeConfig

val COUNTDOWN_RANGE = 15..180

val FrictionMode.hasCountdown get() = this != FrictionMode.PHRASE_ONLY
val FrictionMode.hasPhrase get() = this != FrictionMode.COUNTDOWN_ONLY

@Composable
fun StrictModeScreen(
    config: StrictModeConfig,
    rejectedChanges: Int,
    onChange: ((StrictModeConfig) -> StrictModeConfig) -> Unit,
) {
    ScreenColumn {
        StrictModeSwitch(config.enabled, onSetEnabled = { enabled -> onChange { it.copy(enabled = enabled) } })

        GroupHeading(stringResource(R.string.strict_method_heading))
        RowGroup(Modifier.selectableGroup()) {
            FrictionMode.entries.forEach { mode ->
                ModeRow(mode, selected = mode == config.frictionMode) { onChange { it.copy(frictionMode = mode) } }
            }
        }
        SectionCard {
            if (config.frictionMode.hasCountdown) {
                SettingSlider(
                    title = stringResource(R.string.strict_duration),
                    value = config.countdownSeconds,
                    range = COUNTDOWN_RANGE,
                    step = 5,
                    resetKey = rejectedChanges,
                    valueLabel = { stringResource(R.string.seconds_value, it) },
                    onCommit = { value -> onChange { it.copy(countdownSeconds = value) } },
                )
            }
            if (config.frictionMode.hasPhrase) {
                SettingTextField(
                    label = stringResource(R.string.strict_custom_phrase),
                    value = config.customPhrase.orEmpty(),
                    supporting = stringResource(R.string.strict_custom_phrase_support),
                    onSave = { text -> onChange { it.copy(customPhrase = text.ifEmpty { null }) } },
                    resetKey = rejectedChanges,
                )
            }
        }
    }
}

/** The whole panel is the switch. */
@Composable
private fun StrictModeSwitch(enabled: Boolean, onSetEnabled: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (enabled) StatusPanelColor else colors.surfaceContainer, label = "strict mode")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onSetEnabled)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Headline(stringResource(if (enabled) R.string.strict_is_on else R.string.strict_is_off), Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = null)
        }
        Text(stringResource(R.string.strict_toggle_body), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ModeRow(mode: FrictionMode, selected: Boolean, onSelect: () -> Unit) {
    val (title, body) = when (mode) {
        FrictionMode.COUNTDOWN_ONLY -> R.string.strict_countdown to R.string.strict_countdown_body
        FrictionMode.PHRASE_ONLY -> R.string.strict_phrase to R.string.strict_phrase_body
        FrictionMode.COUNTDOWN_AND_PHRASE -> R.string.strict_both to R.string.strict_both_body
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            SupportingText(stringResource(body))
        }
    }
}
