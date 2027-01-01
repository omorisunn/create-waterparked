package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.SectionPos;
import net.omori_sunny.create_waterparked.client.portal.PortalIris;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Start Veil's portal chunk search in the first section that survives the exit plane. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.viewport.Viewport", remap = false)
public abstract class SodiumPortalViewportMixin {
    @ModifyReturnValue(method = "getChunkCoord()Lnet/minecraft/core/SectionPos;", at = @At("RETURN"), require = 0)
    private SectionPos waterparked$portalSection(SectionPos original) {
        return PortalIris.searchOrigin(original);
    }
}
