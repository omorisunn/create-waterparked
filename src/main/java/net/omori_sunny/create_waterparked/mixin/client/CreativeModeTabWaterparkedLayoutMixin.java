package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.omori_sunny.create_waterparked.client.creative.CreativeVariantPopup;
import net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration;
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeModeTabWaterparkedLayoutMixin
        extends EffectRenderingInventoryScreen<CreativeModeInventoryScreen.ItemPickerMenu> {
    @Shadow private static CreativeModeTab selectedTab;
    @Unique private final CreativeVariantPopup waterparked$variants = new CreativeVariantPopup();
    @Unique private int waterparked$pressedButton = -1;

    protected CreativeModeTabWaterparkedLayoutMixin(CreativeModeInventoryScreen.ItemPickerMenu menu,
                                                   Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    // Vanilla then rebuilds *both* the menu and SessionSearchTrees, including while open.
    @Inject(method = "tryRebuildTabContents", at = @At("HEAD"))
    private void waterparked$checkSeason(CallbackInfoReturnable<Boolean> cir) {
        if (CoasterCreativeTabIntegration.needsRebuild()) {
            CreativeModeTabsCacheAccessor.waterparked$setCachedParameters(null);
        }
    }

    @Inject(method = {"selectTab", "refreshSearchResults"}, at = @At("HEAD"))
    private void waterparked$resetVariants(CallbackInfo ci) {
        waterparked$variants.reset();
        waterparked$pressedButton = -1;
    }

    // Collapse before padding the rows. The shared catalog consumed by JEI and search stays intact.
    @WrapOperation(method = {"selectTab", "tryRefreshInvalidatedTabs", "refreshSearchResults"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/CreativeModeTab;getDisplayItems()Ljava/util/Collection;"))
    private Collection<ItemStack> waterparked$layoutSimulatedCoastersTab(CreativeModeTab tab,
            Operation<Collection<ItemStack>> original) {
        Collection<ItemStack> items = original.call(tab);
        if (tab != selectedTab || !WaterparkedCreativeTabLayout.isSimulatedCoastersTab(tab)) return items;
        return WaterparkedCreativeTabLayout.arrange(waterparked$variants.compact(items),
            CoasterCreativeTabIntegration.builtWithBlade());
    }

    @Inject(method = "renderLabels", at = @At("TAIL"))
    private void waterparked$drawVariants(GuiGraphics graphics, int mouseX, int mouseY, CallbackInfo ci) {
        hoveredSlot = waterparked$variants.render(graphics, menu, hoveredSlot,
            mouseX - leftPos, mouseY - topPos, topPos);
    }

    @ModifyArg(method = "render", index = 2, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen;renderTooltip(Lnet/minecraft/client/gui/GuiGraphics;II)V"))
    private int waterparked$tooltipBelowVariants(int y) {
        return waterparked$variants.tooltipY(y, topPos);
    }

    @Inject(method = "checkTabHovering", at = @At("HEAD"), cancellable = true)
    private void waterparked$coverTabTooltip(GuiGraphics graphics, CreativeModeTab tab, int x, int y,
                                            CallbackInfoReturnable<Boolean> cir) {
        if (waterparked$variants.covers(x - leftPos, y - topPos)) cir.setReturnValue(false);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"))
    private void waterparked$closeOnScroll(CallbackInfoReturnable<Boolean> cir) {
        waterparked$variants.close();
    }

    // A top-row palette may cover other tabs. Handle both edges before vanilla visits those tabs.
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void waterparked$pickVariant(double mx, double my, int button, CallbackInfoReturnable<Boolean> cir) {
        int x = (int) mx - leftPos, y = (int) my - topPos;
        if (!waterparked$variants.covers(x, y)) return;
        waterparked$pressedButton = button;
        cir.setReturnValue(true);
        Slot slot = waterparked$variants.optionAt(x, y);
        if (slot == null) return;
        var key = InputConstants.Type.MOUSE.getOrCreate(button);
        var options = minecraft.options;
        if (options.keyPickItem.isActiveAndMatches(key)) {
            slotClicked(slot, slot.index, button, ClickType.CLONE);
        } else if (button == 0 || button == 1) {
            slotClicked(slot, slot.index, button, hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP);
        } else if (options.keySwapOffhand.matchesMouse(button)) {
            slotClicked(slot, slot.index, 40, ClickType.SWAP);
        } else {
            for (int i = 0; i < options.keyHotbarSlots.length; i++) {
                if (options.keyHotbarSlots[i].matchesMouse(button)) {
                    slotClicked(slot, slot.index, i, ClickType.SWAP);
                    break;
                }
            }
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void waterparked$releaseVariant(double mx, double my, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button != waterparked$pressedButton) return;
        waterparked$pressedButton = -1;
        cir.setReturnValue(true);
    }
}
