package io.github.lachlanoc.antiscroll.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.rules.isActiveAt
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private const val MAX_NAME_LENGTH = 40
private val NEW_WINDOW = TimeWindow(setOf(1, 2, 3, 4, 5), 9 * 60, 17 * 60)

/** Equal times mean 24 hours from the start. */
private val ALL_DAY = TimeWindow(emptySet(), 0, 0)

@Composable
fun SchedulesScreen(
    settings: AntiScrollSettings,
    currentTimeMillis: () -> Long,
    onEdit: (String) -> Unit,
    onCreate: () -> Unit,
) {
    val now = rememberNow(currentTimeMillis)
    ScreenColumn {
        SupportingText(stringResource(R.string.schedules_intro))
        settings.schedules.forEach { schedule ->
            val apps = TargetApp.entries.filter { settings.scheduleFor(settings.configFor(it)).id == schedule.id }
            if (schedule.isBuiltInAlwaysOn) {
                SectionCard { ScheduleSummary(schedule, apps, now) }
            } else {
                Card(
                    onClick = { onEdit(schedule.id) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ScheduleSummary(schedule, apps, now)
                    }
                }
            }
        }
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.schedule_new))
        }
    }
}

@Composable
private fun rememberNow(currentTimeMillis: () -> Long): ZonedDateTime =
    Instant.ofEpochMilli(rememberNowMillis(PauseState(), currentTimeMillis)).atZone(ZoneId.systemDefault())

