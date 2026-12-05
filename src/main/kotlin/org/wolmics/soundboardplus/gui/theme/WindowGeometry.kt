package org.wolmics.soundboardplus.gui.theme

import kotlinx.serialization.Serializable

@Serializable
data class WindowGeometry(
    var width: Int,
    var listHeight: Int,
    var x: Int,
    var y: Int
)