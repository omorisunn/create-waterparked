package net.omori_sunny.create_waterparked.mixin.client;

import dev.silvergold.simulatedcoasters.SimulatedCoasters;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.ItemStack;
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

// inject the blue section title and drop the tab name line for Waterparked items
@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeModeInventoryScreenWaterparkedTooltipMixin {
    @Inject(method = "getTooltipFromContainerItem", at = @At("RETURN"), cancellable = true)
    private void waterparked$sectionTooltip(ItemStack stack, CallbackInfoReturnable<List<Component>> cir) {
        // Hotbar and inventory slots can show the parent tab on any creative page.
        var group = WaterparkedCreativeTabLayout.sectionOf(stack);
        if (group == null) return;

        List<Component> tooltip = cir.getReturnValue();
        if (tooltip == null || tooltip.isEmpty()) return;
        Component sc = SimulatedCoasters.MAIN_CREATIVE_TAB.get().getDisplayName().copy().withStyle(ChatFormatting.BLUE);
        Component section = Component.translatable(group.getLabel()).withStyle(ChatFormatting.BLUE);
        List<Component> modified = new ArrayList<>(tooltip);
        modified.subList(1, modified.size()).removeIf(line -> line.equals(sc) || line.equals(section));
        modified.add(1, section);
        cir.setReturnValue(modified);
    }
}
