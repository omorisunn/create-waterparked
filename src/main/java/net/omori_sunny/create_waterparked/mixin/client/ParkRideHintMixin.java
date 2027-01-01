package net.omori_sunny.create_waterparked.mixin.client;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.omori_sunny.create_waterparked.client.ParkRideHints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class ParkRideHintMixin {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void waterparked$hideMountHint(Component message, boolean animated, CallbackInfo ci) {
        if (message != null && message.getContents() instanceof TranslatableContents text
                && text.getKey().equals("mount.onboard") && ParkRideHints.onParkSeat()) {
            ci.cancel();
        }
    }
}
