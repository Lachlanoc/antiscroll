package io.github.lachlanoc.antiscroll

import android.content.Context
import io.github.lachlanoc.antiscroll.model.RuleEngine
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.rules.DefaultRuleEngine
import io.github.lachlanoc.antiscroll.service.ServiceDependencies
import io.github.lachlanoc.antiscroll.storage.DataStoreSettingsRepository
import io.github.lachlanoc.antiscroll.storage.RoomStatsRepository

/** Manual dependency injection: one instance per process, shared by the UI and the service. */
class AppContainer(context: Context) : ServiceDependencies {
    private val appContext = context.applicationContext

    override val settingsRepository: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }
    override val statsRepository: StatsRepository by lazy { RoomStatsRepository(appContext) }
    override val ruleEngine: RuleEngine by lazy { DefaultRuleEngine() }

    val debugSnapshotSource: DebugSnapshotSource by lazy {
        if (BuildConfig.DEBUG) ServiceDebugSnapshotSource() else UnavailableDebugSnapshotSource
    }
}
