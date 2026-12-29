package io.github.lachlanoc.antiscroll.model

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import org.junit.Test

class AntiScrollSettingsTest {
    private fun settingsWith(config: AppRuleConfig) = AntiScrollSettings(appConfigs = mapOf(config.app to config))

    @Test
    fun `defaults cover every app and watch nothing until opted in`() {
        val settings = AntiScrollSettings()

        assertThat(settings.appConfigs.keys).containsExactlyElementsIn(TargetApp.entries)
        assertThat(settings.appConfigs.values.all { it.blockedSurfaces.isNotEmpty() }).isTrue()
        assertThat(settings.activePackageNames()).isEmpty()
    }

    @Test
    fun `active packages need an enabled app with something to do`() {
        val base = AppRuleConfig(TargetApp.TIKTOK, enabled = true)

        assertThat(settingsWith(base).activePackageNames()).isEmpty()
        assertThat(settingsWith(base.copy(antiScrollEnabled = true)).activePackageNames())
            .containsExactly("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
        assertThat(settingsWith(base.copy(blockedSurfaces = setOf(SurfaceType.FULL_APP))).activePackageNames())
            .containsExactlyElementsIn(TargetApp.TIKTOK.packageNames)
    }

    @Test
    fun `one-video exception defaults to on only for Instagram and YouTube`() {
        val allowed = AntiScrollSettings().appConfigs.values.filter { it.allowSingleItemFromDmOrLink }.map { it.app }

        assertThat(allowed).containsExactly(TargetApp.INSTAGRAM, TargetApp.YOUTUBE)
    }

    @Test
    fun `a missing schedule falls back to always on`() {
        val work = ScheduleProfile("work", "Work Hours", windows = listOf(TimeWindow(setOf(1), 540, 1020)))
        val config = AppRuleConfig(TargetApp.YOUTUBE, scheduleId = "work")

        assertThat(AntiScrollSettings(schedules = listOf(work)).scheduleFor(config)).isEqualTo(work)
        assertThat(AntiScrollSettings().scheduleFor(config)).isEqualTo(ScheduleProfile.ALWAYS_ON)
        assertThat(AntiScrollSettings(schedules = emptyList()).scheduleFor(config).isBuiltInAlwaysOn).isTrue()
    }

    @Test
    fun `a surface follows its own schedule, or else that of the app`() {
        val work = ScheduleProfile("work", "Work Hours", windows = listOf(TimeWindow(setOf(1), 540, 1020)))
        val mornings = ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow(setOf(1), 420, 540)))
        val config = AppRuleConfig(
            TargetApp.INSTAGRAM,
            scheduleId = "work",
            surfaceScheduleIds = mapOf(SurfaceType.HOME_FEED to "mornings", SurfaceType.EXPLORE to "deleted"),
        )
        val settings = AntiScrollSettings(schedules = listOf(ScheduleProfile.ALWAYS_ON, work, mornings))

        assertThat(settings.scheduleFor(config, SurfaceType.HOME_FEED)).isEqualTo(mornings)
        assertThat(settings.scheduleFor(config, SurfaceType.REELS)).isEqualTo(work)
        // Not that of the app: losing a schedule must never leave less blocked than before.
        assertThat(settings.scheduleFor(config, SurfaceType.EXPLORE)).isEqualTo(ScheduleProfile.ALWAYS_ON)
    }

    @Test
    fun `settings saved before surfaces had schedules still load`() {
        val saved = """{"app":"INSTAGRAM","enabled":true,"blockedSurfaces":["REELS"],"scheduleId":"work"}"""
        val config = Json.decodeFromString(AppRuleConfig.serializer(), saved)
        assertThat(config.surfaceScheduleIds).isEmpty()
    }

    @Test
    fun `settings survive a JSON round trip`() {
        val settings = AntiScrollSettings(
            appConfigs = mapOf(
                TargetApp.INSTAGRAM to AppRuleConfig(
                    TargetApp.INSTAGRAM,
                    surfaceScheduleIds = mapOf(SurfaceType.HOME_FEED to "mornings"),
                ),
            ),
            strictMode = StrictModeConfig(enabled = true, customPhrase = "breathe"),
        )

        val json = Json.encodeToString(AntiScrollSettings.serializer(), settings)

        assertThat(Json.decodeFromString(AntiScrollSettings.serializer(), json)).isEqualTo(settings)
    }

    @Test
    fun `packages map back to their app`() {
        assertThat(TargetApp.fromPackage("com.ss.android.ugc.trill")).isEqualTo(TargetApp.TIKTOK)
        assertThat(TargetApp.fromPackage("com.android.settings")).isNull()
    }
}
