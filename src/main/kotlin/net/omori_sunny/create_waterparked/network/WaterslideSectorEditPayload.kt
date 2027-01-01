package net.omori_sunny.create_waterparked.network

import com.simibubi.create.AllItems
import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.AxeItem
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement

// Use the wire values, not enum identity hashes. AUTO widths are not persisted.
internal fun SlideEditStamp.withSectors(config: WaterslideSectorConfig): SlideEditStamp {
    var version = revision
    fun mix(value: Int) { version = 1000003L * version + value }
    mix(config.nextId)
    mix(SlideEditStamp.geometryBits(config.startAngle))
    mix(config.sectors.size)
    for (sector in config.sectors) {
        mix(sector.id)
        mix(sector.material.ordinal)
        mix(sector.blockId?.toString()?.hashCode() ?: 0)
        mix(sector.type.ordinal)
        if (sector.type == SectorType.FIXED) mix(SlideEditStamp.geometryBits(sector.widthDegrees))
    }
    return copy(revision = version)
}

enum class SectorEditAction { ADD_BLOCK, ADD_OPEN, DELETE, MOVE, RESIZE }

class WaterslideSectorEditPayload internal constructor(
    val curveA: BlockPos, val curveB: BlockPos, val action: SectorEditAction, val angleDegrees: Float,
    val blockId: ResourceLocation?, val sectorId: Int, internal val expected: SlideEditStamp?
) : CustomPacketPayload {
    override fun type() = TYPE

    fun withAngle(angle: Float) = WaterslideSectorEditPayload(curveA, curveB, action, angle, blockId, sectorId, expected)

    private fun holdsTool(player: ServerPlayer): Boolean {
        val stack = player.mainHandItem
        val item = stack.item
        return when (action) {
            SectorEditAction.ADD_BLOCK -> item is BlockItem && BuiltInRegistries.BLOCK.getKey(item.block) == blockId
            SectorEditAction.ADD_OPEN -> item is AxeItem
            SectorEditAction.DELETE -> item is AxeItem || player.offhandItem.item is AxeItem
            SectorEditAction.MOVE, SectorEditAction.RESIZE -> AllItems.WRENCH.isIn(stack) || item === ModItems.BRASS_PLIER
        }
    }

    // Preview and release both apply the final angle to the original layout, never to an earlier preview.
    internal fun edited(original: WaterslideSectorConfig): WaterslideSectorConfig? {
        if (!angleDegrees.isFinite()) return null
        val config = original.copyOf()
        val sectors = config.sectors
        when (action) {
            SectorEditAction.ADD_BLOCK, SectorEditAction.ADD_OPEN -> {
                if (sectors.size >= ModConfig.maxSectors()) return null
                val index = WaterslideSectorLayout.insertionIndex(WaterslideSectorLayout.place(config), angleDegrees)
                val material = if (action == SectorEditAction.ADD_BLOCK) SectorMaterial.BLOCK else SectorMaterial.OPEN
                sectors.add(index, WaterslideSector(config.newId(), material, if (material == SectorMaterial.BLOCK) blockId else null))
            }
            SectorEditAction.DELETE -> {
                if (sectors.size <= 1) return null
                val target = WaterslideSectorLayout.sectorAt(WaterslideSectorLayout.place(config), angleDegrees) ?: return null
                sectors.remove(target.sector)
                if (sectors.size == 1) sectors[0] = sectors[0].copy(type = SectorType.AUTO, widthDegrees = 0f)
            }
            SectorEditAction.MOVE, SectorEditAction.RESIZE -> {
                if (sectors.none { it.id == sectorId }) return null
                if (action == SectorEditAction.MOVE) WaterslideSectorLayout.applyMove(config, sectorId, angleDegrees)
                else WaterslideSectorLayout.applyBoundaryResize(config, sectorId, angleDegrees)
            }
        }
        // Keep the live configuration in the same form as its reloaded and replicated copies.
        config.repairBrokenLayout()
        return config
    }

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            apply(player)
        }
    }

    private fun apply(player: ServerPlayer): Boolean {
        if (!holdsTool(player)) return false
        val level = player.serverLevel()
        val curve = WaterslideTrackPlacement.editableCurve(player, curveA, curveB) ?: return false
        if (curve.bePositions.first != curveA || !isCurrent(level)) return false
        val first = level.getBlockEntity(curveA) as? WaterslideAnchorBlockEntity ?: return MISSING.reject(player)
        val second = level.getBlockEntity(curveB) as? WaterslideAnchorBlockEntity ?: return MISSING.reject(player)
        val source = first.sectorConfigs[curveB] ?: second.sectorConfigs[curveA] ?: WaterslideSectorConfig.defaultConfig()
        val config = edited(source) ?: return INVALID.reject(player)
        if (!WaterslideAnchorBlockEntity.commitSectorConfig(level, curve, config)) return MISSING.reject(player)
        player.connection.send(ClientboundBlockEntityDataPacket.create(first))
        player.connection.send(ClientboundBlockEntityDataPacket.create(second))
        return true
    }

    internal fun isCurrent(level: Level) = SlideEditStamp.matches(expected, capture(level, curveA, curveB))

    companion object {
        internal fun capture(level: Level, a: BlockPos, b: BlockPos): SlideEditStamp? {
            val geometry = SlideEditStamp.captureEdge(level, a, b) ?: return null
            val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return null
            val second = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return null
            if (a !in second.anchorPeerCurvesView) return null
            val local = first.sectorConfigs[b] ?: WaterslideSectorConfig.defaultConfig()
            val remote = second.sectorConfigs[a] ?: WaterslideSectorConfig.defaultConfig()
            return geometry.withSectors(local).withSectors(remote)
        }

        fun forEdit(level: Level, curve: BezierConnection, action: SectorEditAction, angle: Float,
                    blockId: ResourceLocation? = null, sectorId: Int = -1): WaterslideSectorEditPayload? {
            val primary = if (curve.isPrimary) curve else curve.secondary()
            val a = primary.bePositions.first.immutable()
            val b = primary.bePositions.second.immutable()
            val stamp = capture(level, a, b) ?: return null
            return WaterslideSectorEditPayload(a, b, action, angle, blockId, sectorId, stamp)
        }

        val TYPE = CustomPacketPayload.Type<WaterslideSectorEditPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_sector_edit")
        )
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideSectorEditPayload> = StreamCodec.of(
            { buf, edit ->
                buf.writeBlockPos(edit.curveA)
                buf.writeBlockPos(edit.curveB)
                buf.writeEnum(edit.action)
                buf.writeFloat(edit.angleDegrees)
                buf.writeBoolean(edit.blockId != null)
                if (edit.blockId != null) buf.writeResourceLocation(edit.blockId)
                buf.writeInt(edit.sectorId)
                SlideEditStamp.write(buf, edit.expected)
            },
            { buf -> WaterslideSectorEditPayload(buf.readBlockPos(), buf.readBlockPos(),
                buf.readEnum(SectorEditAction::class.java), buf.readFloat(),
                if (buf.readBoolean()) buf.readResourceLocation() else null, buf.readInt(), SlideEditStamp.read(buf)) }
        )
    }
}
