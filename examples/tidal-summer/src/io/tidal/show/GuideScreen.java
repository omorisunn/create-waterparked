package io.tidal.show;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Opened explicitly by /tidal guide. Nothing is drawn over the take. */
final class GuideScreen extends Screen {
    private static final int PAPER = 0xfff8f4e8;
    private static final int FOAM = 0xff92e2df;
    private static final int GOLD = 0xffffd489;
    private static final int RULE = 0xff317789;

    GuideScreen() {
        super(label("title"));
    }

    private static Component label(String key) {
        return Component.translatable("screen.tidalshow.guide." + key);
    }

    @Override protected void init() {
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose())
            .bounds(width / 2 - 60, height / 2 + 87, 120, 20).build());
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tick) {
        super.render(g, mouseX, mouseY, tick);
        int x = width / 2, y = height / 2;
        int edge = Math.min(160, x - 7), left = x - edge + 14;
        g.fill(x - edge, y - 108, x + edge, y + 81, 0xf50e2530);
        g.fill(x - edge, y - 108, x + edge, y - 106, 0xffefb766);
        g.drawCenteredString(font, title, x, y - 98, GOLD);
        g.drawString(font, label("door"), left, y - 80, PAPER);
        g.drawString(font, label("start"), left, y - 67, PAPER);
        g.drawString(font, label("look"), left, y - 54, PAPER);
        g.fill(left, y - 41, x + edge - 14, y - 40, RULE);
        row(g, left, y - 34, "camera on", "auto");
        row(g, left, y - 21, "camera off", "manual");
        row(g, left, y - 8, "reset", "reset");
        row(g, left, y + 5, "free", "free");
        g.drawString(font, label("inventory"), left, y + 18, PAPER);
        g.fill(left, y + 31, x + edge - 14, y + 32, RULE);
        row(g, left, y + 38, "train", "train");
        row(g, left, y + 51, "sky", "sky");
        g.drawString(font, label("gate"), left, y + 65, GOLD);
    }

    private void row(GuiGraphics g, int x, int y, String action, String hint) {
        g.drawString(font, "/tidal " + action, x, y, FOAM);
        g.drawString(font, label(hint), x + 111, y, PAPER);
    }
}
