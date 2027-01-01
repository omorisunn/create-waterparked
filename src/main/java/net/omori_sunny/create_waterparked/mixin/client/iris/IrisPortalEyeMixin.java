package net.omori_sunny.create_waterparked.mixin.client.iris;

import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Iris otherwise looks up the player's eye even for a Veil perspective.
 * Keep the shadow origin and camera uniforms in the same frame as the terrain. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.CameraUniforms", remap = false)
public abstract class IrisPortalEyeMixin {
    @Inject(method = "getUnshiftedCameraPosition()Lorg/joml/Vector3d;", at = @At("HEAD"),
        cancellable = true, require = 0)
    private static void waterparked$portalEye(CallbackInfoReturnable<Vector3d> cir) {
        Vec3 eye = PortalRenderer.getVirtualEye();
        if (eye != null) cir.setReturnValue(new Vector3d(eye.x, eye.y, eye.z));
    }
}
