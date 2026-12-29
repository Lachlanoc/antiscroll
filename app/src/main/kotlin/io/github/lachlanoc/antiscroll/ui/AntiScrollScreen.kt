package io.github.lachlanoc.antiscroll.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.TargetApp

private val DEFAULT_MESSAGE = AntiScrollConfig().customMessage

@Composable
fun AntiScrollScreen(
    settings: AntiScrollSettings,
    rejectedChanges: Int,
    onChange: ((AntiScrollSettings) -> AntiScrollSettings) -> Unit,
) {
    val config = settings.antiScroll
    fun changeConfig(change: (AntiScrollConfig) -> AntiScrollConfig) =
        onChange { it.copy(antiScroll = change(it.antiScroll)) }

    val apps = TargetApp.entries.filter { app -> settings.configFor(app).let { it.enabled && it.antiScrollEnabled } }

    ScreenColumn {
        SupportingText(stringResource(R.string.anti_scroll_intro))
        if (apps.isEmpty()) {
            SupportingText(stringResource(R.string.anti_scroll_no_apps))
        } else {
            AppList(apps, stringResource(R.string.anti_scroll_apps, apps.joinToString { it.displayName }))
        }

        GroupHeading(stringResource(R.string.anti_scroll_trigger_heading))
        SectionCard {
            SettingSlider(
                title = stringResource(R.string.anti_scroll_bursts),
                value = config.scrollBurstThreshold,
                range = 5..60,
                resetKey = rejectedChanges,
                valueLabel = { stringResource(R.string.anti_scroll_bursts_value, it, config.rollingWindowSeconds) },
                onCommit = { value -> changeConfig { it.copy(scrollBurstThreshold = value) } },
            )
            SettingSlider(
                title = stringResource(R.string.anti_scroll_minutes),
                value = config.continuousScrollSeconds / 60,
                range = 1..15,
                resetKey = rejectedChanges,
                valueLabel = { stringResource(R.string.anti_scroll_minutes_value, it) },
                onCommit = { value -> changeConfig { it.copy(continuousScrollSeconds = value * 60) } },
            )
        }

        GroupHeading(stringResource(R.string.anti_scroll_card_heading))
        PauseCardPreview(config)
        SectionCard {
            SettingSlider(
                title = stringResource(R.string.anti_scroll_countdown),
                value = config.pauseCountdownSeconds,
                range = 5..30,
                resetKey = rejectedChanges,
                valueLabel = { stringResource(R.string.seconds_value, it) },
                onCommit = { value -> changeConfig { it.copy(pauseCountdownSeconds = value) } },
            )
            SettingTextField(
                label = stringResource(R.string.anti_scroll_message),
                value = config.customMessage,
                supporting = stringResource(R.string.anti_scroll_message_support),
                onSave = { text -> changeConfig { it.copy(customMessage = text.ifEmpty { DEFAULT_MESSAGE }) } },
                placeholder = DEFAULT_MESSAGE,
                resetKey = rejectedChanges,
            )
            SwitchRow(
                title = stringResource(R.string.anti_scroll_recall),
                supporting = stringResource(R.string.anti_scroll_recall_body),
                checked = config.showRecallPrompts,
                onCheckedChange = { show -> changeConfig { it.copy(showRecallPrompts = show) } },
            )
        }

        GroupHeading(stringResource(R.string.block_card_heading))
        SectionCard {
            SettingTextField(
                label = stringResource(R.string.block_card_message),
                value = settings.fullAppBlockMessage.orEmpty(),
                supporting = stringResource(R.string.block_card_message_support),
                onSave = { text -> onChange { it.copy(fullAppBlockMessage = text.ifEmpty { null }) } },
                resetKey = rejectedChanges,
            )
        }
    }
}

/** A small picture of the pause card as it is now set. The service draws the real one. */
@Composable
private fun PauseCardPreview(config: AntiScrollConfig) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.anti_scroll_preview, config.customMessage)
    Surface(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        shape = MaterialTheme.shapes.medium,
        color = colors.background,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                LimitedFontScale(1.3f) {
                    Text(config.customMessage, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp))
                    if (config.showRecallPrompts) {
                        Text(
                            stringResource(R.string.anti_scroll_recall_example),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            CountdownRing(
                progress = 1f,
                label = config.pauseCountdownSeconds.toString(),
                description = "",
                size = 72.dp,
            )
        }
    }
}
