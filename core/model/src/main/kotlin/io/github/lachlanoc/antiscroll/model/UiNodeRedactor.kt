package io.github.lachlanoc.antiscroll.model

/**
 * Removes user content from a [UiNodeSnapshot]. Only redacted snapshots may ever be serialized
 * to a file. Mirrors the redaction in `scripts/dump-ui.sh`; keep the label lists in sync.
 */
object UiNodeRedactor {
    /** UI chrome labels needed for tab and surface detection. Anything else is redacted. */
    private val SAFE_UI_LABELS = setOf(
        "home", "reels", "reel", "explore", "search", "shorts", "short",
        "subscriptions", "you", "library", "for you", "following", "video",
        "watch", "jobs", "my network", "post", "notifications", "messaging",
        "messages", "inbox", "profile", "marketplace", "groups", "menu",
        "back", "navigate up", "close", "like", "comment", "share", "send",
        "subscribe", "follow", "create", "shop", "friends", "feeds",
    )

    private val UUID_PATTERN =
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private const val ZERO_UUID = "00000000-0000-0000-0000-000000000000"

    fun redact(snapshot: UiNodeSnapshot): UiNodeSnapshot = snapshot.copy(
        // Compose test tags can embed runtime identifiers, e.g. in Instagram's DM composer.
        viewIdResourceName = snapshot.viewIdResourceName?.replace(UUID_PATTERN, ZERO_UUID),
        text = redactLabel(snapshot.text),
        contentDescription = redactLabel(snapshot.contentDescription),
        children = snapshot.children.map(::redact),
    )

    private fun redactLabel(value: String?): String? {
        val trimmed = value?.trim()
        return when {
            trimmed.isNullOrEmpty() -> null
            trimmed.lowercase() in SAFE_UI_LABELS -> trimmed
            else -> "[REDACTED len=${trimmed.length}]"
        }
    }
}
