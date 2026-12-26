package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout;
import net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeModeTabWaterparkedLayoutMixin {
    // Vanilla then rebuilds *both* the menu and SessionSearchTrees, including while open.
    @Inject(method = "tryRebuildTabContents", at = @At("HEAD"))
    private void waterparked$checkSeason(CallbackInfoReturnable<Boolean> cir) {
        if (CoasterCreativeTabIntegration.needsRebuild()) {
            CreativeModeTabsCacheAccessor.waterparked$setCachedParameters(null);
        }
    }

    // Banner spacers belong to the menu, not the shared catalog consumed by JEI and search trees.
    @WrapOperation(method = {"selectTab", "tryRefreshInvalidatedTabs", "refreshSearchResults"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/CreativeModeTab;getDisplayItems()Ljava/util/Collection;"))
    private Collection<ItemStack> waterparked$layoutSimulatedCoastersTab(CreativeModeTab tab,
            Operation<Collection<ItemStack>> original) {
        Collection<ItemStack> items = original.call(tab);
        return WaterparkedCreativeTabLayout.isSimulatedCoastersTab(tab)
            ? WaterparkedCreativeTabLayout.arrange(items, CoasterCreativeTabIntegration.builtWithBlade()) : items;
    }
}
