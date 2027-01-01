package net.omori_sunny.create_waterparked.mixin.client;

import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Indirect culling projects a sphere assuming a centered, symmetric camera.
 * A cropped portal with an oblique near plane cannot use that depth test. */
@Pseudo
@Mixin(targets = {
    "dev.engine_room.flywheel.backend.engine.indirect.DepthPyramid",
    "dev.djefrey.colorwheel.indirect.ClrwlDepthPyramid"
}, remap = false)
public abstract class PortalDepthPyramidMixin {
    @ModifyArg(method = "bindForCull()V", require = 0, index = 0,
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;_bindTexture(I)V"))
    private int waterparked$portalDepth(int texture) {
        PortalRenderer.prepareDepthPyramid(texture);
        return texture;
    }
}
