package net.omori_sunny.create_waterparked.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock;
import net.omori_sunny.create_waterparked.content.roller.RollerMotion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// vanilla looks a full half block below the feet, so the friction of our 3/16 deck plate was never queried
@Mixin(Entity.class)
public abstract class EntityRollerDeckFrictionMixin implements RollerMotion.Access {

    @Unique private RollerMotion waterparked$contact;

    @Override
    public RollerMotion waterparked$rollerMotion() {
        if (waterparked$contact == null) waterparked$contact = new RollerMotion();
        return waterparked$contact;
    }

    // Compose before vanilla and Sable collide, not in a second move after networking.
    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true, index = 2)
    private Vec3 waterparked$rollerTravel(Vec3 movement, MoverType type) {
        if (waterparked$contact == null || type != MoverType.SELF) return movement;
        return waterparked$contact.move((Entity) (Object) this, movement);
    }

    @Inject(method = "getBlockPosBelowThatAffectsMyMovement", at = @At("RETURN"), cancellable = true)
    private void waterparked$deckFriction(CallbackInfoReturnable<BlockPos> cir) {
        Entity self = (Entity) (Object) this;
        Level level = self.level();
        BlockPos deck = cir.getReturnValue().above();
        if (!(level.getBlockState(deck).getBlock() instanceof RollerConveyorBlock))
            return;
        cir.setReturnValue(deck);
    }
}
