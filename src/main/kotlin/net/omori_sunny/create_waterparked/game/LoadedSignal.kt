package net.omori_sunny.create_waterparked.game

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel

/** A conductor may read power from a second block. An unloaded neighbour is not a falling edge. */
internal fun ServerLevel.loadedNeighborSignal(pos: BlockPos): Boolean? {
    if (!signalChunksLoaded(pos.x, pos.z, chunkSource::hasChunk)) return null
    return hasNeighborSignal(pos)
}

internal inline fun signalChunksLoaded(x: Int, z: Int, loaded: (Int, Int) -> Boolean): Boolean {
    for (cx in ((x - 2) shr 4)..((x + 2) shr 4))
        for (cz in ((z - 2) shr 4)..((z + 2) shr 4))
            if (!loaded(cx, cz)) return false
    return true
}
