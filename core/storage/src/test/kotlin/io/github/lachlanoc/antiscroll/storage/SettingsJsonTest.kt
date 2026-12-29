package io.github.lachlanoc.antiscroll.storage

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.model.defaultAppConfigs
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsJsonTest {
    @Test
    fun `an empty object gives the defaults`() {
        assertThat(SettingsJson.decode("{}")).isEqualTo(AntiScrollSettings())
    }

    @Test
    fun `text that is not a JSON object is rejected`() {
        for (text in listOf("", "{\"antiScroll\":", "[]", "null", "\u0000\u0001")) {
            assertThrows(text, SerializationException::class.java) { SettingsJson.decode(text) }
        }
    }

    @Test
    fun `unknown enum values are dropped without losing the settings around them`() {
        val settings = SettingsJson.decode(
            """
            {
              "futureSetting": {"a": 1},
              "appConfigs": {
                "INSTAGRAM": {
                  "app": "INSTAGRAM", "enabled": true, "blockedSurfaces": ["REELS", "FUTURE_SURFACE"],
                  "scheduleId": "work", "futureFlag": true,
                  "surfaceScheduleIds": {"REELS": "always_on", "FUTURE_SURFACE": "work"}
                },
                "FUTURE_APP": {"app": "FUTURE_APP", "enabled": true}
              },
              "strictMode": {"enabled": true, "frictionMode": "FUTURE_MODE", "countdownSeconds": 90}
            }
            """,
        )

        val instagram = settings.appConfigs.getValue(TargetApp.INSTAGRAM)
        assertThat(instagram.enabled).isTrue()
        assertThat(instagram.blockedSurfaces).containsExactly(SurfaceType.REELS)
        assertThat(instagram.scheduleId).isEqualTo("work")
        assertThat(instagram.surfaceScheduleIds).containsExactly(SurfaceType.REELS, "always_on")
        assertThat(settings.strictMode.enabled).isTrue()
        assertThat(settings.strictMode.frictionMode).isEqualTo(FrictionMode.COUNTDOWN_ONLY)
        assertThat(settings.strictMode.countdownSeconds).isEqualTo(90)
    }

    @Test
    fun `apps missing from the file get their default config`() {
        val settings = SettingsJson.decode("""{"appConfigs": {"TIKTOK": {"app": "TIKTOK", "enabled": true}}}""")

        assertThat(settings.appConfigs.keys).containsExactlyElementsIn(TargetApp.entries)
        assertThat(settings.appConfigs.getValue(TargetApp.TIKTOK).enabled).isTrue()
        assertThat(settings.appConfigs - TargetApp.TIKTOK).isEqualTo(defaultAppConfigs() - TargetApp.TIKTOK)
    }

    @Test
    fun `values of the wrong type fall back to their default`() {
        val settings = SettingsJson.decode(
            """
            {
              "antiScroll": {"scrollBurstThreshold": "many", "rollingWindowSeconds": 99999999999,
                             "pauseCountdownSeconds": 25, "customMessage": null},
              "strictMode": [],
              "debugDumpEnabled": true
            }
            """,
        )

        assertThat(settings).isEqualTo(
            AntiScrollSettings(antiScroll = AntiScrollConfig(pauseCountdownSeconds = 25), debugDumpEnabled = true),
        )
    }

    @Test
    fun `a schedule with an unreadable window is dropped so its apps fall back to Always On`() {
        val settings = SettingsJson.decode(
            """
            {
              "appConfigs": {"YOUTUBE": {"app": "YOUTUBE", "enabled": true, "scheduleId": "broken"}},
              "schedules": [
                {"id": "broken", "name": "Broken", "windows": [{"from": "09:00", "to": "17:00"}]},
                {"id": "wrong", "name": "Wrong", "windows": "none"},
                {"id": "bed", "name": "Bedtime",
                 "windows": [{"daysOfWeek": [7], "startMinuteOfDay": 1320, "endMinuteOfDay": 420, "new": 1}]}
              ]
            }
            """,
        )

        assertThat(settings.schedules).containsExactly(
            ScheduleProfile.ALWAYS_ON,
            ScheduleProfile("bed", "Bedtime", windows = listOf(TimeWindow(setOf(7), 1320, 420))),
        ).inOrder()
        assertThat(settings.scheduleFor(settings.appConfigs.getValue(TargetApp.YOUTUBE)))
            .isEqualTo(ScheduleProfile.ALWAYS_ON)
    }

    @Test
    fun `normalizing restores one unmodified Always On schedule and unique IDs`() {
        val work = ScheduleProfile("work", "Work")
        val settings = AntiScrollSettings(
            schedules = listOf(
                work.copy(isBuiltInAlwaysOn = true),
                ScheduleProfile.ALWAYS_ON.copy(name = "Never", isBuiltInAlwaysOn = false),
                work.copy(name = "Duplicate"),
            ),
        )

        assertThat(settings.normalized().schedules).containsExactly(ScheduleProfile.ALWAYS_ON, work).inOrder()
    }
}
