package net.omori_sunny.create_waterparked.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.omori_sunny.create_waterparked.client.portal.PortalActors;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.client.EntitySlideClientSessions;
import net.omori_sunny.create_waterparked.client.BoatRideClient;
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// per-frame pose correction onto the interpolated slide trajectory
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherSlideMixin {

    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void waterparked$portalVisibility(Entity entity, Frustum frustum, double x, double y, double z,
                                                CallbackInfoReturnable<Boolean> cir) {
        boolean original = cir.getReturnValueZ();
        boolean visible = PortalActors.visible(entity, frustum, original);
        if (original != visible) cir.setReturnValue(visible);
    }

    @Inject(
        method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            shift = At.Shift.BEFORE
        )
    )
    private <E extends Entity> void waterparked$applySlidePose(
        E entity, double x, double y, double z, float entityYaw, float partialTicks,
        PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci
    ) {
        EntitySlideClientSessions.Pose pose = PortalActors.pose(entity, partialTicks);
        if (pose == null) {
            // riders of a sliding boat follow its smoothed pose, their own
            // positions only step at packet rate
            Entity vehicle = entity.getVehicle();
            if (vehicle instanceof InflatableBoat1x2Entity boat) {
                Vec3 delta = BoatRideClient.renderDelta(boat, entity, partialTicks);
                poseStack.translate(delta.x, delta.y, delta.z);
                return;
            }
            if (vehicle == null || entity instanceof net.minecraft.client.player.LocalPlayer) return;
            EntitySlideClientSessions.Pose vehiclePose =
                PortalActors.pose(vehicle, partialTicks);
            if (vehiclePose == null) return;
            Vec3 seatOffset = new Vec3(0.0, 0.125, 0.0).yRot(
                -vehicle.getYRot() * ((float) Math.PI / 180f));
            Vec3 target = vehiclePose.getPosition()
                .add(0.0, -EntitySlideClientSessions.INSTANCE.feetOffsetY(vehicle), 0.0)
                .add(seatOffset)
                .subtract(entity.getVehicleAttachmentPoint(vehicle));
            Vec3 current = PortalActors.anchor(entity, partialTicks);
            poseStack.translate(target.x - current.x, target.y - current.y, target.z - current.z);
            return;
        }

        // the dispatcher anchored at the interpolated packet position; move
        // the anchor onto the sample (feet for the renderer); the delta is
        // camera independent
        double feetOffset = EntitySlideClientSessions.INSTANCE.feetOffsetY(entity);
        Vec3 target = pose.getPosition().add(0.0, -feetOffset, 0.0);
        Vec3 current = PortalActors.anchor(entity, partialTicks);
        poseStack.translate(target.x - current.x, target.y - current.y, target.z - current.z);

        if (entity instanceof InflatableBoat1x2Entity) return;
        // rotate the residual yaw/pitch onto the tangent, about the new anchor
        float targetYaw = EntitySlideClientSessions.INSTANCE.yawOf(pose.getTangent());
        float targetPitch = EntitySlideClientSessions.INSTANCE.pitchOf(pose.getTangent());
        float lerpedYaw = entity instanceof net.minecraft.world.entity.LivingEntity living
            ? Mth.rotLerp(partialTicks, living.yBodyRotO, living.yBodyRot)
            : Mth.rotLerp(partialTicks, entity.yRotO, entity.getYRot());
        float lerpedPitch = Mth.lerp(partialTicks, entity.xRotO, entity.getXRot());
        float dYaw = Mth.wrapDegrees(targetYaw - lerpedYaw);
        float dPitch = Mth.wrapDegrees(targetPitch - lerpedPitch);
        // LivingEntityRenderer uses 180 - bodyYaw at this point in the stack.
        if (Math.abs(dYaw) > 0.01f) poseStack.mulPose(Axis.YP.rotationDegrees(
            entity instanceof net.minecraft.world.entity.LivingEntity ? -dYaw : dYaw));
        if (Math.abs(dPitch) > 0.01f) poseStack.mulPose(Axis.XP.rotationDegrees(-dPitch));
    }
}
