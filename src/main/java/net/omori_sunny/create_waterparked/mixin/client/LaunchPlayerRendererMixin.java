package net.omori_sunny.create_waterparked.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.omori_sunny.create_waterparked.client.SpringboardPoses;
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class LaunchPlayerRendererMixin {
    // Apply the turn after vanilla body yaw. Rotating the whole draw around
    // the torso keeps armour, held items and skin layers together.
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("TAIL"))
    private void waterparked$dive(AbstractClientPlayer player, PoseStack pose, float age, float yaw,
                                  float partialTick, float scale, CallbackInfo info) {
        float correction = GrabBarHoldClient.bodyCorrection(player, yaw, partialTick);
        if (correction != 0f) pose.mulPose(Axis.YP.rotationDegrees(correction));
        float degrees = SpringboardPoses.forwardTurn(player, partialTick);
        if (degrees <= 0f || degrees >= 360f) return;
        pose.translate(0f, .9f, 0f);
        pose.mulPose(Axis.XN.rotationDegrees(degrees));
        pose.translate(0f, -.9f, 0f);
    }
}
