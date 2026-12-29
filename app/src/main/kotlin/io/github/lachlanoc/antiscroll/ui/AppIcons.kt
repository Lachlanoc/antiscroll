package io.github.lachlanoc.antiscroll.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ICON_SIZE = 40.dp

/** The icons of the supported apps that are installed. Null until loaded. */
val LocalAppIcons = compositionLocalOf<Map<TargetApp, ImageBitmap>?> { null }

/** Only the packages listed under `<queries>` in the manifest are visible to this. */
private fun loadAppIcons(context: Context, sizePx: Int): Map<TargetApp, ImageBitmap> = buildMap {
    for (app in TargetApp.entries) {
        val icon = app.packageNames.firstNotNullOfOrNull { name ->
            try {
                context.packageManager.getApplicationIcon(name)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        if (icon != null) put(app, icon.toBitmap(sizePx, sizePx).asImageBitmap())
    }
}

/** Loaded again on every return to the app, in case one was installed or removed meanwhile. */
@Composable
fun rememberAppIcons(): State<Map<TargetApp, ImageBitmap>?> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sizePx = with(LocalDensity.current) { ICON_SIZE.roundToPx() }
    return produceState(null, context, lifecycle, sizePx) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = withContext(Dispatchers.IO) { loadAppIcons(context, sizePx) }
        }
    }
}

/** The app's own icon, or its initial if it is not installed. Decorative: always show the name too. */
@Composable
fun AppIcon(app: TargetApp, modifier: Modifier = Modifier, size: Dp = ICON_SIZE) {
    val icon = LocalAppIcons.current?.get(app)
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier
                .size(size)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(size * 0.3f))
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            // Sized to the box, not to the phone's text size.
            val fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(
                app.displayName.take(1),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = fontSize, lineHeight = fontSize),
            )
        }
    }
}
