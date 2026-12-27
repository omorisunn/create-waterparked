package net.omori_sunny.create_waterparked.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Changes on same-dimension teleports too, including those that don't dismount the player. */
@Mixin(ServerGamePacketListenerImpl.class)
public interface ServerTeleportAccessor {
    @Accessor("awaitingTeleport")
    int waterparked$getTeleportId();
}
