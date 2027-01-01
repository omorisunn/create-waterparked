package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.Connection
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.park.RaceCard
import net.omori_sunny.create_waterparked.content.park.RaceLine
import net.omori_sunny.create_waterparked.content.park.RaceStandings
import net.omori_sunny.create_waterparked.content.park.RaceStart
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import java.util.UUID

/** Three records per board. An idle board has no ticker or external player table. */
internal class BrassScoreboardBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntities.BRASS_SCOREBOARD_BE, pos, state) {

    private var standings = RaceStandings.EMPTY
    private var owner: UUID? = null
    var card: RaceCard? = null
        private set

    fun claim(placer: Player) {
        // Automated placers cannot claim a board on behalf of a real owner.
        if (owner != null || placer is FakePlayer || level?.isClientSide != false) return
        owner = placer.uuid
        setChanged()
    }

    fun record(length: Int, swimmer: UUID, name: String, ticks: Long): Boolean {
        val next = standings.record(length, swimmer, name, ticks)
        if (standings === next || level?.isClientSide != false) return false
        replace(next)
        return true
    }

    fun clear(player: Player): Boolean {
        val world = level ?: return false
        if (world.isClientSide || player.isSpectator || !player.mayBuild() || !world.mayInteract(player, blockPos)) return false
        if (owner != null && owner != player.uuid && !player.hasPermissions(2)) return false
        if (standings !== RaceStandings.EMPTY) replace(RaceStandings.EMPTY)
        return true
    }

    private fun replace(next: RaceStandings) {
        val world = level ?: return
        standings = next
        card = next.card
        // BlockEntity.setChanged already updates comparators.
        setChanged()
        world.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
        DisplayLinkBlock.notifyGatherers(world, blockPos)
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        owner?.let { tag.putUUID("Owner", it) }
        writeResults(tag, includeIds = true)
    }

    private fun writeResults(tag: CompoundTag, includeIds: Boolean) {
        tag.putInt("Length", standings.length)
        val rows = ListTag()
        for (entry in standings.leaders) {
            rows.add(CompoundTag().apply {
                putString("Name", entry.result.name)
                putLong("Ticks", entry.result.ticks)
                if (includeIds) putUUID("Swimmer", entry.id)
            })
        }
        tag.put("Rows", rows)
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        owner = if (tag.hasUUID("Owner")) tag.getUUID("Owner") else null
        val length = tag.getInt("Length")
        val rows = tag.getList("Rows", Tag.TAG_COMPOUND.toInt())
        var next = RaceStandings.EMPTY
        for (index in 0 until minOf(rows.size, RaceCard.CAPACITY)) {
            val row = rows.getCompound(index)
            if (!row.hasUUID("Swimmer")) continue
            next = next.record(length, row.getUUID("Swimmer"), row.getString("Name"), row.getLong("Ticks"))
        }
        standings = next
        card = next.card
    }

    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider) =
        CompoundTag().also { writeResults(it, includeIds = false) }

    override fun onDataPacket(connection: Connection, packet: ClientboundBlockEntityDataPacket, registries: HolderLookup.Provider) {
        handleUpdateTag(packet.tag, registries)
    }

    override fun handleUpdateTag(tag: CompoundTag, registries: HolderLookup.Provider) {
        val length = tag.getInt("Length")
        val rows = tag.getList("Rows", Tag.TAG_COMPOUND.toInt())
        val lines = buildList {
            for (index in 0 until minOf(rows.size, RaceCard.CAPACITY)) {
                val row = rows.getCompound(index)
                val name = RaceLine.cleanName(row.getString("Name"))
                val ticks = row.getLong("Ticks")
                if (name.isNotEmpty() && ticks > 0) add(RaceLine(name, ticks))
            }
        }
        card = if (length in 1..RaceStart.MAX_DISTANCE && lines.isNotEmpty()) RaceCard(length, lines) else null
    }
}
