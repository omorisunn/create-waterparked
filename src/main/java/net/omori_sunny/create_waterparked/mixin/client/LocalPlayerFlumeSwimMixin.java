package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.LocalPlayer;
import net.omori_sunny.create_waterparked.content.parkwork.FlumeWater;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the sprint key's water check aligned with the shared swimming pose check. */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerFlumeSwimMixin {
    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/player/LocalPlayer;canStartSwimming()Z", remap = false))
    private boolean waterparked$flumeSprint(boolean vanilla) {
        return vanilla || FlumeWater.canStartSwimming((LocalPlayer) (Object) this);
    }
}
