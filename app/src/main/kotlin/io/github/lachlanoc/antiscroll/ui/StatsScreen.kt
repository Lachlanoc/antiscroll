package io.github.lachlanoc.antiscroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.DailyAppStats

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    range: StatsRange,
    stats: List<DailyAppStats>?,
    onSelectRange: (StatsRange) -> Unit,
    onClear: () -> Unit,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    ScreenColumn {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            StatsRange.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == range,
                    onClick = { onSelectRange(option) },
                    modifier = Modifier.fillMaxHeight(), // Equal halves when large text wraps in only one.
                    shape = SegmentedButtonDefaults.itemShape(index, StatsRange.entries.size),
                ) {
                    Text(
                        stringResource(
                            when (option) {
                                StatsRange.TODAY -> R.string.stats_today
                                StatsRange.LAST_7_DAYS -> R.string.stats_week
                            },
                        ),
                    )
                }
            }
        }

        if (stats != null) {
            val pauses = stats.sumOf { it.antiScrollTriggers }
            val left = stats.sumOf { it.antiScrollLeftCount }
            StatCard(stringResource(R.string.stats_blocks), stats.sumOf { it.blocksCount }.toString())
            StatCard(
                stringResource(R.string.stats_pauses),
                pauses.toString(),
                stringResource(R.string.stats_pauses_split, left, pauses - left),
            )
            StatCard(
                stringResource(R.string.stats_time),
                durationText(stats.sumOf { it.observedDurationMillis }),
                stringResource(R.string.stats_time_note),
            )
            AppBreakdown(stats)
        }

        SupportingText(stringResource(R.string.stats_local))
        OutlinedButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.stats_clear)) }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.stats_clear_title),
            body = stringResource(R.string.stats_clear_body),
            confirmLabel = stringResource(R.string.stats_clear_confirm),
            onConfirm = onClear,
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun StatCard(title: String, value: String, note: String? = null) {
    SectionCard {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            if (note != null) SupportingText(note)
        }
    }
}

@Composable
private fun AppBreakdown(stats: List<DailyAppStats>) {
    val active = stats.filter { it.blocksCount > 0 || it.antiScrollTriggers > 0 || it.observedDurationMillis > 0 }
    SectionCard {
        CardTitle(stringResource(R.string.stats_by_app))
        if (active.isEmpty()) SupportingText(stringResource(R.string.stats_empty))
        active.sortedByDescending { it.observedDurationMillis }.forEach { app ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.app)
                Column(Modifier.weight(1f)) {
                    Text(app.app.displayName, style = MaterialTheme.typography.bodyLarge)
                    if (isLargeText()) Text(durationText(app.observedDurationMillis))
                    SupportingText(stringResource(R.string.stats_app_line, app.blocksCount, app.antiScrollTriggers))
                }
                if (!isLargeText()) Text(durationText(app.observedDurationMillis))
            }
        }
    }
}

@Composable
private fun durationText(millis: Long): String {
    val minutes = (millis / 60_000).toInt()
    return when {
        millis <= 0 -> stringResource(R.string.duration_none)
        minutes < 1 -> stringResource(R.string.duration_under_minute)
        minutes < 60 -> stringResource(R.string.duration_minutes, minutes)
        else -> stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
    }
}
