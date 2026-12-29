package io.github.lachlanoc.antiscroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.PauseState
import kotlinx.coroutines.delay

private const val SECOND_MILLIS = 1_000L
private const val MINUTE_MILLIS = 60_000L
private val RING_SIZE = 96.dp
private val RING_GAP = 16.dp

/** The current time: every second while something is paused, and otherwise as each minute begins. */
@Composable
fun rememberNowMillis(pauseState: PauseState, currentTimeMillis: () -> Long): Long {
    var nowMillis by remember(pauseState) { mutableLongStateOf(currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, pauseState) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                nowMillis = currentTimeMillis()
                val isCounting = pauseState.nextExpiryAfter(nowMillis) != null
                delay(if (isCounting) SECOND_MILLIS else MINUTE_MILLIS - nowMillis % MINUTE_MILLIS)
            }
        }
    }
    return nowMillis
}

fun formatRemaining(remainingMillis: Long): String {
    val totalSeconds = ((remainingMillis + 999L) / SECOND_MILLIS).coerceAtLeast(1L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * How long a pause with [remainingMillis] left probably was, for drawing how much of it is over.
 * Only its end is stored, so this is the shortest preset that fits.
 */
fun likelyPauseMillis(remainingMillis: Long, presets: List<Int>): Long =
    presets.map { it * MINUTE_MILLIS }.filter { it >= remainingMillis }.minOrNull()
        ?: remainingMillis.coerceAtLeast(1L)

/** One button per preset, as one connected bar, or stacked if large text would not fit side by side. */
@Composable
fun PauseButtons(
    presets: List<Int>,
    containerColor: Color,
    onPause: (Int) -> Unit,
    modifier: Modifier = Modifier,
    describe: @Composable (duration: String) -> String,
) {
    val outer = 18.dp
    val inner = 6.dp

    @Composable
    fun PauseButton(minutes: Int, shape: RoundedCornerShape, modifier: Modifier) {
        val duration = stringResource(R.string.pause_minutes_label, minutes)
        val description = describe(duration)
        Surface(
            onClick = { onPause(minutes) },
            modifier = modifier.semantics { role = Role.Button; contentDescription = description },
            shape = shape,
            color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(Modifier.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 8.dp), Alignment.Center) {
                Text(duration, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }

    if (isLargeText()) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            presets.forEachIndexed { index, minutes ->
                val top = if (index == 0) outer else inner
                val bottom = if (index == presets.lastIndex) outer else inner
                PauseButton(minutes, RoundedCornerShape(top, top, bottom, bottom), Modifier.fillMaxWidth())
            }
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            presets.forEachIndexed { index, minutes ->
                val start = if (index == 0) outer else inner
                val end = if (index == presets.lastIndex) outer else inner
                PauseButton(minutes, RoundedCornerShape(start, end, end, start), Modifier.weight(1f))
            }
        }
    }
}

/** What an active pause looks like, on Home and on an app's page. */
@Composable
fun ActivePause(
    title: String,
    untilMillis: Long,
    nowMillis: Long,
    presets: List<Int>,
    resumeLabel: String,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remaining = untilMillis - nowMillis
    val total = rememberSaveable(untilMillis) { likelyPauseMillis(remaining, presets) }
    val ring = @Composable {
        CountdownRing(
            progress = remaining / total.toFloat(),
            label = formatRemaining(remaining),
            description = stringResource(R.string.pause_time_left, formatRemaining(remaining)),
        )
    }
    val details = @Composable {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Headline(title)
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) { Text(resumeLabel) }
        }
    }
    // Beside the ring if the longest word fits there. A pane can be narrower than a small phone.
    val minDetailsWidth = 135.dp * LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxWidth().padding(20.dp)) {
        if (maxWidth >= RING_SIZE + RING_GAP + minDetailsWidth) {
            Row(Modifier, Arrangement.spacedBy(RING_GAP), Alignment.CenterVertically) { ring(); details() }
        } else {
            Column(Modifier, Arrangement.spacedBy(RING_GAP)) { ring(); details() }
        }
    }
}

/** Amber, like everything that is paused or waiting. The friction gate uses it too. */
@Composable
fun CountdownRing(
    progress: Float,
    label: String,
    description: String,
    size: Dp = RING_SIZE,
    textStyle: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    Box(
        Modifier.size(size).clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.tertiary,
            strokeWidth = size * 0.08f,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
        LimitedFontScale(1.1f) {
            Text(label, style = textStyle.copy(fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
fun PausePresetsDialog(initial: List<Int>, onSave: (List<Int>) -> Unit, onDismiss: () -> Unit) {
    var presets by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pause_edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                presets.forEachIndexed { index, minutes ->
                    SettingSlider(
                        title = stringResource(R.string.pause_option_label, index + 1),
                        value = minutes,
                        range = PauseConfig.MIN_MINUTES..PauseConfig.MAX_MINUTES,
                        resetKey = Unit,
                        valueLabel = { stringResource(R.string.pause_minutes_label, it) },
                        onCommit = { new -> presets = presets.toMutableList().also { it[index] = new } },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onSave(presets) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
