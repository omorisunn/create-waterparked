package net.omori_sunny.create_waterparked.content.registry

import net.minecraft.core.BlockPos
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.EnderChestBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.neoforged.neoforge.event.level.ChunkDataEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import java.util.function.Predicate

/** Save aliases only. No obsolete blocks or items in registries, recipes or the creative catalog. */
internal object LegacyPoolBlocks {
    private val locker = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "brass_ender_locker")
    private val enderChest = ResourceLocation.withDefaultNamespace("ender_chest")

    fun registerAliases() {
        ModBlocks.REGISTRY.addAlias(locker, enderChest)
        ModItems.REGISTRY.addAlias(locker, enderChest)
    }

    private val isChest = Predicate<BlockState> { it.`is`(Blocks.ENDER_CHEST) }

    // Old lockers shared the player's EnderItems and had no block entity. The alias restores
    // facing/waterlogged, but a vanilla chest also needs a block entity to render and open.
    // This runs on the loading thread before vanilla restores the existing block entities.
    fun onChunkRead(event: ChunkDataEvent.Load) {
        val chunk = event.chunk as? LevelChunk ?: return
        if (chunk.sections.none { it.maybeHas(isChest) }) return
        val sections = event.data.getList("sections", Tag.TAG_COMPOUND.toInt())
        val oldId = locker.toString()
        if ((0 until sections.size).none { i ->
            val palette = sections.getCompound(i).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND.toInt())
            (0 until palette.size).any { palette.getCompound(it).getString("Name") == oldId }
        }) return

        val saved = event.data.getList("block_entities", Tag.TAG_COMPOUND.toInt())
        val occupied = (0 until saved.size).mapTo(HashSet<BlockPos>()) { BlockEntity.getPosFromTag(saved.getCompound(it)) }
        chunk.findBlocks(isChest) { pos, state ->
            if (pos !in occupied) {
                chunk.setBlockEntity(EnderChestBlockEntity(pos.immutable(), state))
                chunk.isUnsaved = true
            }
        }
    }
}
