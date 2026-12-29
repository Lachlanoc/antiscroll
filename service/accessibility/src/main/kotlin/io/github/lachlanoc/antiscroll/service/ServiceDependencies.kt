package io.github.lachlanoc.antiscroll.service

import io.github.lachlanoc.antiscroll.model.RuleEngine
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import io.github.lachlanoc.antiscroll.model.StatsRepository

/** What [AntiScrollAccessibilityService] needs from the app. Implemented by `AppContainer`. */
interface ServiceDependencies {
    val settingsRepository: SettingsRepository
    val statsRepository: StatsRepository
    val ruleEngine: RuleEngine
}

/**
 * Implemented by the `Application`. Android creates the service itself, so it looks its
 * dependencies up through `application` instead of receiving them in a constructor.
 */
interface ServiceDependenciesProvider {
    val serviceDependencies: ServiceDependencies
}
