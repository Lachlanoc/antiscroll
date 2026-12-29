package io.github.lachlanoc.antiscroll.model

import kotlinx.serialization.Serializable

@Serializable
enum class TargetApp(val packageNames: Set<String>, val displayName: String) {
    INSTAGRAM(setOf("com.instagram.android"), "Instagram"),
    YOUTUBE(setOf("com.google.android.youtube"), "YouTube"),
    FACEBOOK(setOf("com.facebook.katana"), "Facebook"),
    X_TWITTER(setOf("com.twitter.android"), "X (Twitter)"),
    TIKTOK(setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), "TikTok"),
    LINKEDIN(setOf("com.linkedin.android"), "LinkedIn");

    companion object {
        fun fromPackage(pkg: String): TargetApp? = entries.firstOrNull { pkg in it.packageNames }
    }
}

@Serializable
enum class SurfaceType {
    REELS,
    EXPLORE,
    SHORTS,
    FOR_YOU,
    VIDEO,
    HOME_FEED,
    FULL_APP,
}
