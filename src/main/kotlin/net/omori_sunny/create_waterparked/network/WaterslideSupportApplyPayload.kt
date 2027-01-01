package net.omori_sunny.create_waterparked.network

import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportInteraction
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import java.util.UUID
import java.util.WeakHashMap

/** Transport only the intended target and the revision held at press. The server re-picks. */
class WaterslideSupportApplyPayload @JvmOverloads constructor(
    val anchor: BlockPos, val part: WaterslideSupportPart, val hand: InteractionHand, val face: Direction,
    val expectedRevision: Long, val dimension: ResourceLocation, val sub: UUID?,
    val sequence: Long, val slot: Int, val stackId: Int, val sides: Int = TubePolygon.DEFAULT_SIDES
) : CustomPacketPayload {
    override fun type() = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            val level = player.serverLevel()
            if (sides !in TubePolygon.allowedSides || sequence <= (last[player] ?: 0L) || level.dimension().location() != dimension ||
                player.inventory.selected != slot || player.isPassenger || player.isUsingItem ||
                !level.hasChunkAt(anchor) || !level.worldBorder.isWithinBounds(anchor)) return@enqueueWork
            val space = SlideSpace.ofLevelAndSub(level,anchor)
            if (space != (sub?.let { SlideSpace.SubLevel(it) } ?: SlideSpace.Main)) return@enqueueWork
            val held = player.getItemInHand(hand)
            if (held.isEmpty || fingerprint(level,held) != stackId) return@enqueueWork
            last[player] = sequence
            WaterslideSupportInteraction.applyFromPayload(player,anchor,part,hand,face,expectedRevision,sides)
        }
    }

    companion object {
        private val last = WeakHashMap<ServerPlayer,Long>()
        val TYPE = CustomPacketPayload.Type<WaterslideSupportApplyPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"waterslide_support_apply"))
        // Hash the wire representation, not JVM object identities of item/component registry entries.
        fun fingerprint(level: Level, stack: ItemStack): Int {
            val buf = RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess())
            try {
                ItemStack.STREAM_CODEC.encode(buf,stack)
                return buf.hashCode()
            } finally { buf.release() }
        }
        val STREAM_CODEC = object : StreamCodec<RegistryFriendlyByteBuf, WaterslideSupportApplyPayload> {
            override fun encode(buf: RegistryFriendlyByteBuf, p: WaterslideSupportApplyPayload) {
                require(p.sides in TubePolygon.allowedSides)
                buf.writeBlockPos(p.anchor); buf.writeEnum(p.part); buf.writeEnum(p.hand); buf.writeEnum(p.face)
                buf.writeVarLong(p.expectedRevision); buf.writeResourceLocation(p.dimension)
                buf.writeBoolean(p.sub != null); p.sub?.let(buf::writeUUID)
                buf.writeVarLong(p.sequence); buf.writeByte(p.slot); buf.writeInt(p.stackId)
                // With the default octagon the legacy wire encoding is unchanged.
                if (p.sides != TubePolygon.DEFAULT_SIDES) buf.writeByte(p.sides)
            }
            override fun decode(buf: RegistryFriendlyByteBuf) = WaterslideSupportApplyPayload(
                buf.readBlockPos(), buf.readEnum(WaterslideSupportPart::class.java), buf.readEnum(InteractionHand::class.java),
                buf.readEnum(Direction::class.java), buf.readVarLong(), buf.readResourceLocation(),
                if (buf.readBoolean()) buf.readUUID() else null, buf.readVarLong(), buf.readUnsignedByte().toInt(), buf.readInt(),
                if (buf.isReadable) buf.readUnsignedByte().toInt() else TubePolygon.DEFAULT_SIDES)
        }
    }
}
