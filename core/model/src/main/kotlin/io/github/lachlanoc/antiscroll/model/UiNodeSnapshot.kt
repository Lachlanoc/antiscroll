package io.github.lachlanoc.antiscroll.model

import kotlinx.serialization.Serializable

@Serializable
data class UiNodeSnapshot(
    val packageName: String,
    val className: String? = null,
    val viewIdResourceName: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val isSelected: Boolean = false,
    val isScrollable: Boolean = false,
    val isClickable: Boolean = false,
    val isVisibleToUser: Boolean = true,
    val bounds: NodeBounds? = null,
    val children: List<UiNodeSnapshot> = emptyList(),
)

@Serializable
data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)
