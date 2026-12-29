package io.github.lachlanoc.antiscroll

import android.app.Application
import io.github.lachlanoc.antiscroll.service.ServiceDependencies
import io.github.lachlanoc.antiscroll.service.ServiceDependenciesProvider

class AntiScrollApplication : Application(), ServiceDependenciesProvider {
    val container: AppContainer by lazy { AppContainer(this) }

    override val serviceDependencies: ServiceDependencies get() = container
}
