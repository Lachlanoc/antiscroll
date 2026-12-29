package io.github.lachlanoc.antiscroll

import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Finds permissions that would break AntiScroll's privacy promises (SPEC section 1). */
object ManifestPrivacyGuard {
    val FORBIDDEN_PERMISSIONS = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.PACKAGE_USAGE_STATS",
        "android.permission.BIND_DEVICE_ADMIN",
        "android.permission.READ_CONTACTS",
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
    )

    /**
     * Checks every attribute of every element, not just `uses-permission`. BIND_DEVICE_ADMIN,
     * for one, is never requested: it appears as `android:permission` on a receiver.
     */
    fun findForbidden(manifest: InputStream): Set<String> {
        val elements = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
            .getElementsByTagName("*")
        return (0 until elements.length)
            .map { (elements.item(it) as Element).attributes }
            .flatMap { attributes -> (0 until attributes.length).map { attributes.item(it).nodeValue.trim() } }
            .filterTo(mutableSetOf()) { it in FORBIDDEN_PERMISSIONS }
    }
}