/** When [schedule] applies, one line per window. */
@Composable
fun scheduleTimes(schedule: ScheduleProfile): List<String> =
    if (schedule.isBuiltInAlwaysOn) {
        listOf(stringResource(R.string.always_on_body))
    } else {
        schedule.windows.map { window ->
            stringResource(R.string.schedule_window_summary, daysText(window.daysOfWeek), timeRangeText(window))
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleSummary(schedule: ScheduleProfile, apps: List<TargetApp>, now: ZonedDateTime) {
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        CardTitle(schedule.name, Modifier.padding(end = 12.dp))
        // Always On says so itself.
        if (!schedule.isBuiltInAlwaysOn && schedule.isActiveAt(now.dayOfWeek.value, now.hour * 60 + now.minute)) {
            Text(
                stringResource(R.string.schedule_active_now),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
    if (!schedule.isBuiltInAlwaysOn) WeekChart(schedule, now)
    Column { scheduleTimes(schedule).forEach { SupportingText(it) } }
    if (apps.isNotEmpty()) {
        AppList(apps, stringResource(R.string.schedule_used_by, apps.joinToString { it.displayName }))
    }
}

/** Edits a copy, and closes itself once its save or delete has gone through (perhaps via the gate). */
@Composable
fun ScheduleEditorScreen(
    initial: ScheduleProfile?,
    schedules: List<ScheduleProfile>,
    lastAppliedId: String?,
    currentTimeMillis: () -> Long,
    onSave: (ScheduleProfile) -> String,
    onDelete: (String) -> String,
    onClose: () -> Unit,
) {
    val id = rememberSaveable { initial?.id ?: UUID.randomUUID().toString() }
    val isNew = rememberSaveable { initial == null }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var windows by rememberSaveable(stateSaver = WindowsSaver) {
        mutableStateOf(initial?.windows?.ifEmpty { null } ?: listOf(NEW_WINDOW))
    }
    var submittedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(lastAppliedId) {
        if (submittedId != null && submittedId == lastAppliedId) onClose()
    }

    val draft = ScheduleProfile(id, name.trim(), windows = windows)
    val error = validateSchedule(draft, schedules).takeIf { showErrors }

    val nameError = when (error) {
        ScheduleError.NAME_BLANK -> R.string.schedule_error_name_blank
        ScheduleError.NAME_TAKEN -> R.string.schedule_error_name_taken
        ScheduleError.NO_DAYS, null -> null // Shown at the days.
    }

    ScreenColumn {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_NAME_LENGTH) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.schedule_name)) },
            singleLine = true,
            isError = nameError != null,
            supportingText = nameError?.let { { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        SectionCard { WeekChart(draft, rememberNow(currentTimeMillis), showHours = true) }
        windows.forEachIndexed { index, window ->
            WindowCard(
                number = (index + 1).takeIf { windows.size > 1 },
                hasError = error == ScheduleError.NO_DAYS && window.daysOfWeek.isEmpty(),
                window = window,
                onChange = { changed -> windows = windows.mapIndexed { i, old -> if (i == index) changed else old } },
                onRemove = { windows = windows.filterIndexed { i, _ -> i != index } }.takeIf { windows.size > 1 },
            )
        }
        OutlinedButton(
            onClick = { windows = windows + NEW_WINDOW },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text(stringResource(R.string.schedule_add_window))
        }
        Button(
            onClick = {
                showErrors = true
                if (validateSchedule(draft, schedules) == null) submittedId = onSave(draft)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text(stringResource(R.string.save))
        }
        if (!isNew) {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.schedule_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.schedule_delete_title, initial?.name.orEmpty()),
            body = stringResource(R.string.schedule_delete_body),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { submittedId = onDelete(id) },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** [number] is null if there is only one window, which then needs no name. */
@Composable
private fun WindowCard(
    number: Int?,
    hasError: Boolean,
    window: TimeWindow,
    onChange: (TimeWindow) -> Unit,
    onRemove: (() -> Unit)?,
) {
    var pickingStart by rememberSaveable { mutableStateOf(false) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    val isAllDay = window.lasts24Hours && window.startMinuteOfDay == 0

    SectionCard {
        if (number != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CardTitle(stringResource(R.string.schedule_window_heading, number), Modifier.weight(1f))
                if (onRemove != null) {
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.schedule_remove_window)) }
                }
            }
        }
        DayPicker(window.daysOfWeek, onChange = { onChange(window.copy(daysOfWeek = it)) })
        if (hasError) {
            Text(
                stringResource(R.string.schedule_error_no_days),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SwitchRow(
            title = stringResource(R.string.schedule_all_day_switch),
            checked = isAllDay,
            onCheckedChange = { allDay ->
                val times = if (allDay) ALL_DAY else NEW_WINDOW
                onChange(window.copy(startMinuteOfDay = times.startMinuteOfDay, endMinuteOfDay = times.endMinuteOfDay))
            },
        )
        if (!isAllDay) {
            val start = @Composable { modifier: Modifier ->
                TimeTile(stringResource(R.string.schedule_starts), window.startMinuteOfDay, modifier) { pickingStart = true }
            }
            val end = @Composable { modifier: Modifier ->
                TimeTile(stringResource(R.string.schedule_ends), window.endMinuteOfDay, modifier) { pickingEnd = true }
            }
            if (isLargeText()) {
                start(Modifier.fillMaxWidth())
                end(Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    start(Modifier.weight(1f))
                    end(Modifier.weight(1f))
                }
            }
            if (window.lasts24Hours) SupportingText(stringResource(R.string.schedule_24_hours_hint))
            if (window.wrapsOvernight) SupportingText(stringResource(R.string.schedule_overnight_hint))
        }
    }

    if (pickingStart) {
        TimeDialog(
            title = stringResource(R.string.schedule_start_title),
            initialMinute = window.startMinuteOfDay,
            onPick = { onChange(window.copy(startMinuteOfDay = it)) },
            onDismiss = { pickingStart = false },
        )
    }
    if (pickingEnd) {
        TimeDialog(
            title = stringResource(R.string.schedule_end_title),
            initialMinute = window.endMinuteOfDay,
            onPick = { onChange(window.copy(endMinuteOfDay = it)) },
            onDismiss = { pickingEnd = false },
        )
    }
}

/** The week in one row if every day is big enough to tap, and otherwise in several. */
@Composable
private fun DayPicker(selected: Set<Int>, onChange: (Set<Int>) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val gap = 4.dp
    val minWidth = maxOf(48.dp, 32.dp * LocalDensity.current.fontScale + 8.dp)
    val fitting = ((maxWidth + gap) / (minWidth + gap)).toInt()
    val perRow = if (fitting >= 7) 7 else fitting.coerceIn(2, 4)
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        (1..7).chunked(perRow).forEach { days ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                days.forEach { day ->
                    DayToggle(
                        day = day,
                        isOn = day in selected,
                        onToggle = { on -> onChange(if (on) selected + day else selected - day) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(perRow - days.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayToggle(day: Int, isOn: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val fullName = DayOfWeek.of(day).getDisplayName(TextStyle.FULL_STANDALONE, currentLocale())
    Box(
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (isOn) colors.primaryContainer else colors.surfaceContainerHighest)
            .toggleable(value = isOn, role = Role.Checkbox, onValueChange = onToggle)
            .semantics { contentDescription = fullName }
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            dayName(day),
            Modifier.clearAndSetSemantics {},
            color = if (isOn) colors.onPrimaryContainer else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

@Composable
private fun TimeTile(label: String, minuteOfDay: Int, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick = onClick,
    modifier = modifier.semantics { role = Role.Button },
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor = MaterialTheme.colorScheme.onSurface,
) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        SupportingText(label)
        LimitedFontScale(1.4f) { Text(timeText(minuteOfDay), style = MaterialTheme.typography.titleLarge) }
    }
}

/** Not an `AlertDialog`: its margins leave too little width for the clock on a small phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initialMinute: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initialMinute / 60,
        initialMinute = initialMinute % 60,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    BasicAlertDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(8.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.width(IntrinsicSize.Min).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    title,
                    Modifier.fillMaxWidth().padding(bottom = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                // Only the clock scrolls, so that the buttons stay in view on a phone on its side.
                Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    // The clock face has a fixed size, so its numbers must too.
                    LimitedFontScale(1f) {
                        TimePicker(
                            state,
                            colors = TimePickerDefaults.colors(
                                periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { onPick(state.hour * 60 + state.minute); onDismiss() }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

@Composable
private fun dayName(day: Int): String = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, currentLocale())

@Composable
private fun daysText(days: Set<Int>): String {
    if (days.size == 7) return stringResource(R.string.schedule_every_day)
    val locale = currentLocale()
    return days.sorted().joinToString { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
}

@Composable
private fun timeText(minuteOfDay: Int): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    return LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
        .format(DateTimeFormatter.ofPattern(pattern, currentLocale()))
}

/** A whole hour, as short as it can be. */
@Composable
internal fun hourText(hour: Int): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h a"
    return LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(pattern, currentLocale()))
}

@Composable
private fun timeRangeText(window: TimeWindow): String {
    if (window.lasts24Hours && window.startMinuteOfDay == 0) return stringResource(R.string.schedule_all_day)
    val endsNextDay = window.wrapsOvernight || window.lasts24Hours
    return stringResource(
        if (endsNextDay) R.string.schedule_time_range_overnight else R.string.schedule_time_range,
        timeText(window.startMinuteOfDay),
        timeText(window.endMinuteOfDay),
    )
}

/** Three numbers per window: start, end, and the days as bits. */
internal val WindowsSaver = listSaver<List<TimeWindow>, Int>(
    save = { windows ->
        windows.flatMap { window ->
            listOf(window.startMinuteOfDay, window.endMinuteOfDay, window.daysOfWeek.sumOf { 1 shl it })
        }
    },
    restore = { saved ->
        saved.chunked(3) { (start, end, days) ->
            TimeWindow((1..7).filter { days and (1 shl it) != 0 }.toSet(), start, end)
        }
    },
)
