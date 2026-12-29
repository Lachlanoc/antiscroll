package io.github.lachlanoc.antiscroll.ui

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.model.defaultAppConfigs
import org.junit.Test

class SettingsChangesTest {
    private val work = ScheduleProfile("work", "Work", windows = listOf(TimeWindow(setOf(1, 2), 540, 1020)))
    private val night = ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(7), 1320, 420)))

    @Test
    fun `every default surface is offered in the UI`() {
        defaultAppConfigs().forEach { (app, config) ->
            assertThat(app.surfaces).containsAtLeastElementsIn(config.blockedSurfaces)
        }
    }

    @Test
    fun `deleting a schedule moves only its apps to Always On`() {
        val settings = AntiScrollSettings()
            .withSchedule(work)
            .withSchedule(night)
            .withApp(TargetApp.INSTAGRAM) { it.copy(scheduleId = "work") }
            .withApp(TargetApp.TIKTOK) { it.copy(scheduleId = "night") }

        val result = settings.withoutSchedule("work")

        assertThat(result.schedules).containsExactly(ScheduleProfile.ALWAYS_ON, night).inOrder()
        assertThat(result.configFor(TargetApp.INSTAGRAM).scheduleId).isEqualTo(ScheduleProfile.ALWAYS_ON_ID)
        assertThat(result.configFor(TargetApp.TIKTOK).scheduleId).isEqualTo("night")
    }

    @Test
    fun `Always On can be neither deleted nor replaced`() {
        val settings = AntiScrollSettings()
        assertThat(settings.withoutSchedule(ScheduleProfile.ALWAYS_ON_ID)).isEqualTo(settings)
        assertThat(settings.withSchedule(night.copy(id = ScheduleProfile.ALWAYS_ON_ID))).isEqualTo(settings)
    }

    @Test
    fun `saving an existing schedule replaces it in place`() {
        val settings = AntiScrollSettings().withSchedule(work).withSchedule(night)
        val renamed = work.copy(name = "Office")
        assertThat(settings.withSchedule(renamed).schedules)
            .containsExactly(ScheduleProfile.ALWAYS_ON, renamed, night).inOrder()
    }

    @Test
    fun `an app missing from stored settings gets its defaults`() {
        val settings = AntiScrollSettings(appConfigs = emptyMap())
        val changed = settings.withApp(TargetApp.YOUTUBE) { it.copy(enabled = true) }
        assertThat(changed.configFor(TargetApp.YOUTUBE))
            .isEqualTo(defaultAppConfigs().getValue(TargetApp.YOUTUBE).copy(enabled = true))
    }

    @Test
    fun `schedule validation`() {
        val existing = listOf(ScheduleProfile.ALWAYS_ON, work)
        fun window(days: Set<Int>, start: Int, end: Int) = night.copy(windows = listOf(TimeWindow(days, start, end)))

        assertThat(validateSchedule(night, existing)).isNull()
        assertThat(validateSchedule(work, existing)).isNull()
        assertThat(validateSchedule(night.copy(name = " "), existing)).isEqualTo(ScheduleError.NAME_BLANK)
        assertThat(validateSchedule(night.copy(name = "work "), existing)).isEqualTo(ScheduleError.NAME_TAKEN)
        assertThat(validateSchedule(night.copy(name = "always on"), existing)).isEqualTo(ScheduleError.NAME_TAKEN)
        assertThat(validateSchedule(window(emptySet(), 0, 60), existing)).isEqualTo(ScheduleError.NO_DAYS)
        assertThat(validateSchedule(window(setOf(1), 0, 0), existing)).isNull() // a full 24 hours
    }

    @Test
    fun `edited windows survive being saved and restored`() {
        val windows = work.windows + night.windows + TimeWindow(emptySet(), 0, 1439)
        val saved = with(WindowsSaver) { androidx.compose.runtime.saveable.SaverScope { true }.save(windows) }
        assertThat(WindowsSaver.restore(saved!!)).isEqualTo(windows)
    }

    @Test
    fun `deleting a schedule moves its surfaces to Always On, not to the app's schedule`() {
        val mornings = ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow(setOf(1), 420, 540)))
        val work = ScheduleProfile("work", "Work", windows = listOf(TimeWindow(setOf(1), 540, 1020)))
        val settings = AntiScrollSettings().withSchedule(mornings).withSchedule(work).withApp(TargetApp.LINKEDIN) {
            it.copy(scheduleId = "work", blockedSurfaces = setOf(SurfaceType.VIDEO, SurfaceType.HOME_FEED))
                .withSurfaceSchedule(SurfaceType.HOME_FEED, "mornings")
        }
        assertThat(settings.appsUsing(mornings)).containsExactly(TargetApp.LINKEDIN)
        assertThat(settings.appsUsing(work)).containsExactly(TargetApp.LINKEDIN)

        val deleted = settings.withoutSchedule("mornings")
        val config = deleted.configFor(TargetApp.LINKEDIN)
        assertThat(deleted.scheduleFor(config, SurfaceType.HOME_FEED)).isEqualTo(ScheduleProfile.ALWAYS_ON)
        assertThat(deleted.scheduleFor(config, SurfaceType.VIDEO)).isEqualTo(work)
    }
}
