package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstanceType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

import java.util.Collection;
import java.util.Map;

/** Flywheel 1.0.x submits ordinary translucent draws in the solid pass. Only change the
 * iteration used by that pass: pruning, culling, uploads and OIT use the original map. */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.indirect.IndirectDrawManager", remap = false)
public abstract class SlideLiquidDrawOrderMixin {
    @WrapOperation(method = "render", require = 0, remap = false,
        slice = @Slice(
            from = @At(value = "INVOKE", target = "Ldev/engine_room/flywheel/backend/engine/uniform/Uniforms;bindAll()V"),
            to = @At(value = "INVOKE", target = "Ldev/engine_room/flywheel/backend/engine/indirect/IndirectCullingGroup;submitSolid()V")),
        at = @At(value = "INVOKE", target = "Ljava/util/Map;values()Ljava/util/Collection;", ordinal = 0))
    private Collection<?> waterparked$liquidAfterShell(Map<?, ?> groups, Operation<Collection<?>> original) {
        return LiquidInstanceType.afterShell(groups, original.call(groups));
    }
}
