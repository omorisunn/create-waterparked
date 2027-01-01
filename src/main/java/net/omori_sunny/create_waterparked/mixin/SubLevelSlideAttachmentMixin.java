package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Attachment bindings store absolute anchor addresses. Rewrite them before read()
 * registers the moved hub, for both assembly into a plot and disassembly back out. */
@Mixin(SubLevelAssemblyHelper.class)
public abstract class SubLevelSlideAttachmentMixin {
    @WrapOperation(method = "moveBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/BlockEntity;loadWithComponents("
            + "Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V"))
    private static void waterparked$moveBinding(BlockEntity entity, CompoundTag tag,
            HolderLookup.Provider registries, Operation<Void> original, ServerLevel source,
            SubLevelAssemblyHelper.AssemblyTransform transform, Iterable<BlockPos> moved) {
        if (entity instanceof SlideAttachmentBlockEntity && tag.contains("CurveA", Tag.TAG_LONG)
                && tag.contains("CurveB", Tag.TAG_LONG)) {
            BlockPos a = BlockPos.of(tag.getLong("CurveA"));
            BlockPos b = BlockPos.of(tag.getLong("CurveB"));
            // Leaving a remote host or just one anchor behind must not silently
            // bind the attachment to a different curve near the destination.
            if (!a.equals(b) && com.google.common.collect.Iterables.contains(moved, a)
                    && com.google.common.collect.Iterables.contains(moved, b)) {
                tag.putLong("CurveA", transform.apply(a).asLong());
                tag.putLong("CurveB", transform.apply(b).asLong());
            }
        }
        original.call(entity, tag, registries);
    }
}
