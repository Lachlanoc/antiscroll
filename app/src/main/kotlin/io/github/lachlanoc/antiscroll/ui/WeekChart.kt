package io.github.lachlanoc.antiscroll.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TimeWindow
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle

private const val DAY_MINUTES = 24 * 60
private val DAY_LABEL_WIDTH = 24.dp

/** Part of one day, in minutes from midnight. The end is exclusive and may be 1440. */
data class DaySpan(val start: Int, val end: Int)

/**
 * When a schedule applies on each day, Monday first. A window that runs past midnight is split over
 * two days, and overlapping windows are joined.
 */
fun weekSpans(schedule: ScheduleProfile): List<List<DaySpan>> {
    if (schedule.isBuiltInAlwaysOn) return List(7) { listOf(DaySpan(0, DAY_MINUTES)) }
    val week = List(7) { mutableListOf<DaySpan>() }
    for (window in schedule.windows) {
        for (day in window.daysOfWeek) {
            if (window.endMinuteOfDay > window.startMinuteOfDay) {
                week[day - 1] += DaySpan(window.startMinuteOfDay, window.endMinuteOfDay)
            } else {
                week[day - 1] += DaySpan(window.startMinuteOfDay, DAY_MINUTES)
                if (window.endMinuteOfDay > 0) week[day % 7] += DaySpan(0, window.endMinuteOfDay)
            }
        }
    }
    return week.map(::joined)
}

private fun joined(spans: List<DaySpan>): List<DaySpan> =
    spans.sortedBy { it.start }.fold(emptyList()) { done, next ->
        val last = done.lastOrNull()
        if (last != null && next.start <= last.end) {
            done.dropLast(1) + last.copy(end = maxOf(last.end, next.end))
        } else {
            done + next
        }
    }

/**
 * A row per day with the scheduled hours filled in, and a mark at [now]. Screen readers skip it, so
 * always say the times in words too.
 */
@Composable
fun WeekChart(schedule: ScheduleProfile, now: ZonedDateTime, modifier: Modifier = Modifier, showHours: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val locale = currentLocale()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LimitedFontScale(1.2f) {
        Column(modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.spacedBy(5.dp)) {
            weekSpans(schedule).forEachIndexed { index, spans ->
                val day = DayOfWeek.of(index + 1)
                val isToday = day == now.dayOfWeek
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        day.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                        Modifier.width(DAY_LABEL_WIDTH),
                        color = if (isToday) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Canvas(Modifier.weight(1f).height(10.dp)) {
                        val radius = CornerRadius(size.height / 2)
                        fun x(minute: Int): Float {
                            val along = size.width * minute / DAY_MINUTES
                            return if (isRtl) size.width - along else along
                        }
                        drawRoundRect(colors.surfaceContainerHighest, cornerRadius = radius)
                        for (span in spans) {
                            val left = minOf(x(span.start), x(span.end))
                            val width = size.width * (span.end - span.start) / DAY_MINUTES
                            drawRoundRect(colors.primary, Offset(left, 0f), Size(width, size.height), radius)
                        }
                        if (isToday) {
                            val mark = 3.dp.toPx()
                            val center = x(now.hour * 60 + now.minute).coerceIn(mark, size.width - mark)
                            // With an edge, so that it shows on both the track and a filled part.
                            drawRect(colors.surfaceContainer, Offset(center - mark, 0f), Size(mark * 2, size.height))
                            drawRect(colors.onSurface, Offset(center - mark / 3, 0f), Size(mark * 2 / 3, size.height))
                        }
                    }
                }
            }
            if (showHours) {
                Row(Modifier.padding(start = DAY_LABEL_WIDTH)) {
                    // Centered under a quarter, half and three quarters of the bar.
                    Spacer(Modifier.weight(1f))
                    listOf(6, 12, 18).forEach { hour ->
                        Text(
                            hourText(hour),
                            Modifier.weight(2f),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
