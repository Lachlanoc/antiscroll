package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Stub: connects but ignores every event. It stays scoped to AntiScroll's own package by
 * `accessibility_service_config.xml`. In `feat/accessibility-service`, always set
 * `serviceInfo.packageNames` through [scopedPackageNames].
 */
class AntiScrollAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
