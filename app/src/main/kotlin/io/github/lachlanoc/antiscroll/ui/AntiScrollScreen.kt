package io.github.lachlanoc.antiscroll.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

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

    ScreenColumn {
        SupportingText(stringResource(R.string.anti_scroll_intro))
        SectionCard {
            CardTitle(stringResource(R.string.anti_scroll_trigger_heading))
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
        SectionCard {
            CardTitle(stringResource(R.string.anti_scroll_card_heading))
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
        SectionCard {
            CardTitle(stringResource(R.string.block_card_heading))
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
