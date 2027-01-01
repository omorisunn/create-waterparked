package net.omori_sunny.create_waterparked.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.omori_sunny.create_waterparked.client.SlideReplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The replay's remote player's walk distance comes from network corrections.
 * Do not apply that second camera motion over an actual recorded ride. */
@Mixin(GameRenderer.class)
public abstract class ReplayViewBobMixin {
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void waterparked$keepRecordedEye(PoseStack pose, float partialTick, CallbackInfo ci) {
        if (SlideReplay.hasRecordedEye()) ci.cancel();
    }
}
