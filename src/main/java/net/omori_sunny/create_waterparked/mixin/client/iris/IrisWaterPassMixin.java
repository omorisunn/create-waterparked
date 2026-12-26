package net.omori_sunny.create_waterparked.mixin.client.iris;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Compatibility name for older mixin lists. Iris without Colorwheel uses the regular translucent
 * atlas material. Never re-enter the terrain renderer or modify another program's uniforms. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer", remap = false)
public abstract class IrisWaterPassMixin {}
