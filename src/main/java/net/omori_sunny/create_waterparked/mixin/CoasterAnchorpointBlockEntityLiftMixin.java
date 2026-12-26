package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// A preview uses the same base and normal as the stored slide, including legacy lines.
@Mixin(CoasterAnchorpointBlockEntity.class)
public abstract class CoasterAnchorpointBlockEntityLiftMixin {

    // CCS reads HLo/HHi for every material, but skips writing them on slides. Both the
    // client edit stamp and restored curves must see the same lengths as the server.
    @WrapOperation(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z"))
    private boolean waterslide$saveHandleLengths(ResourceLocation self, Object other, Operation<Boolean> original) {
        return ((Object) this instanceof WaterslideAnchorBlockEntity && WaterslideTrackMaterials.isCoasterOrWaterslideEquals(self, other))
            || original.call(self, other);
    }

    @Inject(method = "worldCenter(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"), cancellable = true)
    private static void waterslide$center(Level level, BlockPos pos, CallbackInfoReturnable<Vec3> cir) {
        if (level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be) {
            cir.setReturnValue(be.resolvedSlideCenter(be.rawSlideLift()));
        }
    }

    @Inject(
        method = "worldCenterWithLift(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;F)Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$liftCenter(
        Level level,
        BlockPos pos,
        float lift,
        CallbackInfoReturnable<Vec3> cir
    ) {
        if (level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be) {
            cir.setReturnValue(be.resolvedSlideCenter(lift));
        }
    }
}
