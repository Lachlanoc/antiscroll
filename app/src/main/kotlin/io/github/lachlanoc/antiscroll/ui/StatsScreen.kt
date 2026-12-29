package io.github.lachlanoc.antiscroll.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import java.time.LocalDate
import java.time.format.TextStyle

private val CHART_HEIGHT = 132.dp
private val BAR_LABEL_HEIGHT = 24.dp
private val TWO_COLUMNS_WIDTH = 640.dp

/** [week] is null until loaded. Its last day is today. */
@Composable
fun StatsScreen(week: List<DayStats>?, onClear: () -> Unit) {
    var showsWholeWeek by rememberSaveable { mutableStateOf(false) }
    var selectedDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    ScreenColumn(maxWidth = 1000.dp) {
        if (week != null) {
            // Also after midnight, when the chosen day may have left the week.
            val day = week.firstOrNull { it.date == selectedDate } ?: week.last()
            val shown = if (showsWholeWeek) week else listOf(day)
            val overview = @Composable { modifier: Modifier ->
                Column(modifier, Arrangement.spacedBy(12.dp)) {
                    StatsHeadline(week, day.takeIf { !showsWholeWeek })
                    BlocksChart(
                        week = week,
                        shown = shown,
                        showsWholeWeek = showsWholeWeek,
                        onSelectDay = { selectedDate = it; showsWholeWeek = false },
                        onSelectWeek = { showsWholeWeek = it },
                    )
                }
            }
            val details = @Composable { modifier: Modifier ->
                Column(modifier, Arrangement.spacedBy(12.dp)) {
                    val apps = shown.combined()
                    PauseOutcomes(apps)
                    TimeByApp(apps)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= TWO_COLUMNS_WIDTH && !isLargeText()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        overview(Modifier.weight(1f))
                        details(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        overview(Modifier)
                        details(Modifier)
                    }
                }
            }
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

/** [day] is null for the whole week. */
@Composable
private fun StatsHeadline(week: List<DayStats>, day: DayStats?) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val weekBlocks = week.sumOf { it.blocks }
    Headline(
        when {
            day == null && weekBlocks == 0 -> stringResource(R.string.stats_none_week)
            day == null -> pluralStringResource(R.plurals.stats_blocked_week, weekBlocks, weekBlocks)
            day == week.last() && day.blocks == 0 -> stringResource(R.string.stats_none_today)
            day == week.last() -> pluralStringResource(R.plurals.stats_blocked_today, day.blocks, day.blocks)
            day.blocks == 0 -> stringResource(R.string.stats_none_day, dayName(day))
            else -> pluralStringResource(R.plurals.stats_blocked_day, day.blocks, day.blocks, dayName(day))
        },
    )
    if (day != null) {
        SupportingText(pluralStringResource(R.plurals.stats_week_total, weekBlocks, weekBlocks))
    }
}

@Composable
private fun dayName(day: DayStats): String = day.date.dayOfWeek.getDisplayName(TextStyle.FULL, currentLocale())

/**
 * Blocks per day. All bars measure the same thing, so they share one hue, brighter for what the rest
 * of the page is about. Only that bar and the highest have a number; screen readers get them all.
 */
@Composable
private fun BlocksChart(
    week: List<DayStats>,
    shown: List<DayStats>,
    showsWholeWeek: Boolean,
    onSelectDay: (LocalDate) -> Unit,
    onSelectWeek: (Boolean) -> Unit,
) {
    val highest = week.maxOf { it.blocks }
    SectionCard(Modifier.testTag("blocks_chart")) {
        Column {
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                week.forEach { day ->
                    DayBar(
                        day = day,
                        fraction = if (highest == 0) 0f else day.blocks / highest.toFloat(),
                        isShown = day in shown,
                        isSelected = !showsWholeWeek && day in shown,
                        showNumber = day.blocks > 0 && (day.blocks == highest || (!showsWholeWeek && day in shown)),
                        onSelect = { onSelectDay(day.date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        FilterChip(
            selected = showsWholeWeek,
            onClick = { onSelectWeek(!showsWholeWeek) },
            label = { Text(stringResource(R.string.stats_whole_week)) },
        )
    }
}

@Composable
private fun DayBar(
    day: DayStats,
    fraction: Float,
    isShown: Boolean,
    isSelected: Boolean,
    showNumber: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // A day without blocks still has a mark, but a gray one.
    val barHeight by animateDpAsState(
        ((CHART_HEIGHT - BAR_LABEL_HEIGHT) * fraction).coerceAtLeast(2.dp),
        label = "bar height",
    )
    val barColor by animateColorAsState(
        when {
            day.blocks == 0 -> colors.outlineVariant
            isShown -> colors.primary
            else -> MutedBarColor
        },
        label = "bar color",
    )
    val description = pluralStringResource(R.plurals.stats_bar_description, day.blocks, dayName(day), day.blocks)
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LimitedFontScale(1.2f) {
            Column(
                Modifier.height(CHART_HEIGHT).clearAndSetSemantics {},
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showNumber) {
                    Text(day.blocks.toString(), color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                }
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .widthIn(max = 28.dp)
                        .fillMaxWidth()
                        .height(barHeight)
                        .background(barColor, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                )
            }
            HorizontalDivider()
            Text(
                day.date.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, currentLocale()),
                Modifier.padding(vertical = 6.dp).clearAndSetSemantics {},
                color = if (isShown) colors.onSurface else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun PauseOutcomes(apps: List<DailyAppStats>) {
    val pauses = apps.sumOf { it.antiScrollTriggers }
    val left = apps.sumOf { it.antiScrollLeftCount }
    SectionCard {
        if (pauses == 0) {
            CardTitle(stringResource(R.string.stats_no_pauses))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CardTitle(pluralStringResource(R.plurals.stats_left_of, pauses, left, pauses))
                SupportingText(stringResource(R.string.stats_left_of_body))
            }
            Meter(left / pauses.toFloat())
        }
    }
}

@Composable
private fun TimeByApp(apps: List<DailyAppStats>) = SectionCard {
    val longest = apps.maxOfOrNull { it.observedDurationMillis } ?: 0L
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CardTitle(stringResource(R.string.stats_time, durationText(apps.sumOf { it.observedDurationMillis })))
        SupportingText(stringResource(R.string.stats_time_note))
    }
    if (apps.isEmpty()) SupportingText(stringResource(R.string.stats_empty))
    apps.sortedByDescending { it.observedDurationMillis }.forEach { app ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isLargeText = isLargeText()
            if (!isLargeText) AppIcon(app.app)
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Row {
                    Text(app.app.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (!isLargeText) Text(durationText(app.observedDurationMillis))
                }
                if (isLargeText) Text(durationText(app.observedDurationMillis))
                Meter(if (longest == 0L) 0f else app.observedDurationMillis / longest.toFloat())
                SupportingText(stringResource(R.string.stats_app_line, app.blocksCount, app.antiScrollTriggers))
            }
        }
    }
}

/** How large a part is. The same numbers are always beside it in words, so screen readers skip it. */
@Composable
private fun Meter(fraction: Float, height: Dp = 8.dp) {
    val shape = RoundedCornerShape(height / 2)
    val filled by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "meter")
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clearAndSetSemantics {},
    ) {
        if (filled > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(filled)
                    .height(height)
                    .background(MaterialTheme.colorScheme.primary, shape),
            )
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
