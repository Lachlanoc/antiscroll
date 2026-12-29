package io.github.lachlanoc.antiscroll.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private const val MAX_NAME_LENGTH = 40
private val NEW_WINDOW = TimeWindow(setOf(1, 2, 3, 4, 5), 9 * 60, 17 * 60)

@Composable
fun SchedulesScreen(settings: AntiScrollSettings, onEdit: (String) -> Unit, onCreate: () -> Unit) {
    ScreenColumn {
        SupportingText(stringResource(R.string.schedules_intro))
        settings.schedules.forEach { schedule ->
            val apps = TargetApp.entries.filter { settings.scheduleFor(settings.configFor(it)).id == schedule.id }
            if (schedule.isBuiltInAlwaysOn) {
                SectionCard { ScheduleSummary(schedule, apps) }
            } else {
                Card(
                    onClick = { onEdit(schedule.id) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ScheduleSummary(schedule, apps)
                    }
                }
            }
        }
        Button(onClick = onCreate) { Text(stringResource(R.string.schedule_new)) }
    }
}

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

@Composable
private fun ScheduleSummary(schedule: ScheduleProfile, apps: List<TargetApp>) {
    CardTitle(schedule.name)
    scheduleTimes(schedule).forEach { SupportingText(it) }
    if (apps.isNotEmpty()) {
        Text(
            stringResource(R.string.schedule_used_by, apps.joinToString { it.displayName }),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Edits a copy, and closes itself once its save or delete has gone through (perhaps via the gate). */
@Composable
fun ScheduleEditorScreen(
    initial: ScheduleProfile?,
    schedules: List<ScheduleProfile>,
    lastAppliedId: String?,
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

    ScreenColumn {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_NAME_LENGTH) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.schedule_name)) },
            singleLine = true,
            isError = error == ScheduleError.NAME_BLANK || error == ScheduleError.NAME_TAKEN,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        windows.forEachIndexed { index, window ->
            WindowCard(
                number = index + 1,
                window = window,
                onChange = { changed -> windows = windows.mapIndexed { i, old -> if (i == index) changed else old } },
                onRemove = { windows = windows.filterIndexed { i, _ -> i != index } }.takeIf { windows.size > 1 },
            )
        }
        OutlinedButton(onClick = { windows = windows + NEW_WINDOW }) {
            Text(stringResource(R.string.schedule_add_window))
        }
        if (error != null) {
            Text(
                stringResource(
                    when (error) {
                        ScheduleError.NAME_BLANK -> R.string.schedule_error_name_blank
                        ScheduleError.NAME_TAKEN -> R.string.schedule_error_name_taken
                        ScheduleError.NO_DAYS -> R.string.schedule_error_no_days
                    },
                ),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = {
                showErrors = true
                if (validateSchedule(draft, schedules) == null) submittedId = onSave(draft)
            },
            modifier = Modifier.fillMaxWidth(),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowCard(number: Int, window: TimeWindow, onChange: (TimeWindow) -> Unit, onRemove: (() -> Unit)?) {
    var pickingStart by rememberSaveable { mutableStateOf(false) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }

    SectionCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle(stringResource(R.string.schedule_window_heading, number), Modifier.weight(1f))
            if (onRemove != null) {
                TextButton(onClick = onRemove) { Text(stringResource(R.string.schedule_remove_window)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (day in 1..7) {
                val selected = day in window.daysOfWeek
                FilterChip(
                    selected = selected,
                    onClick = {
                        onChange(
                            window.copy(daysOfWeek = if (selected) window.daysOfWeek - day else window.daysOfWeek + day),
                        )
                    },
                    label = { Text(dayName(day)) },
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pickingStart = true }) {
                Text(stringResource(R.string.schedule_start, timeText(window.startMinuteOfDay)))
            }
            OutlinedButton(onClick = { pickingEnd = true }) {
                Text(stringResource(R.string.schedule_end, timeText(window.endMinuteOfDay)))
            }
        }
        when {
            window.lasts24Hours -> SupportingText(stringResource(R.string.schedule_24_hours_hint))
            window.wrapsOvernight -> SupportingText(stringResource(R.string.schedule_overnight_hint))
            else -> SupportingText(stringResource(R.string.schedule_all_day_tip))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initialMinute: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initialMinute / 60,
        initialMinute = initialMinute % 60,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state) } },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * 60 + state.minute); onDismiss() }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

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
