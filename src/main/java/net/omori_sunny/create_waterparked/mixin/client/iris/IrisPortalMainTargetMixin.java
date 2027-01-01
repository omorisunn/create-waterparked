package net.omori_sunny.create_waterparked.mixin.client.iris;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.irisshaders.iris.Iris;
import net.omori_sunny.create_waterparked.client.portal.PortalIris;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Veil redirects a wrapped main target at HEAD, cancelling bindWrite before
 * Iris's normal RETURN hook. After a shadow pass that leaves world geometry
 * on vanilla shaders, whose colour output is overwritten by Iris's final pass.
 * Wrap the completed call so Veil's early return also reports the binding.
 */
@Mixin(RenderTarget.class)
public abstract class IrisPortalMainTargetMixin {
    @WrapMethod(method = "bindWrite(Z)V")
    private void waterparked$bindPortalMainTarget(boolean viewport, Operation<Void> original) {
        original.call(viewport);
        if (!PortalIris.getWrappedMain().matches(this)) return;
        var pipeline = Iris.getPipelineManager().getPipelineNullable();
        if (pipeline != null) pipeline.setIsMainBound(true);
    }
}
