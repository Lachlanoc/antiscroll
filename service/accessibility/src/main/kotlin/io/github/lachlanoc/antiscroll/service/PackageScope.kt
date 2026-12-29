package io.github.lachlanoc.antiscroll.service

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

/**
 * The value for `AccessibilityServiceInfo.packageNames`. Never empty.
 *
 * Android treats an empty array exactly like `null`: the service receives events from every app
 * (see `wantsEventLocked` in AOSP's `AbstractAccessibilityServiceConnection`). When no app is
 * enabled we therefore scope the service to [ownPackageName], which is harmless to observe.
 */
internal fun scopedPackageNames(settings: AntiScrollSettings, ownPackageName: String): Array<String> =
    settings.activePackageNames().ifEmpty { setOf(ownPackageName) }.toTypedArray()
