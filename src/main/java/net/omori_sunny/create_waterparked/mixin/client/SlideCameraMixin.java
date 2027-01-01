package net.omori_sunny.create_waterparked.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.client.SlideCameraHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform;
import org.joml.Vector3f;

/** ComputeCameraAngles fires before vanilla writes the eye. Adjust the main
 * rider camera after that write, leaving the ordinary zoom collision test in place. */
@Mixin(value = Camera.class, priority = 1100)
public abstract class SlideCameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow private float xRot;
    @Shadow private float yRot;
    @Shadow private float roll;
    @Unique private Vec3 waterparked$pivot;

    @Inject(method = "setup", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void waterparked$positionRideEye(BlockGetter level, Entity entity, boolean detached,
                                            boolean mirrored, float pt, CallbackInfo ci) {
        Camera camera = (Camera) (Object) this;
        Vec3 eye = SlideCameraHandler.rideEye(camera);
        waterparked$pivot = detached ? eye : null;
        if (eye != null) setPosition(eye);
    }

    // Both vanilla and Sable compute their own zoom from eight corner rays.
    // Split only the rays that cross a portal. Keep the actual zoom from each
    // caller, including the scroll factor, the moving plot and its exclusions.
    @WrapOperation(method = {"getMaxZoom", "sable$clampZoom"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/BlockGetter;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"),
        require = 0)
    private BlockHitResult waterparked$clipThroughSlide(BlockGetter level, ClipContext ray,
                                                         Operation<BlockHitResult> original) {
        if (waterparked$pivot == null) return original.call(level, ray);
        Camera camera = (Camera) (Object) this;
        Vec3 pivot = waterparked$pivot = camera.getPosition();
        Vec3 travel = ray.getTo().subtract(ray.getFrom());
        PortalTransform tx = PortalRenderer.INSTANCE.between(pivot, pivot.add(travel));
        if (tx == null) return original.call(level, ray);
        double fraction = -tx.getFrom().depth(ray.getFrom()) / tx.getFrom().getNormal().dot(travel);
        Vec3 cut = ray.getFrom().lerp(ray.getTo(), Mth.clamp(fraction, 0.0, 1.0));
        if (fraction > 0) {
            BlockHitResult near = original.call(level, waterparked$leg(camera, ray, ray.getFrom(), cut));
            if (near.getType() != HitResult.Type.MISS || fraction >= 1) return near;
        }
        BlockHitResult far = original.call(level, waterparked$leg(camera, ray, tx.point(cut), tx.point(ray.getTo())));
        if (far.getType() == HitResult.Type.MISS) return far;
        return new BlockHitResult(tx.inverse().point(far.getLocation()), far.getDirection(), far.getBlockPos(), far.isInside());
    }

    @Unique
    private static ClipContext waterparked$leg(Camera camera, ClipContext original, Vec3 a, Vec3 b) {
        ClipContext next = new ClipContext(a, b, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, camera.getEntity());
        if (original instanceof ClipContextExtension src && next instanceof ClipContextExtension dst) {
            dst.sable$setIgnoredSubLevel(src.sable$getIgnoredSubLevel());
            dst.sable$setSubLevelIgnoring(src.sable$getSubLevelIgnoring());
            dst.sable$setIgnoreMainLevel(src.sable$isIgnoreMainLevel());
            dst.sable$setDoNotProject(src.sable$doNotProject());
        }
        return next;
    }

    // Run after SPR anchors the first-person eye on the head at TAIL.
    @Inject(method = "setup", at = @At("RETURN"), order = 1200)
    private void waterparked$followDetachedEye(BlockGetter level, Entity entity, boolean detached,
                                              boolean mirrored, float pt, CallbackInfo ci) {
        Vec3 pivot = waterparked$pivot;
        waterparked$pivot = null;
        Vec3 moved = SlideCameraHandler.finalEye((Camera) (Object) this, pivot);
        if (moved == null) return;
        Vector3f angles = ((Camera) (Object) this).rotation().getEulerAnglesYXZ(new Vector3f());
        yRot = -180.0F - (float) Math.toDegrees(angles.y);
        xRot = -(float) Math.toDegrees(angles.x);
        roll = -(float) Math.toDegrees(angles.z);
        setPosition(moved);
    }
}
