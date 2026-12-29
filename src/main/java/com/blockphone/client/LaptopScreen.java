package com.blockphone.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** A laptop: menu bar, desktop icons, a dock and draggable windows. */
public class LaptopScreen extends Screen {
    private static final int W = 320, H = 200;
    private static final String[][] GAMES = {{"snake", "Snake"}, {"2048", "2048"}, {"chess", "Chess"},
            {"checkers", "Checkers"}, {"connect4", "Connect 4"}, {"tictactoe", "Tic-Tac-Toe"}};
    private record Hit(int x, int y, int w, int h, Runnable run) { }

    private final List<Hit> hits = new ArrayList<>();
    private GuiGraphics g;
    private float scale;
    private int left, top, mx, my, winX = 70, winY = 30;
    private double grabX = -1, grabY;
    private String window = "";
    private String shown = "0";
    private double stored;
    private char op;
    private boolean fresh = true;

    public LaptopScreen() { super(Component.literal("Laptop")); }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(graphics);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        super.render(graphics, mouseX, mouseY, partial);
        g = graphics;
        scale = Math.min((width - 20) / (W + 40f), (height - 10) / (H + 34f));
        left = (int) ((width - W * scale) / 2);
        top = (int) ((height - (H + 24) * scale) / 2 + 6 * scale);
        mx = (int) ((mouseX - left) / scale);
        my = (int) ((mouseY - top) / scale);
        hits.clear();
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1);

        // lid, camera dot and the aluminium base
        box(-7, -9, W + 14, H + 16, 0xFF0E0F12);
        g.fill(W / 2 - 1, -6, W / 2 + 1, -4, 0xFF3A4A5A);
        box(-20, H + 7, W + 40, 10, 0xFFB9BEC6);
        g.fill(W / 2 - 24, H + 7, W / 2 + 24, H + 10, 0xFF8D939C);

        g.fillGradient(0, 0, W, H, 0xFF2B5FA8, 0xFF7A3FA0); // wallpaper
        g.fill(0, 0, W, 11, 0xC0101418);                     // menu bar
        g.drawString(font, "BlockBook", 5, 2, 0xFFFFFF, false);
        long time = minecraft.level.getDayTime() + 6000;
        g.drawString(font, String.format("%02d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000), W - 32, 2, 0xFFFFFF, false);

        desktopIcon("2048", "Games", 10, 18, "games");
        desktopIcon("map", "About", 10, 56, "about");

        if (!window.isEmpty()) drawWindow();

        // dock
        box(W / 2 - 46, H - 32, 92, 29, 0x90FFFFFF);
        dockIcon("2048", W / 2 - 40, "games");
        dockIcon("settings", W / 2 - 11, "calculator");
        dockIcon("map", W / 2 + 18, "about");
        g.pose().popPose();
    }

    private void drawWindow() {
        int w = window.equals("calculator") ? 124 : 180, h = window.equals("calculator") ? 138 : 118;
        int x = winX, y = winY;
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        box(x + 2, y + 3, w, h, 0x60000000);
        box(x, y, w, h, 0xFFF2F2F5);
        g.fill(x + 1, y, x + w - 1, y + 14, 0xFFD8D8DE);
        box(x + 5, y + 4, 7, 7, 0xFFFF5F57);
        g.fill(x + 15, y + 4, x + 22, y + 11, 0xFFFEBC2E);
        g.fill(x + 25, y + 4, x + 32, y + 11, 0xFF28C840);
        String title = window.substring(0, 1).toUpperCase() + window.substring(1);
        g.drawString(font, title, x + (w - font.width(title)) / 2, y + 3, 0x333333, false);
        hit(x, y, w, h, () -> { }); // clicks do not fall through the window
        hit(x + 3, y + 2, 11, 11, () -> window = "");

        if (window.equals("games")) {
            for (int i = 0; i < GAMES.length; i++) {
                String id = GAMES[i][0];
                int ix = x + 8 + i % 3 * 56, iy = y + 20 + i / 3 * 47;
                if (over(ix, iy, 52, 44)) box(ix, iy, 52, 44, 0x300A84FF);
                icon(id, ix + 14, iy + 3, 24);
                label(GAMES[i][1], ix + 26, iy + 31, 0x222222);
                hit(ix, iy, 52, 44, () -> ClientPhone.openGame(id, this));
            }
        } else if (window.equals("about")) {
            label("BlockBook", x + w / 2, y + 36, 0x111111);
            label("First version", x + w / 2, y + 52, 0x666666);
            label("Drag a window by its top bar", x + w / 2, y + 72, 0x666666);
        } else {
            box(x + 6, y + 18, w - 12, 20, 0xFF222428);
            g.drawString(font, shown, x + w - 11 - font.width(shown), y + 24, 0xFFFFFF, false);
            String keys = "789/456*123-C0=+";
            for (int i = 0; i < keys.length(); i++) {
                char k = keys.charAt(i);
                int bx = x + 6 + i % 4 * 29, by = y + 42 + i / 4 * 23;
                boolean number = Character.isDigit(k);
                box(bx, by, 26, 20, over(bx, by, 26, 20) ? 0xFFAAAAB4 : number ? 0xFFFFFFFF : 0xFFFF9F0A);
                label(String.valueOf(k), bx + 13, by + 6, number ? 0x111111 : 0xFFFFFF);
                hit(bx, by, 26, 20, () -> press(k));
            }
        }
        g.pose().popPose();
    }

    private void desktopIcon(String texture, String name, int x, int y, String opens) {
        if (over(x - 4, y - 2, 34, 36)) box(x - 4, y - 2, 34, 36, 0x40FFFFFF);
        icon(texture, x + 2, y, 22);
        label(name, x + 13, y + 25, 0xFFFFFF);
        hit(x - 4, y - 2, 34, 36, () -> window = opens);
    }

    private void dockIcon(String texture, int x, String opens) {
        boolean hover = over(x, H - 29, 23, 23);
        icon(texture, x, H - (hover ? 32 : 29), 23);
        if (window.equals(opens)) g.fill(x + 10, H - 5, x + 13, H - 4, 0xFF222222);
        hit(x, H - 29, 23, 23, () -> window = opens);
    }

    private void icon(String name, int x, int y, int size) {
        g.blit(ResourceLocation.fromNamespaceAndPath("blockphone", "textures/gui/" + name + ".png"),
                x, y, size, size, 0, 0, 64, 64, 64, 64);
    }

    private void box(int x, int y, int w, int h, int colour) {
        g.fill(x + 2, y, x + w - 2, y + h, colour);
        g.fill(x, y + 2, x + 2, y + h - 2, colour);
        g.fill(x + w - 2, y + 2, x + w, y + h - 2, colour);
    }

    private void label(String text, int centre, int y, int colour) {
        g.drawString(font, text, centre - font.width(text) / 2, y, colour, false);
    }

    private boolean over(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    private void hit(int x, int y, int w, int h, Runnable run) { hits.add(new Hit(x, y, w, h, run)); }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (int) ((mouseX - left) / scale), y = (int) ((mouseY - top) / scale);
        int w = window.equals("calculator") ? 124 : 180;
        if (!window.isEmpty() && x >= winX + 34 && x < winX + w && y >= winY && y < winY + 14) {
            grabX = x - winX;
            grabY = y - winY;
            return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (x >= h.x() && y >= h.y() && x < h.x() + h.w() && y < h.y() + h.h()) {
                h.run().run();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (grabX >= 0) {
            winX = Math.max(0, Math.min(W - 124, (int) ((mouseX - left) / scale - grabX)));
            winY = Math.max(11, Math.min(H - 50, (int) ((mouseY - top) / scale - grabY)));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        grabX = -1;
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (window.equals("calculator") && "0123456789+-*/=".indexOf(c) >= 0) press(c);
        return true;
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
    public boolean isPauseScreen() { return false; }
}
