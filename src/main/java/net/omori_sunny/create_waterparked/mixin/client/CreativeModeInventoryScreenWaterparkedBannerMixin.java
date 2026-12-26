package net.omori_sunny.create_waterparked.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.CreativeModeTab;
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// draw the Waterparked banner inside the Simulated Coasters tab
@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeModeInventoryScreenWaterparkedBannerMixin {

    private static final int BANNER_X = 8;
    private static final int BANNER_TOP = 17;
    private static final int BANNER_HEIGHT = 18;
    private static final int BANNER_WIDTH = 162;
    private static final int VISIBLE_ROWS = 5;

    @Shadow
    private static CreativeModeTab selectedTab;

    @Shadow
    private float scrollOffs;

    // Render beneath slots and tooltips; follow the same rounded top row as ItemPickerMenu.scrollTo.
    @Inject(method = "renderBg", at = @At("TAIL"))
    private void waterparked$renderBanner(
        GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY, CallbackInfo ci
    ) {
        if (!WaterparkedCreativeTabLayout.isSimulatedCoastersTab(selectedTab)) return;

        var menu = ((CreativeModeInventoryScreen) (Object) this).getMenu();
        int maxScrollRows = Mth.positiveCeilDiv(menu.items.size(), 9) - VISIBLE_ROWS;
        int topRow = Math.max(0, (int) ((double) (scrollOffs * maxScrollRows) + 0.5D));
        AbstractContainerScreenAccessor screen = (AbstractContainerScreenAccessor) this;
        int leftPos = screen.create_waterparked$getLeftPos();
        int topPos = screen.create_waterparked$getTopPos();

        int x = leftPos + BANNER_X;
        Font font = Minecraft.getInstance().font;
        banners: for (var entry : WaterparkedCreativeTabLayout.bannerRows(menu.items).entrySet()) {
            int row = entry.getValue() - topRow;
            if (row < 0 || row >= VISIBLE_ROWS) continue;
            for (int col = 0; col < 9; col++) {
                if (menu.getSlot(row * 9 + col).hasItem()) continue banners;
            }
            int y = topPos + BANNER_TOP + row * BANNER_HEIGHT;
            var section = entry.getKey();
            var sprite = ResourceLocation.fromNamespaceAndPath("create_waterparked", section.getSprite());
            guiGraphics.blitSprite(sprite, x, y, BANNER_WIDTH, BANNER_HEIGHT);
            var title = font.substrByWidth(Component.translatable(section.getLabel()), BANNER_WIDTH - 12);
            guiGraphics.fill(x + 2, y + 2, x + 10 + font.width(title), y + 16, 0xBB001E3C);
            guiGraphics.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(title),
                x + 5, y + 5, 0xFFFFFFFF, true);
        }
    }
}
