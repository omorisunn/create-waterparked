package net.omori_sunny.create_waterparked.mixin;

import com.simibubi.create.content.kinetics.belt.BeltBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.omori_sunny.create_waterparked.content.roller.BoatDeckInteraction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BeltBlock.class)
public abstract class BeltBlockBoatRideMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void waterparked$boatBeltInteraction(
        ItemStack stack, BlockState state, Level level, BlockPos pos,
        Player player, InteractionHand hand, BlockHitResult hit,
        CallbackInfoReturnable<ItemInteractionResult> cir
    ) {
        if (stack.isEmpty() && hand == InteractionHand.MAIN_HAND && BoatDeckInteraction.takeBelt(level, pos, player)) {
            cir.setReturnValue(ItemInteractionResult.SUCCESS);
        }
    }
}
