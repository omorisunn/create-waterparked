package net.omori_sunny.create_waterparked.mixin.client.iris;

import net.omori_sunny.create_waterparked.client.portal.PortalShaderProjection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Correct the expanded source once, before Iris and Colorwheel build
 * separate programs. Only in-memory GLSL is affected. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.preprocessor.JcppProcessor", remap = false)
public abstract class IrisPortalProjectionMixin {
    @ModifyVariable(method = "glslPreprocessSource", at = @At("HEAD"), index = 0, argsOnly = true, require = 0)
    private static String waterparked$obliqueDepth(String source) {
        return PortalShaderProjection.restore(source);
    }
}
