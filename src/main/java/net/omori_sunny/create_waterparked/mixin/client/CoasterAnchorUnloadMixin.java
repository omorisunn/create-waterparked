package net.omori_sunny.create_waterparked.mixin.client;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dev.silvergold.simulatedcoasters.track.anchor.AnchorPeerCurveClientIndex;
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On chunk unload Create skips remove(), Coasters' usual index cleanup. */
@Mixin(SmartBlockEntity.class)
public abstract class CoasterAnchorUnloadMixin {
    @Inject(method = "onChunkUnloaded", at = @At("TAIL"))
    private void waterparked$forgetUnloadedAnchor(CallbackInfo ci) {
        if ((Object) this instanceof CoasterAnchorpointBlockEntity anchor
                && anchor.getLevel() != null && anchor.getLevel().isClientSide()) {
            AnchorPeerCurveClientIndex.remove(anchor);
        }
    }
}
