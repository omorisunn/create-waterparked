package net.omori_sunny.create_waterparked.mixin;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve the steps vanilla accepted, after collision and movement checks. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class SlidePlayerMovementMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;setKnownMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void waterparked$slideStep(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (packet.hasPosition()) PlayerSlideController.acceptedStep(player);
    }
}
