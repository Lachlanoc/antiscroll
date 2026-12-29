package io.github.lachlanoc.antiscroll

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.lachlanoc.antiscroll.ui.AntiScrollApp
import io.github.lachlanoc.antiscroll.ui.AntiScrollTheme
import io.github.lachlanoc.antiscroll.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val container get() = (application as AntiScrollApplication).container

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer { MainViewModel(container.settingsRepository, container.statsRepository) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system bars need light icons even when the phone is not.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            AntiScrollTheme { AntiScrollApp(viewModel, container.debugSnapshotSource) }
        }
    }
}
