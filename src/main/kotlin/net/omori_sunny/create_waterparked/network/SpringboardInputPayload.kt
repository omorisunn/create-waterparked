package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.ClientSpringboardCharge
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform.Action

/** Send only the four key transitions. Holding a key produces no extra traffic. */
internal class SpringboardInputPayload(private val id: Int, private val action: Action) : CustomPacketPayload {
    override fun type() = TYPE

    fun handle(ctx: IPayloadContext) {
        val player = ctx.player() as? ServerPlayer ?: return
        ctx.enqueueWork {
            if (!DivingPlatform.input(player,id,action,player.level().gameTime) &&
                (action == Action.ENTER || action == Action.CHARGE)) ctx.reply(SpringboardEndPayload(id))
        }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<SpringboardInputPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"springboard_input"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SpringboardInputPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.id).writeEnum(p.action) },
            { buf -> SpringboardInputPayload(buf.readVarInt(),buf.readEnum(Action::class.java)) })
    }
}

/** Discard client prediction if the server sees a different support or a removed deck. */
internal class SpringboardEndPayload(private val id: Int) : CustomPacketPayload {
    override fun type() = TYPE

    fun handle(ctx: IPayloadContext) {
        ctx.enqueueWork { ClientSpringboardCharge.end(id) }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<SpringboardEndPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"springboard_end"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SpringboardEndPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.id) }, { buf -> SpringboardEndPayload(buf.readVarInt()) })
    }
}
