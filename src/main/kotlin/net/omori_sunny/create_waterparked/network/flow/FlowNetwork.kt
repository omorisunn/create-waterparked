package net.omori_sunny.create_waterparked.network.flow

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.neoforged.neoforge.server.ServerLifecycleHooks
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.water.sync.FlowReceiver
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Solver
import net.omori_sunny.create_waterparked.network.WaterslideWaterSyncPayload
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong

/** All peers in the dimension subscribe to the whole space. Never send independent partial FULLs. */
object FlowNetwork {
    private val next = AtomicLong()
    private val requests = WeakHashMap<ServerPlayer, Long>()
    private fun send(level: ServerLevel, space: FlowSpaceKey.World, fields: Collection<SlideSurfaceField>,
                     submit: (WaterslideWaterSyncPayload) -> Unit) {
        require(space.dimension == level.dimension().location() && fields.all { it.edge.space == space })
        val edges = fields.map { field ->
            val frozen = Solver.frozen(field.edge)
            if (frozen != null) ReplicatedEdge(field, frozen) else ReplicatedEdge(field, emptyList(), null)
        }
        val pages = FlowWire.encodePages(level.registryAccess(), edges)
        val revision = next.incrementAndGet()
        pages.forEachIndexed { i, bytes -> submit(WaterslideWaterSyncPayload(space, revision, i, pages.size, bytes)) }
    }
    fun sendFull(player: ServerPlayer, space: FlowSpaceKey.World, fields: Collection<SlideSurfaceField>) {
        try {
            send(player.serverLevel(), space, fields) { PacketDistributor.sendToPlayer(player, it) }
        } catch (e: RuntimeException) {
            CreateWaterparked.LOGGER.error("Cannot send slide flow to {} in {}",player.uuid,space,e)
        }
    }
    fun broadcast(level: ServerLevel, space: FlowSpaceKey.World, fields: Collection<SlideSurfaceField>) {
        if (level.players().isNotEmpty()) send(level, space, fields) { PacketDistributor.sendToPlayersInDimension(level, it) }
    }
    fun register(registrar: PayloadRegistrar) {
        registrar.playToServer(FlowRequest.TYPE, FlowRequest.CODEC) { p, ctx -> ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            val level = player.serverLevel()
            if (level.dimension().location() != p.space.dimension || Solver.epochFor(level) != p.space.epoch) return@enqueueWork
            val tick = level.gameTime
            if (tick - (requests[player] ?: -40) < 40) return@enqueueWork
            requests[player] = tick
            sendFull(player, p.space, Solver.fields(p.space))
        } }
        registrar.playToClient(FlowFxPayload.TYPE, FlowFxPayload.CODEC) { p, ctx -> ctx.enqueueWork {
            FlowReceiver.fx(p.event, ctx.connection())
        } }
    }
    fun installFx(): AutoCloseable = ServerFxEvents.register { event ->
        val s = event.source
        val k = s.space as? FlowSpaceKey.World ?: return@register
        val level = ServerLifecycleHooks.getCurrentServer()?.getLevel(ResourceKey.create(Registries.DIMENSION, k.dimension)) ?: return@register
        if (Solver.epochFor(level) == k.epoch) PacketDistributor.sendToPlayersNear(level, null, s.origin.x, s.origin.y, s.origin.z, 128.0, FlowFxPayload(event))
    }
}

class FlowRequest(val space: FlowSpaceKey.World) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<FlowRequest>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "flow_request_v11"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, FlowRequest> = StreamCodec.of({ b, p -> FlowWire.space(b, p.space) }, { FlowRequest(FlowWire.space(it)) })
    }
}

class FlowFxPayload(val event: SlideFxEvent) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<FlowFxPayload>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "flow_fx_v11"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, FlowFxPayload> = StreamCodec.of({ b, p ->
            val s = p.event.source
            FlowWire.space(b, s.space as FlowSpaceKey.World); b.writeLong(s.sourceId); b.writeLong(s.sequence); b.writeLong(s.serverTick)
            b.writeVec3(s.origin); b.writeVec3(s.velocity); FlowWire.fluid(b, s.fluid); b.writeDouble(s.strength)
            with(FlowWire) { b.optional(s.normal); b.optional(s.tangent) }
            when (val e = p.event) {
                is SlideFxEvent.Sound -> { b.writeBoolean(true); b.writeResourceLocation(e.sound); b.writeFloat(e.pitch) }
                is SlideFxEvent.Splash -> { b.writeBoolean(false); b.writeEnum(e.kind) }
            }
        }, { b ->
            val source = SlideFxSource(FlowWire.space(b), b.readLong(), b.readLong(), b.readLong(), b.readVec3(), b.readVec3(),
                FlowWire.fluid(b), b.readDouble(), with(FlowWire) { b.optional() }, with(FlowWire) { b.optional() })
            FlowFxPayload(if (b.readBoolean()) SlideFxEvent.Sound(source, b.readResourceLocation(), b.readFloat())
                else SlideFxEvent.Splash(source, b.readEnum(SplashKind::class.java)))
        })
    }
}
