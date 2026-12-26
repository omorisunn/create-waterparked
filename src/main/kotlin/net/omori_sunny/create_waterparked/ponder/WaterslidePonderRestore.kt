package net.omori_sunny.create_waterparked.ponder

import dev.engine_room.flywheel.lib.visualization.VisualizationHelper
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.mixin.ponder.WaterslidePonderLevelInvoker
import net.omori_sunny.create_waterparked.mixin.ponder.WaterslideSchematicLevelAccessor
import java.util.WeakHashMap

/** Playback is client-thread confined. Neither values nor template tags retain their level. */
object WaterslidePonderRestore {
    private val seeds = WeakHashMap<PonderLevel, Map<BlockPos, CompoundTag>>()
    private val playback = WeakHashMap<PonderLevel, FlowSpaceKey.Ponder>()

    @JvmStatic fun seedFromStructureTemplate(level: PonderLevel?, template: StructureTemplate?) {
        if (level == null || template == null) return
        val records = mutableMapOf<BlockPos,CompoundTag>()
        val settings = StructurePlaceSettings()
        for (block in listOf(ModBlocks.WATERSLIDE_ANCHOR,MicroRegistry.block.get(),ModBlocks.ROLLER_CONVEYOR)) {
            for (info in template.filterBlocks(BlockPos.ZERO,settings,block)) {
                val tag = info.nbt()?.copy() ?: continue
                val pos = info.pos().immutable()
                if (level.getBlockState(pos).block !== block) continue
                val existing = level.getBlockEntity(pos)
                if (existing != null && existing.type.isValid(info.state())) {
                    existing.loadWithComponents(tag.copy(),level.registryAccess())
                } else {
                    val be = BlockEntity.loadStatic(pos,info.state(),tag.copy(),level.registryAccess()) ?: continue
                    val access = level as WaterslideSchematicLevelAccessor
                    access.`create_waterparked$renderedBlockEntities`().removeIf { it.blockPos == pos }
                    (level as WaterslidePonderLevelInvoker).`create_waterparked$onBEAdded`(be,pos)
                    access.`create_waterparked$blockEntities`()[pos] = be
                    if (!access.`create_waterparked$renderedBlockEntities`().contains(be))
                        access.`create_waterparked$renderedBlockEntities`().add(be)
                }
                records[pos] = tag
            }
        }
        if (records.isNotEmpty()) seeds[level] = records
    }

    internal fun restore(level: PonderLevel, pos: BlockPos, connected: Boolean = true) {
        val be = level.getBlockEntity(pos) ?: return
        val tag = seeds[level]?.get(pos)?.copy() ?: return
        if (!connected) {
            for (key in listOf("AnchorPeerCurves","AnchorPeerCurveTints","SectorConfigs","WateredCurves","GhostBlocks","CurveProfiles")) tag.remove(key)
        }
        be.loadWithComponents(tag,level.registryAccess())
        if (be is WaterslideAnchorBlockEntity) be.reloadCurveDataForPonder(tag,level.registryAccess())
        VisualizationHelper.queueUpdate(be)
    }

    @JvmStatic fun onLevelRestore(level: PonderLevel) {
        release(level)
        seeds[level]?.keys?.forEach { restore(level,it) }
    }

    internal fun begin(level: PonderLevel) {
        release(level)
        playback[level] = WaterFlowSimulation.beginScene(level)
    }
    @JvmStatic fun release(level: PonderLevel) {
        PonderSlideEditUiElement.setPonderEdit(level,BlockPos.ZERO,false)
        playback.remove(level)?.let(WaterFlowSimulation::endScene)
    }
    @JvmStatic fun releaseAll() {
        playback.keys.toList().forEach(::release)
        PonderSlideEditUiElement.clear()
    }
}
