package net.omori_sunny.create_waterparked.content.attachment.refill

import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.attachment.station.RideStation
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** A paid shot at an actual crossing, shared by ordinary riders and the ragdoll guide. */
internal class RefillStation(type: SlideAttachmentType, entry: SlideAttachmentEntry, val size: RefillSize) :
    SlideAttachment(type, entry), RideStation {

    companion object {
        const val WATER_KEY = "RefillMb"
        private const val RINSE = "Rinse"
    }

    val stored get() = data.getInt(WATER_KEY).coerceIn(0, size.capacity)
    private val rinse get() = data.getBoolean(RINSE)
    override val comparator get() = size.signal(stored)
    private var busy = false
    private var syncAt = Long.MAX_VALUE
    private var lastTick = Long.MIN_VALUE
    private val serviced = HashSet<Int>()

    fun change(host: SlideAttachmentBlockEntity, delta: Int) {
        val level = host.level as ServerLevel
        val before = comparator
        val next = stored + delta
        check(next in 0..size.capacity)
        data.putInt(WATER_KEY, next)
        host.setChanged()
        if (before != comparator) level.updateNeighbourForOutputSignal(host.blockPos, host.blockState.block)
        // One final update delivers even a fractional dose. Avoid rebuilding
        // the attachment model on the client for every pipe transfer.
        if (syncAt == Long.MAX_VALUE) syncAt = level.gameTime + 4
    }

    override fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {
        if (level.gameTime >= syncAt) {
            syncAt = Long.MAX_VALUE
            sab.sendData()
        }
    }

    override fun disconnected(sab: SlideAttachmentBlockEntity) {
        val level = sab.level as? ServerLevel ?: return
        serverTick(level, sab)
    }

    private fun description() =
        if (rinse) Component.translatable("create_waterparked.refill.rinse", size.rinseCost)
        else Component.translatable("create_waterparked.refill.supply", size.quota)

    override fun adjust(level: ServerLevel, host: SlideAttachmentBlockEntity, player: Player) {
        data.putBoolean(RINSE, !rinse)
        host.notifyBlockUpdated()
    }

    private fun held(player: Player): ItemStack? {
        fun accepts(stack: ItemStack) = stack.count == 1 && stack.`is`(ModItems.BRASS_WATER_BLASTER) &&
            WaterBlasterItem.water(stack) < WaterBlasterItem.CAPACITY
        return player.mainHandItem.takeIf(::accepts) ?: player.offhandItem.takeIf(::accepts)
    }

    private fun supply(occupants: List<Entity>): Int {
        val guns = ArrayList<ItemStack>(4)
        for (person in occupants) {
            if (person !is Player || !person.isAlive || person.isSpectator) continue
            val gun = held(person) ?: continue
            if (guns.none { it === gun }) guns.add(gun)
            if (guns.size == 4) break
        }
        if (guns.isEmpty()) return 0
        val needs = IntArray(guns.size) { minOf(size.quota, WaterBlasterItem.CAPACITY - WaterBlasterItem.water(guns[it])) }
        val shares = RefillSize.distribute(stored, needs)
        // Commit the inventory and tank before posting comparator or sound events.
        for (i in guns.indices) if (shares[i] > 0) {
            val gun = guns[i]
            gun.set(ModDataComponents.BLASTER_WATER, WaterBlasterItem.water(gun) + shares[i])
        }
        return shares.sum()
    }

    override fun pass(level: ServerLevel, host: SlideAttachmentBlockEntity, rider: Entity, speed: Double) {
        if (busy || stored == 0 || !rider.isAlive || rider.isSpectator || rider.level() !== level ||
            host.isRemoved || host.level !== level || host.attachment() !== this) return
        if (lastTick != level.gameTime) {
            lastTick = level.gameTime
            serviced.clear()
        }
        if (rider.id in serviced) return
        val occupants = when (rider) {
            is InflatableBoat1x2Entity -> rider.passengers
            is LivingEntity -> listOf(rider)
            else -> return
        }
        if (occupants.isEmpty()) return
        val mount = SlideAttachmentPos(entry.curveA, entry.curveB, entry.site, entry.t, entry.angle)
        busy = true
        try {
            if (level.hasNeighborSignal(host.blockPos)) return
            val context = AttachmentAccess.resolve(level, type, mount, host.blockPos, host)?.context ?: return
            if (host.isRemoved || host.attachment() !== this || level.getBlockEntity(host.blockPos) !== host ||
                rider.isRemoved || !rider.isAlive || rider.level() !== level) return
            val shower = rinse
            if (shower && stored < size.rinseCost) return
            val paid = if (shower) size.rinseCost else supply(occupants)
            if (paid <= 0) return
            serviced.add(rider.id)
            change(host, -paid)
            if (shower) {
                rider.clearFire()
                for (person in occupants) if (person.isAlive && !person.isSpectator && person.vehicle === rider)
                    person.clearFire()
            }
            RefillSpray.fire(level, context, rider, size, shower)
        } finally {
            busy = false
        }
    }

    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>, isPlayerSneaking: Boolean) {
        LangBuilder(CreateWaterparked.ID).translate("refill.stored", stored, size.capacity)
            .style(ChatFormatting.AQUA).forGoggles(tooltip, 1)
        LangBuilder(CreateWaterparked.ID).add(description()).style(ChatFormatting.GOLD).forGoggles(tooltip, 1)
        if (sab.level?.hasNeighborSignal(sab.blockPos) == true)
            LangBuilder(CreateWaterparked.ID).translate("refill.locked").style(ChatFormatting.RED).forGoggles(tooltip, 1)
    }
}
