package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.omori_sunny.create_waterparked.client.ReplayCarrierPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ClientSubLevel.class, remap = false)
public abstract class ReplayCarrierPoseMixin {
    // Both overloads may return Sable's cached partial tick without calling the other.
    @ModifyReturnValue(method = "renderPose()Ldev/ryanhcode/sable/companion/math/Pose3dc;",
        at = @At("RETURN"), require = 1)
    private Pose3dc waterparked$replayCarrier(Pose3dc original) {
        return ReplayCarrierPose.resolve((ClientSubLevel) (Object) this, original);
    }

    @ModifyReturnValue(method = "renderPose(F)Ldev/ryanhcode/sable/companion/math/Pose3dc;",
        at = @At("RETURN"), require = 1)
    private Pose3dc waterparked$replayCarrierAt(Pose3dc original) {
        return ReplayCarrierPose.resolve((ClientSubLevel) (Object) this, original);
    }
}
