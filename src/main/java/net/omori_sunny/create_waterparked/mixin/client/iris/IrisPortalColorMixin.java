package net.omori_sunny.create_waterparked.mixin.client.iris;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** The driver may recycle the numeric texture name while Iris's output
 * framebuffer still points at the old object. Use the same generation
 * for the comparison and the assignment inside the final colour pass. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.FinalPassRenderer", remap = false)
public abstract class IrisPortalColorMixin {
    @ModifyExpressionValue(method = "renderFinalPass()V", at = @At(value = "INVOKE",
        target = "Lnet/irisshaders/iris/targets/Blaze3dRenderTargetExt;iris$getColorBufferVersion()I"),
        require = 0)
    private int waterparked$perspectiveColor(int version) {
        return PortalRenderer.getVirtualEye() == null ? version : PortalRenderer.getTargetVersion();
    }
}
