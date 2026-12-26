package net.omori_sunny.create_waterparked.game.command

import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.saveddata.SavedData
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity

/** One ledger per dimension. Only static state belongs in the comparison, never hydraulic animation. */
internal class ShowcaseData(private val records: CompoundTag = CompoundTag()) : SavedData() {
    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag = tag.apply {
        put("Records",records.copy())
    }

    operator fun get(pos: BlockPos): CompoundTag? {
        val key = pos.asLong().toString()
        return if (records.contains(key)) records.getCompound(key) else null
    }

    operator fun set(pos: BlockPos,record: CompoundTag?) {
        val key = pos.asLong().toString()
        if (record == null) records.remove(key) else records.put(key,record)
        setDirty()
    }

    companion object {
        const val MARKER = "WaterparkedShowcase"
        private val factory = Factory({ ShowcaseData() },{ tag,_ -> ShowcaseData(tag.getCompound("Records")) })
        fun inLevel(level: ServerLevel): ShowcaseData =
            level.dataStorage.computeIfAbsent(factory,"create_waterparked_showcases")

        fun describe(level: ServerLevel,p: BlockPos): CompoundTag {
            val description = NbtUtils.writeBlockState(level.getBlockState(p))
            val be = level.getBlockEntity(p) ?: return description
            val data = be.persistentData
            if (data.hasUUID(MARKER)) description.putUUID(MARKER,data.getUUID(MARKER))
            if (be is MicroWaterparkBlockEntity) {
                description.putInt("Revision",be.revision)
                description.putInt("Occupied",be.grid.occupied)
                description.putIntArray("Parts",be.grid.parts())
            }
            return description
        }
    }
}
