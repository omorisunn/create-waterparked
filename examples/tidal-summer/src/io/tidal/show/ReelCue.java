package io.tidal.show;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** A local recording cue. Never sent over the server connection. The replay
 * can supply a clock, but never block definitions, models or executable data. */
record ReelCue(int scene, int generation, int room, int stamp, int elapsed, Vec3 rider)
        implements CustomPacketPayload {
    private static final Type<ReelCue> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("tidalshow", "scenery"));
    private static final StreamCodec<RegistryFriendlyByteBuf, ReelCue> CODEC = StreamCodec.of(
        (buf, data) -> {
            buf.writeInt(data.scene);
            buf.writeVarInt(data.generation);
            buf.writeByte(data.room);
            buf.writeVarInt(data.stamp);
            buf.writeVarInt(data.elapsed);
            buf.writeBoolean(data.rider != null);
            if (data.rider != null) buf.writeVec3(data.rider);
        },
        buf -> new ReelCue(buf.readInt(), buf.readVarInt(), buf.readByte(), buf.readVarInt(),
            buf.readVarInt(), buf.readBoolean() ? buf.readVec3() : null)
    );

    @Override public Type<ReelCue> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("tidalshow").optional().playToClient(TYPE, CODEC,
            (data, context) -> context.enqueueWork(() -> ClientDirector.receive(data)));
    }

    boolean valid() {
        return stamp >= 0 && elapsed >= 0 && room >= -1 && (rider == null || rider.lengthSqr() < 900_000_000);
    }

    /**
     * Cutting an mcpr retimes its packet envelopes, not the clock inside a
     * custom payload. Sample the sender when drawing the latest delivery:
     * during a synchronous seek it still reports the previous batch's time
     * while dispatching the packets. Keep the anchor through ordinary jitter.
     */
    static final class Clock {
        private ReelCue sampled;
        private long offset;

        double time(ReelCue frame, int now) {
            if (now < 0) return -1;
            long delta = (long)frame.stamp - now;
            // Only a newly decoded packet can establish another cut. A seek
            // without new packets must not keep an old rider or crowd alive.
            if (frame != sampled) {
                if (Math.abs(delta - offset) > 150)
                    offset = Math.abs(delta) <= 150 ? 0 : delta;
                sampled = frame;
            }
            long age = offset - delta;
            if (Math.abs(age) > 1800) return -1;
            return (frame.elapsed + Math.clamp(age, 0L, 120L)) / 1000.;
        }
    }
}
