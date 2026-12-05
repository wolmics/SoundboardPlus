package org.wolmics.soundboardplus.gui.overlay

import net.minecraft.client.font.TextRenderer

data class OverlayContext(
    val font: TextRenderer,
    var screenWidth: Int,
    var screenHeight: Int,
    var panelX: Int = 0,
    var panelY: Int = 0,
    var panelWidth: Int = 0,
    var panelHeight: Int = 0
)