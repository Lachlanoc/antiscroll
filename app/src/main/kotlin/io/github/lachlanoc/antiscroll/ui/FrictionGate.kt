package io.github.lachlanoc.antiscroll.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** Full-screen Strict Mode friction (SPEC section 7). Leaving the app starts it over. */
@Composable
fun FrictionGate(
    config: StrictModeConfig,
    phrase: String,
    reason: GateReason = GateReason.STRICT_MODE,
    onPassed: () -> Unit,
    onCancel: () -> Unit,
) {
    val total = if (config.frictionMode.hasCountdown) config.countdownSeconds.coerceIn(COUNTDOWN_RANGE) else 0
    var remaining by remember { mutableIntStateOf(total) }
    var typed by remember { mutableStateOf("") }
    val counting = remaining > 0

    // Tied to the lifecycle directly: Compose stops recomposing in the background, so an effect
    // keyed on a "resumed" state would not be cancelled and the timer would keep running.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (remaining > 0) {
                    delay(1_000)
                    remaining--
                }
                awaitCancellation()
            } finally {
                remaining = total
                typed = ""
            }
        }
    }

    val view = LocalView.current
    DisposableEffect(view, counting) {
        view.keepScreenOn = counting
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(onBack = onCancel)

    Surface(Modifier.fillMaxSize().testTag("friction_gate")) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).widthIn(max = 480.dp).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    stringResource(R.string.gate_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    stringResource(
                        when (reason) {
                            GateReason.STRICT_MODE -> R.string.gate_body
                            GateReason.REPEATED_PAUSE -> R.string.gate_body_repeated_pause
                        },
                    ),
                    textAlign = TextAlign.Center,
                )

                if (counting) {
                    Countdown(remaining, total)
                    SupportingText(stringResource(R.string.gate_countdown_hint))
                } else if (config.frictionMode.hasPhrase) {
                    PhraseInput(phrase, typed, onTyped = { typed = it })
                }

                val passed = !counting && (!config.frictionMode.hasPhrase || phraseMatches(phrase, typed))
                Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.gate_cancel))
                }
                TextButton(onClick = onPassed, enabled = passed, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.gate_confirm))
                }
            }
        }
    }
}

@Composable
private fun Countdown(remaining: Int, total: Int) {
    val description = stringResource(R.string.gate_countdown_description, remaining)
    Box(
        Modifier.size(160.dp).clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(progress = { remaining / total.toFloat() }, modifier = Modifier.fillMaxSize())
        Text(remaining.toString(), style = MaterialTheme.typography.displayMedium)
    }
}

@Composable
private fun PhraseInput(phrase: String, typed: String, onTyped: (String) -> Unit) {
    var pasteBlocked by remember { mutableStateOf(false) }
    val context = LocalContext.current

    SupportingText(stringResource(R.string.gate_phrase_hint))
    Text(phrase, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    // The empty clipboard covers the text menu, keyboard shortcuts and accessibility actions.
    CompositionLocalProvider(LocalClipboard provides remember(context) { EmptyClipboard(context) }) {
        OutlinedTextField(
            value = typed,
            onValueChange = { new ->
                pasteBlocked = looksLikePaste(typed, new)
                if (!pasteBlocked) onTyped(new.replace("\n", ""))
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.gate_phrase_label)) },
            supportingText = if (pasteBlocked) {
                { Text(stringResource(R.string.gate_paste_blocked)) }
            } else {
                null
            },
            isError = pasteBlocked,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                autoCorrectEnabled = false,
            ),
            maxLines = 4,
        )
    }
}

private class EmptyClipboard(context: Context) : Clipboard {
    override val nativeClipboard: ClipboardManager = context.getSystemService(ClipboardManager::class.java)
    override suspend fun getClipEntry(): ClipEntry? = null
    override suspend fun setClipEntry(clipEntry: ClipEntry?) = Unit
}
