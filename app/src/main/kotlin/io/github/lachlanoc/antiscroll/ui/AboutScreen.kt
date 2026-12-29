package io.github.lachlanoc.antiscroll.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.R
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAPS_TO_SHOW_DEBUG = 7

@Composable
fun AboutScreen(
    debugDumpEnabled: Boolean,
    debugSnapshots: DebugSnapshotSource,
    onChangeDebugDump: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    var versionTaps by rememberSaveable { mutableIntStateOf(0) }

    ScreenColumn {
        SectionCard(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_lock), contentDescription = null)
                CardTitle(stringResource(R.string.trust_title))
            }
            Text(stringResource(R.string.trust_body))
            Text(stringResource(R.string.trust_screen))
            Text(stringResource(R.string.trust_other_apps))
            Text(stringResource(R.string.trust_icons))
        }
        SectionCard {
            CardTitle(stringResource(R.string.license_title))
            SupportingText(stringResource(R.string.license_body))
            SupportingText(stringResource(R.string.license_font))
            // Tapping the version repeatedly shows the debug tools in debug builds, like Android's Build number.
            val versionRowModifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .let { base ->
                    if (debugSnapshots.isAvailable) {
                        base.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            versionTaps++
                        }
                    } else {
                        base
                    }
                }
            Row(versionRowModifier, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.version_label), Modifier.weight(1f))
                Text(version)
            }
        }
        if (debugSnapshots.isAvailable && (debugDumpEnabled || versionTaps >= TAPS_TO_SHOW_DEBUG)) {
            DebugCard(debugDumpEnabled, debugSnapshots, onChangeDebugDump)
        }
    }
}

@Composable
private fun DebugCard(enabled: Boolean, snapshots: DebugSnapshotSource, onChangeEnabled: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val json by snapshots.redactedJson.collectAsStateWithLifecycle()
    val isCapturing by snapshots.isCapturing.collectAsStateWithLifecycle()
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = snapshots.redactedJson.value
        if (uri != null) {
            scope.launch {
                val saved = content != null && writeText(context, uri, content)
                if (saved) snapshots.discard()
                val message = if (saved) R.string.debug_saved else R.string.debug_save_failed
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    SectionCard {
        CardTitle(stringResource(R.string.debug_title))
        SwitchRow(
            title = stringResource(R.string.debug_toggle),
            supporting = stringResource(R.string.debug_toggle_body),
            checked = enabled,
            onCheckedChange = {
                if (!it) snapshots.discard()
                onChangeEnabled(it)
            },
        )
        when {
            !enabled -> Unit
            !snapshots.isAvailable -> SupportingText(stringResource(R.string.debug_unavailable))
            json == null && isCapturing -> {
                Text(stringResource(R.string.debug_waiting))
                SupportingText(stringResource(R.string.debug_waiting_body))
                OutlinedButton(onClick = snapshots::discard) { Text(stringResource(R.string.cancel)) }
            }
            json == null -> {
                SupportingText(stringResource(R.string.debug_capture_body))
                Button(onClick = snapshots::requestCapture) { Text(stringResource(R.string.debug_capture)) }
            }
            else -> {
                SupportingText(stringResource(R.string.debug_ready))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { saver.launch("antiscroll-screen.json") }) {
                        Text(stringResource(R.string.debug_save))
                    }
                    TextButton(onClick = snapshots::discard) { Text(stringResource(R.string.debug_discard)) }
                }
            }
        }
    }
}

private suspend fun writeText(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException()
        stream.use { it.write(text.toByteArray()) }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
