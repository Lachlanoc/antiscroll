package io.github.lachlanoc.antiscroll.model

/**
 * First-run configuration (SPEC section 3). Every app starts disabled, so the service watches
 * nothing until the user opts in; enabling an app turns on its recommended surfaces.
 */
fun defaultAppConfigs(): Map<TargetApp, AppRuleConfig> =
    TargetApp.entries.associateWith { app ->
        AppRuleConfig(
            app = app,
            blockedSurfaces = when (app) {
                TargetApp.INSTAGRAM -> setOf(SurfaceType.REELS, SurfaceType.EXPLORE)
                TargetApp.YOUTUBE -> setOf(SurfaceType.SHORTS)
                TargetApp.FACEBOOK -> setOf(SurfaceType.REELS)
                TargetApp.X_TWITTER -> setOf(SurfaceType.FOR_YOU)
                TargetApp.TIKTOK -> setOf(SurfaceType.FULL_APP)
                TargetApp.LINKEDIN -> setOf(SurfaceType.VIDEO)
            },
            // Opt-in for TikTok, and not supported by the other apps (SPEC section 4.3).
            allowSingleItemFromDmOrLink = app == TargetApp.INSTAGRAM || app == TargetApp.YOUTUBE,
        )
    }
