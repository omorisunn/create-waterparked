package net.omori_sunny.create_waterparked.mixin.client.iris;

import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Veil wraps the main target without changing its Iris depth version. A
 * resized perspective therefore needs a separate generation to keep Iris
 * from rendering into the previous depth attachment. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.targets.RenderTargets", remap = false)
public abstract class IrisPortalTargetMixin {
    @ModifyVariable(method = "resizeIfNeeded(IIIILnet/irisshaders/iris/gl/texture/DepthBufferFormat;Lnet/irisshaders/iris/shaderpack/properties/PackDirectives;)Z",
        at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private int waterparked$perspectiveDepth(int version) {
        return PortalRenderer.getVirtualEye() == null ? version : PortalRenderer.getTargetVersion();
    }
}
