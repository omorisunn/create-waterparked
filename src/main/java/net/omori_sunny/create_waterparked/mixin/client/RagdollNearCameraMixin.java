package net.omori_sunny.create_waterparked.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.omori_sunny.create_waterparked.client.ParkRideHints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.leo.sableplayerragdoll.neoforge.client.RagdollPartBlockEntityRenderer", remap = false)
public abstract class RagdollNearCameraMixin {
    @Inject(method = "render(Ldev/leo/sableplayerragdoll/block/entity/RagdollPartBlockEntity;F"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void waterparked$nearCamera(@Coerce BlockEntity part, float partial, PoseStack stack,
            MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (ParkRideHints.hidePart(part, partial)) ci.cancel();
    }
}
