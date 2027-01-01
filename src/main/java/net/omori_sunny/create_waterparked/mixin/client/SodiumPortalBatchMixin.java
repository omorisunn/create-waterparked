package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Veil swaps the visible sections. Leave Sodium's regular and shadow
 * commands alone. A region submits its draw before the next one fills,
 * so one scratch batch serves every region and pass of a secondary view. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class SodiumPortalBatchMixin {
    @Unique private MultiDrawBatch waterparked$portalBatch;

    @ModifyExpressionValue(method = "render", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"))
    private MultiDrawBatch waterparked$beginPortalBatch(MultiDrawBatch batch) {
        if (PortalRenderer.getVirtualEye() == null) return batch;
        if (waterparked$portalBatch == null) {
            // Match RenderRegion.getCachedBatch, including the trailing slot
            // used by the branchless index writer when the region is full.
            waterparked$portalBatch = new MultiDrawBatch(RenderRegion.REGION_SIZE * ModelQuadFacing.COUNT + 1);
        }
        waterparked$portalBatch.clear();
        return waterparked$portalBatch;
    }

    @Inject(method = "delete", at = @At("HEAD"), require = 0)
    private void waterparked$releasePortalBatch(CallbackInfo ci) {
        if (waterparked$portalBatch != null) {
            waterparked$portalBatch.delete();
            waterparked$portalBatch = null;
        }
    }
}
