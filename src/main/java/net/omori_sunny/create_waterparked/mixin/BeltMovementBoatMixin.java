package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.BeltMovementHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BeltMovementHandler.class)
public abstract class BeltMovementBoatMixin {
    // At 2^23 and beyond Create's (block coordinate + .5f) rounds to an edge.
    // Preserve any other adjustments and restore just the missing half block.
    @ModifyVariable(method = "transportEntity", at = @At("STORE"), ordinal = 0)
    private static double waterparked$preciseRaftCentre(
        double offset, BeltBlockEntity belt, Entity entity, BeltMovementHandler.TransportedEntityInfo info,
        @Local BlockPos contact, @Local Direction.Axis axis, @Local float movementSpeed
    ) {
        if (!(entity instanceof InflatableBoat1x2Entity boat) || !waterparked$carryingRiders(boat))
            return offset;
        int across = axis == Direction.Axis.Z ? contact.getX() : contact.getZ();
        double distance = offset + ((across + .5) - (across + .5f));
        // Finish the last fraction of a pixel in one ordinary collision-checked
        // step. Otherwise the remaining drift can be too small for Entity.move
        // once a one-block hull reaches a one-block-wide doorway.
        if (distance != 0 && Math.abs(distance) < 1.0 / 1024) {
            float gain = Math.min(Math.abs(movementSpeed), .1f) * 4;
            if (Math.abs(distance) <= gain * .75)
                return distance / gain;
        }
        return distance;
    }

    // Create has assembled the travel and centring vectors here, but hasn't yet
    // changed the entity's step height. Cancel the whole move before that change.
    @Inject(method = "transportEntity", cancellable = true,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;maxUpStep()F"))
    private static void waterparked$checkRiderClearance(
        BeltBlockEntity belt, Entity entity, BeltMovementHandler.TransportedEntityInfo info,
        CallbackInfo ci, @Local(ordinal = 0) Vec3 movement
    ) {
        if (!(entity instanceof InflatableBoat1x2Entity boat) || !waterparked$carryingRiders(boat))
            return;
        if (!boat.allowBeltStep(movement))
            ci.cancel();
    }

    @Unique
    private static boolean waterparked$carryingRiders(InflatableBoat1x2Entity boat) {
        return boat.isVehicle() && !boat.level().isClientSide && boat.getSlidePose() == null && boat.getPose() != Pose.SITTING;
    }
}
