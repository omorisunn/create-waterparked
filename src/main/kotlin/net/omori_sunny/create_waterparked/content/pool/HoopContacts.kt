package net.omori_sunny.create_waterparked.content.pool

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Block
import net.neoforged.neoforge.attachment.AttachmentType
import net.neoforged.neoforge.common.NeoForgeMod
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.NeoForgeRegistries
import net.omori_sunny.create_waterparked.CreateWaterparked
import thedarkcolour.kotlinforforge.neoforge.forge.getValue
import java.lang.ref.WeakReference
import java.util.function.Supplier

/** Server-only, non-serialized chunk attachment. No global level, chunk or player references. */
internal class HoopContacts private constructor() {
    private class Visit(player: Player) {
        val swimmer = WeakReference(player)
        val passage = SwimPassage()
    }

    private val sensors = Long2ObjectOpenHashMap<Int2ObjectOpenHashMap<Visit>>()

    companion object {
        val REGISTRY: DeferredRegister<AttachmentType<*>> =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, CreateWaterparked.ID)
        private val TYPE: AttachmentType<HoopContacts> by REGISTRY.register("hoop_contacts") { ->
            AttachmentType.builder(Supplier { HoopContacts() }).build()
        }

        private fun current(level: ServerLevel, pos: BlockPos) =
            level.chunkSource.getChunkNow(pos.x shr 4, pos.z shr 4)?.getExistingDataOrNull(TYPE)

        fun clear(level: ServerLevel, pos: BlockPos) {
            current(level, pos)?.sensors?.remove(pos.asLong())
        }

        fun pending(level: ServerLevel, pos: BlockPos) =
            current(level, pos)?.sensors?.get(pos.asLong())?.size ?: 0

        fun clean(level: ServerLevel, pos: BlockPos, block: Block) {
            val sensors = current(level, pos)?.sensors ?: return
            val visits = sensors[pos.asLong()] ?: return
            val now = level.gameTime
            visits.values.removeIf { it.passage.expired(now) || it.swimmer.get()?.isAlive != true }
            if (visits.isEmpty()) sensors.remove(pos.asLong())
            else level.scheduleTick(pos, block, SwimPassage.WINDOW + 1)
        }

        fun crosses(level: ServerLevel, pos: BlockPos, block: Block, facing: Direction, player: Player): Boolean {
            val key = pos.asLong()
            if (!player.isAlive || player.isSpectator || player.isPassenger || player is FakePlayer ||
                player.level() !== level || player.abilities.flying || player.pose != Pose.SWIMMING ||
                !player.isSwimming || !player.isUnderWater || !player.isEyeInFluidType(NeoForgeMod.WATER_TYPE.value())) {
                current(level, pos)?.sensors?.get(key)?.remove(player.id)
                return false
            }
            val chunk = level.chunkSource.getChunkNow(pos.x shr 4, pos.z shr 4) ?: return false
            val sensors = chunk.getData(TYPE).sensors
            val visits = sensors[key] ?: Int2ObjectOpenHashMap<Visit>(1).also {
                sensors.put(key, it)
                level.scheduleTick(pos, block, SwimPassage.WINDOW + 1)
            }
            // Respawns can reuse an entity ID, never continue the previous player's crossing.
            val visit = visits[player.id]?.takeIf { it.swimmer.get() === player }
                ?: Visit(player).also { visits.put(player.id, it) }
            val box = player.boundingBox
            val dx = player.x - (pos.x + .5)
            val dz = player.z - (pos.z + .5)
            val depth = dx * facing.stepX + dz * facing.stepZ
            val across = dx * facing.stepZ - dz * facing.stepX
            val now = level.gameTime
            val passed = visit.passage.visit(now, depth, across, (box.minY + box.maxY) / 2 - pos.y - .5,
                box.xsize / 2, box.ysize / 2)
            if (passed || visit.passage.expired(now)) visits.remove(player.id)
            return passed
        }
    }
}
