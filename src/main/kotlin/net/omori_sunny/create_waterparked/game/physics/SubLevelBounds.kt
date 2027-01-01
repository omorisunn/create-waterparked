package net.omori_sunny.create_waterparked.game.physics

import dev.ryanhcode.sable.sublevel.ServerSubLevel

// Sable can save a new body before its first tick. Match its reload sequence so the current
// and previous bounds start at the assembled pose, and the saved plot waits for its own chunks.
internal fun ServerSubLevel.initializeWorldBounds() {
    updateBoundingBox()
    forceUpdateGlobalBounds()
}
