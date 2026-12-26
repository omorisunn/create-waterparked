package net.omori_sunny.create_waterparked.mixin.client;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CreativeModeTabs.class)
public interface CreativeModeTabsCacheAccessor {
    @Accessor("CACHED_PARAMETERS")
    static void waterparked$setCachedParameters(CreativeModeTab.ItemDisplayParameters parameters) {
        throw new AssertionError("Mixin accessor not transformed");
    }
}
