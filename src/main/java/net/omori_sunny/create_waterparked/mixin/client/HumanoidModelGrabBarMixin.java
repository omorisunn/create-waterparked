package net.omori_sunny.create_waterparked.mixin.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.omori_sunny.create_waterparked.client.SpringboardPoses;
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public abstract class HumanoidModelGrabBarMixin {
    @Unique private float waterparked$bodyZBase;
    @Unique private float waterparked$headZBase;
    @Unique private boolean waterparked$posed;

    // The model is shared. Vanilla resets the other pivots in setupAnim,
    // but leaves these two depths untouched for the next player.
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void waterparked$restoreDepth(LivingEntity entity, float walk, float speed, float age,
                                          float lookYaw, float pitch, CallbackInfo ci) {
        if (!waterparked$posed) return;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        model.body.z = waterparked$bodyZBase;
        model.head.z = model.hat.z = waterparked$headZBase;
        waterparked$posed = false;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void waterparked$grabBarPose(LivingEntity entity, float walk, float speed, float age,
                                        float lookYaw, float pitch, CallbackInfo ci) {
        if (!(entity instanceof Player player)) return;
        float partial = Mth.clamp(age - player.tickCount, 0f, 1f);
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        waterparked$bodyZBase = model.body.z;
        waterparked$headZBase = model.head.z;
        waterparked$posed = GrabBarHoldClient.applyPose(player, model, partial)
            || SpringboardPoses.apply(player, model, partial);
    }
}
