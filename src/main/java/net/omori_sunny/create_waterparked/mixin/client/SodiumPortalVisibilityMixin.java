package net.omori_sunny.create_waterparked.mixin.client;

import net.omori_sunny.create_waterparked.client.portal.PortalIris;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium can repeat terrain traversal within a single Veil perspective when
 * a replay export waits for pending chunks. Each traversal replaces the list. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller", remap = false)
public abstract class SodiumPortalVisibilityMixin {
    @Inject(method = "findVisible", at = @At("HEAD"), require = 0)
    private void waterparked$beginPortalTraversal(CallbackInfo ci) {
        if (PortalRenderer.getVirtualEye() != null) PortalIris.beforeTerrainTraversal();
    }

    @Inject(method = "findVisible", at = @At("RETURN"), require = 0)
    private void waterparked$endPortalTraversal(CallbackInfo ci) {
        if (PortalRenderer.getVirtualEye() != null) PortalIris.afterTerrainTraversal();
    }
}
