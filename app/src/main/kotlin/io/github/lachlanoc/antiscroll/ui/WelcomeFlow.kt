package io.github.lachlanoc.antiscroll.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

private enum class WelcomeStep { INTRO, APPS, SERVICE, BATTERY }

/** True for someone who has not set up anything yet. Nothing about it is stored. */
fun needsWelcome(settings: AntiScrollSettings, status: DeviceStatus): Boolean =
    !status.serviceRunning && settings.appConfigs.values.none { it.enabled }

/** Shown before the app itself on first use. Every step can be skipped and found again in Settings. */
@Composable
fun WelcomeFlow(
    settings: AntiScrollSettings,
    status: DeviceStatus,
    onSetEnabled: (TargetApp, Boolean) -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(WelcomeStep.INTRO) }
    fun next() = WelcomeStep.entries.getOrNull(step.ordinal + 1)?.let { step = it } ?: onDone()

    BackHandler(enabled = step != WelcomeStep.INTRO) { step = WelcomeStep.entries[step.ordinal - 1] }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().testTag("welcome"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).widthIn(max = 560.dp),
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (fadeIn() + slideInHorizontally { direction * it / 8 }) togetherWith fadeOut()
            },
            label = "welcome step",
        ) { shown ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (shown) {
                    WelcomeStep.INTRO -> Intro()
                    WelcomeStep.APPS -> ChooseApps(settings, onSetEnabled)
                    WelcomeStep.SERVICE -> {
                        StepHeadline(R.string.setup_service_title, done = status.serviceRunning)
                        ServiceInstructions(status)
                    }
                    WelcomeStep.BATTERY -> {
                        StepHeadline(R.string.setup_battery_title, done = status.batteryUnrestricted)
                        SupportingText(stringResource(R.string.setup_battery_body))
                    }
                }
            }
        }

        StepDots(step.ordinal, WelcomeStep.entries.size)
        val isLast = step == WelcomeStep.entries.last()
        val forward = stringResource(if (isLast) R.string.welcome_finish else R.string.welcome_continue)
        when {
            step == WelcomeStep.INTRO ->
                WelcomeButtons(stringResource(R.string.welcome_start), ::next, stringResource(R.string.welcome_skip), onDone)
            step == WelcomeStep.SERVICE && !status.serviceRunning -> WelcomeButtons(
                stringResource(R.string.setup_open_accessibility),
                { openAccessibilitySettings(context) },
                stringResource(R.string.welcome_later),
                ::next,
            )
            step == WelcomeStep.BATTERY && !status.batteryUnrestricted -> WelcomeButtons(
                stringResource(R.string.setup_open_app_info),
                { openAppInfo(context) },
                stringResource(R.string.welcome_later),
                ::next,
            )
            else -> WelcomeButtons(forward, ::next)
        }
    }
}

@Composable
private fun Intro() {
    // A phone on its side has no room to spare for it.
    if (!rememberWindowLayout().isShort) {
        Box(
            Modifier
                .padding(bottom = 8.dp)
                .size(88.dp)
                .clip(MaterialTheme.shapes.large)
                .background(colorResource(R.color.launcher_background)),
            contentAlignment = Alignment.Center,
        ) {
            // Launchers show only the middle two thirds of an icon's layers.
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(132.dp))
        }
    }
    Headline(stringResource(R.string.welcome_title))
    Text(stringResource(R.string.welcome_body))
    RowGroup {
        listOf(R.string.welcome_offline, R.string.welcome_scope, R.string.welcome_free).forEach {
            Text(
                stringResource(it),
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ChooseApps(settings: AntiScrollSettings, onSetEnabled: (TargetApp, Boolean) -> Unit) {
    Headline(stringResource(R.string.welcome_apps_title))
    SupportingText(stringResource(R.string.welcome_apps_body))
    val installed = LocalAppIcons.current
    RowGroup {
        // Installed apps first. The rest stay, for whoever installs one later.
        TargetApp.entries.sortedBy { installed != null && it !in installed }.forEach { app ->
            val config = settings.configFor(app)
            GroupSwitchRow(
                title = app.displayName,
                supporting = if (SurfaceType.FULL_APP in config.blockedSurfaces) {
                    stringResource(R.string.welcome_blocks_all)
                } else {
                    val surfaces = app.surfaces.filter { it in config.blockedSurfaces }
                    stringResource(R.string.welcome_blocks, surfaces.map { stringResource(it.label) }.joinToString())
                },
                checked = config.enabled,
                onCheckedChange = { onSetEnabled(app, it) },
                icon = { AppIcon(app) },
            )
        }
    }
}

@Composable
private fun StepHeadline(title: Int, done: Boolean) {
    Headline(stringResource(title))
    if (done) DoneLabel()
}

@Composable
private fun StepDots(current: Int, count: Int) {
    val description = stringResource(R.string.welcome_progress, current + 1, count)
    Row(
        Modifier.padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(count) { index ->
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier.size(8.dp).background(if (index == current) colors.primary else colors.outlineVariant, CircleShape),
            )
        }
    }
}

/** Always in view below the scrolling text. The main choice is at the end, or on top if stacked. */
@Composable
private fun WelcomeButtons(main: String, onMain: () -> Unit, other: String? = null, onOther: () -> Unit = {}) {
    val container = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
    val mainButton = @Composable { modifier: Modifier ->
        Button(onClick = onMain, modifier = modifier.heightIn(min = 56.dp)) { Text(main) }
    }
    val otherButton = @Composable { modifier: Modifier ->
        if (other != null) TextButton(onClick = onOther, modifier = modifier.heightIn(min = 56.dp)) { Text(other) }
    }
    if (isLargeText()) {
        Column(container) {
            mainButton(Modifier.fillMaxWidth())
            otherButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(container, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            otherButton(Modifier)
            mainButton(Modifier.weight(1f))
        }
    }
}
