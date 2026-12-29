package io.github.lachlanoc.antiscroll

import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Finds permissions that would break AntiScroll's privacy promises (SPEC section 1). */
object ManifestPrivacyGuard {
    /** Everything the app may request. AndroidX adds this one; it is private to AntiScroll. */
    private val ALLOWED_REQUESTS = setOf(
        "io.github.lachlanoc.antiscroll.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
    )

    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"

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
     * Returns every requested permission that is not explicitly allowed, plus any forbidden
     * permission found in any attribute. The second check matters for BIND_DEVICE_ADMIN, which is
     * never requested: it appears as `android:permission` on a receiver.
     */
    fun findViolations(manifest: InputStream): Set<String> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nodes = factory.newDocumentBuilder().parse(manifest).getElementsByTagName("*")
        val elements = (0 until nodes.length).map { nodes.item(it) as Element }

        val requested = elements
            .filter { it.tagName.startsWith("uses-permission") } // also matches uses-permission-sdk-23
            .map { it.getAttributeNS(ANDROID_NAMESPACE, "name").trim() }
        val mentioned = elements
            .map { it.attributes }
            .flatMap { attributes -> (0 until attributes.length).map { attributes.item(it).nodeValue.trim() } }

        return (requested - ALLOWED_REQUESTS).toSet() + mentioned.filter { it in FORBIDDEN_PERMISSIONS }
    }

    /** What `<queries>` makes visible: package names, or the tag of any broader kind of query. */
    fun findQueries(manifest: InputStream): Set<String> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val queries = factory.newDocumentBuilder().parse(manifest).getElementsByTagName("queries")
        return (0 until queries.length)
            .flatMap { index -> queries.item(index).childNodes.let { nodes -> (0 until nodes.length).map(nodes::item) } }
            .filterIsInstance<Element>()
            .map { if (it.tagName == "package") it.getAttributeNS(ANDROID_NAMESPACE, "name") else "<${it.tagName}>" }
            .toSet()
    }
}
