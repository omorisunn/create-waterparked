package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.nbt.PartialSafeNBT
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponentMap
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities

/** Only enamel is stored here. Both pictograms remain ordinary block models. No ticker or renderer. */
internal class BrassDirectoryBoardEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntities.BRASS_DIRECTORY_BOARD_BE, pos, state), PartialSafeNBT {
    @Volatile
    var enamel: DyeColor = DirectoryEnamel.DEFAULT
        private set

    fun paint(color: DyeColor): Boolean {
        val world = level ?: return false
        if (color == enamel || isRemoved || !world.isLoaded(blockPos) || world.getBlockEntity(blockPos) !== this)
            return false
        enamel = color
        setChanged()
        world.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
        return true
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        writeSafe(tag, registries)
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        val before = enamel
        enamel = DyeColor.byName(tag.getString(PAINT), DirectoryEnamel.DEFAULT) ?: DirectoryEnamel.DEFAULT
        val world = level
        if (before != enamel && world != null && world.isClientSide)
            world.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun writeSafe(tag: CompoundTag, registries: HolderLookup.Provider) {
        tag.putString(PAINT, enamel.serializedName)
    }

    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun getUpdateTag(registries: HolderLookup.Provider) = CompoundTag().also { writeSafe(it, registries) }

    override fun applyImplicitComponents(input: DataComponentInput) {
        super.applyImplicitComponents(input)
        enamel = input.getOrDefault(DataComponents.BASE_COLOR, enamel)
    }

    override fun collectImplicitComponents(components: DataComponentMap.Builder) {
        super.collectImplicitComponents(components)
        if (enamel != DirectoryEnamel.DEFAULT) components.set(DataComponents.BASE_COLOR, enamel)
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun removeComponentsFromTag(tag: CompoundTag) {
        super.removeComponentsFromTag(tag)
        tag.remove(PAINT)
    }

    companion object {
        const val PAINT = "Enamel"
    }
}
