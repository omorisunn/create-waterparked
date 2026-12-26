package net.omori_sunny.create_waterparked.mixin.client;

import dev.engine_room.flywheel.api.instance.Instance;
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flywheel 1.0.6 clears the donor's upload flag even if the destination filled up first.
 * Pages are homogeneous; marking one surviving tube segment requeues just that page. */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.indirect.IndirectInstancer$InstancePage", remap = false)
public abstract class SlideInstancePageMixin {
    @Shadow @Final private Instance[] instances;

    @Inject(method = "takeFrom", at = @At("TAIL"), require = 0, remap = false)
    private void waterparked$uploadRemainingShell(@Coerce Object donor, CallbackInfo ci) {
        for (Instance instance : ((SlideInstancePageMixin) donor).instances) {
            if (instance == null) continue;
            if (instance instanceof WaterslideTubeInstance) instance.setChanged();
            break;
        }
    }
}
