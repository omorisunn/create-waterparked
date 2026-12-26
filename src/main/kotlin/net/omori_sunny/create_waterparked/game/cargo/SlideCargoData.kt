package net.omori_sunny.create_waterparked.game.cargo

import net.minecraft.core.HolderLookup
import net.minecraft.nbt.*
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.flow.api.*

internal class Parcel(
    val id: Long, val source: CargoPort, var edge: SlideEdgeKey, var s: Double, var v: Double,
    val stack: ItemStack, var lastSafe: Vec3, var spin: Double = 0.0, var orphan: Boolean = false,
    var isolated: Boolean = false, var carry: Double = 0.0, var moving: Boolean = false
)

/** One ledger per dimension. Epoch is deliberately reconstructed, never persisted as identity. */
internal class SlideCargoData : SavedData() {
    val parcels = linkedMapOf<Long, Parcel>()
    var nextId = 1L
    private val quarantined = ListTag()

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag = tag.apply {
        putInt("Schema", 1)
        putLong("NextId", nextId)
        put("Parcels", ListTag().apply {
            addAll(quarantined)
            for (p in parcels.values) add(CompoundTag().apply {
                putLong("Id", p.id); putLong("Host", p.source.host)
                putLong("A", p.edge.primaryStart); putLong("B", p.edge.primaryEnd)
                putLong("Start", p.source.edge.primaryStart); putLong("End", p.source.edge.primaryEnd)
                putLong("Revision", p.source.geometryRev); putLong("Binding", p.source.bindingRev)
                putDouble("Origin", p.source.s); putDouble("S", p.s); putDouble("V", p.v)
                putDouble("X", p.lastSafe.x); putDouble("Y", p.lastSafe.y); putDouble("Z", p.lastSafe.z)
                putDouble("Spin", p.spin); putDouble("Carry", p.carry)
                putBoolean("Orphan", p.orphan); putBoolean("Isolated", p.isolated)
                put("Stack", p.stack.save(registries))
            })
        })
    }

    private fun load(tag: CompoundTag, registries: HolderLookup.Provider, space: FlowSpaceKey.Main) {
        nextId = tag.getLong("NextId").coerceAtLeast(1)
        for (row in tag.getList("Parcels", Tag.TAG_COMPOUND.toInt())) {
            val t = row as CompoundTag
            runCatching {
                require(tag.getInt("Schema") == 1)
                val id = t.getLong("Id")
                require(id in 1 until Long.MAX_VALUE && id !in parcels)
                val source = CargoPort(SlideEdgeKey(space, t.getLong("Start"), t.getLong("End")),
                    t.getDouble("Origin"), t.getLong("Host"), t.getLong("Revision"), t.getLong("Binding"))
                val edge = SlideEdgeKey(space, t.getLong("A"), t.getLong("B"))
                val stack = ItemStack.parse(registries, t.getCompound("Stack")).orElseThrow()
                require(!stack.isEmpty && listOf("S","V","X","Y","Z","Spin","Carry").all { t.getDouble(it).isFinite() })
                parcels[id] = Parcel(id, source, edge, t.getDouble("S"), t.getDouble("V"), stack,
                    Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")), t.getDouble("Spin"),
                    t.getBoolean("Orphan"), t.getBoolean("Isolated"), t.getDouble("Carry"))
                nextId = maxOf(nextId, id + 1)
            }.onFailure {
                quarantined.add(t.copy())
                CreateWaterparked.LOGGER.error("Quarantined slide cargo record {} in {}", t.getLong("Id"), space, it)
            }
        }
    }

    companion object {
        fun get(level: ServerLevel, space: FlowSpaceKey.Main): SlideCargoData =
            level.dataStorage.computeIfAbsent(Factory(::SlideCargoData, { tag, registry ->
                SlideCargoData().apply { load(tag, registry, space) }
            }), "create_waterparked_slide_cargo")
    }
}
