package net.omori_sunny.create_waterparked.game

import com.simibubi.create.content.trains.track.BezierConnection
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel

// Server-side sector block editing.
object WaterslideSectorBlockEdit {

// change a sector block by id
    fun setSectorBlock(
        level: ServerLevel,
        curve: BezierConnection,
        sectorId: Int,
        blockId: ResourceLocation?
    ): Boolean {
        if (blockId != null && !BuiltInRegistries.BLOCK.containsKey(blockId)) return false
        val storage = level.getBlockEntity(curve.bePositions.getFirst()) as? WaterslideAnchorBlockEntity
            ?: return false
        val peer = curve.bePositions.getSecond()
        val other = level.getBlockEntity(peer) as? WaterslideAnchorBlockEntity ?: return false
        val config = (storage.sectorConfigs[peer] ?: other.sectorConfigs[storage.blockPos])?.copyOf()
            ?: WaterslideSectorConfig.defaultConfig()
        val idx = config.sectors.indexOfFirst { it.id == sectorId }
        if (idx < 0) return false
        val old = config.sectors[idx]
        config.sectors[idx] = old.copy(
            material = if (blockId == null) SectorMaterial.OPEN else SectorMaterial.BLOCK,
            blockId = blockId
        )
        return WaterslideAnchorBlockEntity.commitSectorConfig(level, curve, config)
    }
}
