package com.blockphone.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** First version of the laptop: a desktop with a taskbar, a calculator and games. */
public class LaptopScreen extends Screen {
    private boolean calculator;
    private String shown = "0";
    private double stored;
    private char op;
    private boolean fresh = true;

    public LaptopScreen() { super(Component.literal("Laptop")); }

    @Override
    protected void init() {
        int x = width / 2 - 140, y = height / 2 - 90;
        add("Games", x + 10, y + 12, 70, () -> ClientPhone.openDemo());
        add("Calculator", x + 10, y + 36, 70, () -> { calculator = !calculator; rebuildWidgets(); });
        add("Shut Down", x + 4, y + 162, 70, this::onClose);
        if (!calculator) return;
        String keys = "789/456*123-C0=+";
        for (int i = 0; i < keys.length(); i++) {
            char k = keys.charAt(i);
            add(String.valueOf(k), x + 120 + i % 4 * 30, y + 50 + i / 4 * 24, 28, () -> press(k));
        }
    }

    private void add(String label, int x, int y, int w, Runnable run) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> run.run()).bounds(x, y, w, 20).build());
    }

    private void press(char k) {
        if (Character.isDigit(k)) {
            if (fresh) shown = "";
            if (shown.length() < 12) shown += k;
            fresh = false;
        } else if (k == 'C') {
            shown = "0"; op = 0; fresh = true;
        } else {
            double value = shown.equals("Error") ? 0 : Double.parseDouble(shown);
            if (op != 0 && !fresh) {
                value = op == '+' ? stored + value : op == '-' ? stored - value : op == '*' ? stored * value : stored / value;
                shown = !Double.isFinite(value) ? "Error"
                        : value == Math.rint(value) && Math.abs(value) < 1e12 ? String.valueOf((long) value) : String.valueOf(value);
            }
            stored = Double.isFinite(value) ? value : 0;
            op = k == '=' ? 0 : k;
            fresh = true;
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        int x = width / 2 - 140, y = height / 2 - 90;
        g.fill(x - 8, y - 8, x + 288, y + 196, 0xFF9AA0A8);       // metal case
        g.fill(x, y, x + 280, y + 184, 0xFF1F4E8C);               // desktop
        g.fill(x, y + 158, x + 280, y + 184, 0xFF14202E);         // taskbar
        long time = minecraft.level.getDayTime() + 6000;
        g.drawString(font, String.format("%02d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000), x + 244, y + 168, 0xFFFFFF);
        if (calculator) {
            g.fill(x + 112, y + 14, x + 244, y + 150, 0xFFE8E8EC); // window
            g.drawString(font, "Calculator", x + 118, y + 18, 0x333333, false);
            g.fill(x + 118, y + 30, x + 238, y + 45, 0xFFFFFFFF);
            g.drawString(font, shown, x + 234 - font.width(shown), y + 34, 0x000000, false);
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
