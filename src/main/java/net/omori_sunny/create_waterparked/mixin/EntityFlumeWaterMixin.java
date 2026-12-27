package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
import net.omori_sunny.create_waterparked.content.parkwork.FlumeWater;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityFlumeWaterMixin {
    @Shadow protected boolean wasTouchingWater;
    @Shadow(remap = false) protected Object2DoubleMap<FluidType> forgeFluidTypeHeight;
    @Shadow(remap = false) private FluidType forgeFluidTypeOnEyes;

    @ModifyExpressionValue(method = "updateSwimming", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;canStartSwimming()Z", remap = false))
    private boolean waterparked$flumeSwim(boolean vanilla) {
        return vanilla || FlumeWater.canStartSwimming((Entity) (Object) this);
    }

    // NeoForge clears and rebuilds this map each tick, before vanilla chooses travel and jump physics.
    @Inject(method = "updateFluidHeightAndDoFluidPushing()V", at = @At("TAIL"), remap = false)
    private void waterparked$flumeHeight(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        AABB water = FlumeWater.contact(self);
        if (water == null) return;
        FluidType type = NeoForgeMod.WATER_TYPE.value();
        double height = water.maxY - self.getBoundingBox().minY;
        forgeFluidTypeHeight.put(type, Math.max(height, forgeFluidTypeHeight.getDouble(type)));
        FlumeWater.touch(self, water, !wasTouchingWater, 0);
        wasTouchingWater = true; // Our splash is at the actual fill height, not the top of the block.
    }

    @Inject(method = "updateFluidOnEyes", at = @At("TAIL"))
    private void waterparked$flumeEyes(CallbackInfo ci) {
        if (!wasTouchingWater) return;
        Entity self = (Entity) (Object) this;
        AABB water = FlumeWater.contact(self);
        if (water != null && water.contains(self.getX(), self.getEyeY(), self.getZ()))
            forgeFluidTypeOnEyes = NeoForgeMod.WATER_TYPE.value();
    }

    // Fast falls can cross the whole water column between base ticks. Sample the collision-resolved
    // position before checkFallDamage; do not move the entity again or send corrective velocities.
    @Inject(method = "move", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/entity/Entity;checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V"))
    private void waterparked$beforeLanding(MoverType type, Vec3 movement, CallbackInfo ci) {
        if (wasTouchingWater || movement.y >= 0) return;
        Entity self = (Entity) (Object) this;
        AABB water = FlumeWater.contact(self);
        if (water == null) return;
        FlumeWater.touch(self, water, true, movement.y);
        wasTouchingWater = true;
    }
}
