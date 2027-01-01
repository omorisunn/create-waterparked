package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerEntity.class)
public abstract class SlideCarrierSpawnMixin {
    @Shadow @Final private Entity entity;

    // Create encodes ControllerRelative against the current block position. When
    // a rider starts tracking a moving piston, vanilla's spawn base can still
    // be at its previous update. Combining those two positions makes Create
    // look up the wrong controller and discard the entire assembly on tick one.
    // Controlled contraptions ignore vanilla lerpTo and follow their controller.
    // Leave the tracker's delta codec and all ordinary entity packets untouched.
    @ModifyReturnValue(method = "getPositionBase", at = @At("RETURN"))
    private Vec3 waterparked$slideCarrierSpawnBase(Vec3 base) {
        if (entity instanceof ControlledContraptionEntity carrier && !base.equals(carrier.position())
            && ContraptionSlideSpaces.INSTANCE.carriesSlides(carrier)) {
            return carrier.position();
        }
        return base;
    }
}
