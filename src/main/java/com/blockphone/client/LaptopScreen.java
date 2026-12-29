package com.blockphone.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringUtil;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The laptop desktop: icons, a taskbar and any number of resizable windows. */
public class LaptopScreen extends Screen {
    static final int W = 440, H = 248, BAR = 14;
    static final int BLUE = 0xFF0A84FF, GREEN = 0xFF28C840, RED = 0xFFFF5F57, GREY = 0xFF8E8E93;
    static final int[][] WALLPAPERS = {
            {0xFF1D2B64, 0xFFF8CDDA}, {0xFF0F2027, 0xFF2C5364}, {0xFFFF512F, 0xFFF09819},
            {0xFF134E5E, 0xFF71B280}, {0xFF41295A, 0xFF2F0743}, {0xFF000000, 0xFF434343}};
    /** id, name, "yes" if it has to be downloaded first */
    static final String[][] APPS = {{"camera", "Camera", ""}, {"photos", "Photos", ""}, {"messages", "Messages", ""},
            {"map", "Map", ""}, {"store", "App Store", ""}, {"settings", "Settings", ""}, {"calculator", "Calculator", ""},
            {"blink", "Blink", "yes"}, {"gram", "Gram", "yes"}, {"shop", "DropShop", "yes"}, {"chess", "Chess", "yes"},
            {"checkers", "Checkers", "yes"}, {"connect4", "Connect 4", "yes"}, {"tictactoe", "Tic-Tac-Toe", "yes"},
            {"snake", "Snake", "yes"}, {"2048", "2048", "yes"}};

    private record Hit(int x, int y, int w, int h, Runnable run) { }

    GuiGraphics g;
    private float scale = 1;
    private int left, top, mx, my, ticks;
    private final List<LaptopWindow> windows = new ArrayList<>(); // last one is on top
    private final List<Hit> desktop = new ArrayList<>();
    private List<Hit> target = desktop;
    private LaptopWindow dragging;
    private boolean resizing;
    private int grabX, grabY;
    private String login = "";
    private boolean tried;

    public LaptopScreen() { super(Component.literal("Laptop")); }

    static CompoundTag state() { return ClientPhone.state; }
    static ListTag list(String name) { return state().getList(name, Tag.TAG_COMPOUND); }
    static boolean installed(String app) { return state().getString("apps").contains(app + ","); }
    static boolean dark() { return state().getBoolean("dark"); }
    static int paper() { return dark() ? 0xFF1E1E20 : 0xFFF2F2F5; }
    static int card() { return dark() ? 0xFF2C2C2E : 0xFFFFFFFF; }
    static int ink() { return dark() ? 0xFFFFFFFF : 0xFF111111; }

    static CompoundTag tag(String key, String value) {
        CompoundTag t = new CompoundTag();
        t.putString(key, value);
        return t;
    }

    static String appName(String id) {
        for (String[] app : APPS) if (app[0].equals(id)) return app[1];
        return id;
    }

    net.minecraft.client.gui.Font font() { return font; }
    net.minecraft.client.Minecraft mc() { return minecraft; }
    int mouseX() { return mx; }
    int mouseY() { return my; }

    // ---------------------------------------------------------------- windows

    LaptopWindow open(String id) {
        for (LaptopWindow w : windows) if (w.id.equals(id)) {
            focus(w);
            return w;
        }
        LaptopWindow w = LaptopApps.create(this, id);
        int step = windows.size() % 6;
        w.x = Math.min(70 + step * 18, W - w.w);
        w.y = Math.min(16 + step * 12, H - 22 - w.h);
        w.y = Math.max(BAR - 3, w.y);
        windows.add(w);
        ClientPhone.send("refresh");
        return w;
    }

    private void focus(LaptopWindow w) {
        w.minimized = false;
        windows.remove(w);
        windows.add(w);
    }

    private void close(LaptopWindow w) {
        w.closed();
        windows.remove(w);
    }

    private LaptopWindow front() {
        for (int i = windows.size() - 1; i >= 0; i--) if (!windows.get(i).minimized) return windows.get(i);
        return null;
    }

    void showChat(String id) {
        LaptopWindow w = open("messages");
        w.showChat(id);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) { }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        g = graphics;
        LaptopWindow top1 = front();
        boolean camera = !state().getBoolean("locked") && top1 != null && top1.camera();
        ClientPhone.viewfinder(camera, camera && top1.selfie());
        // a camera moves the view, so hide the world behind the laptop
        if (camera) g.fill(0, 0, width, height, 0xFF0B0B0E);
        else renderTransparentBackground(g);

        scale = Math.min((width - 16) / (W + 40f), (height - 6) / (H + 30f));
        left = (int) ((width - W * scale) / 2);
        top = (int) ((height - (H + 22) * scale) / 2 + 6 * scale);
        mx = (int) ((mouseX - left) / scale);
        my = (int) ((mouseY - top) / scale);
        desktop.clear();
        target = desktop;

        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1);
        box(-7, -9, W + 14, H + 16, 0xFF0E0F12);
        g.fill(W / 2 - 1, -6, W / 2 + 1, -4, 0xFF3A4A5A);
        box(-20, H + 7, W + 40, 10, 0xFFB9BEC6);
        g.fill(W / 2 - 30, H + 7, W / 2 + 30, H + 10, 0xFF8D939C);
        wallpaper();
        if (state().getBoolean("locked")) loginScreen();
        else desktop();
        g.pose().popPose();
    }

    private void wallpaper() {
        String photo = state().getString("wallpaperImage");
        if (photo.isEmpty()) {
            int[] wall = WALLPAPERS[Math.floorMod(state().getInt("wallpaper"), WALLPAPERS.length)];
            g.fillGradient(0, 0, W, H, wall[0], wall[1]);
        } else {
            g.fill(0, 0, W, H, 0xFF000000);
            ClientPhone.image(g, photo, 0, 0, W, H);
        }
    }

    private void loginScreen() {
        label(state().getString("name"), W / 2, 80, 0xFFFFFFFF);
        int length = state().getInt("passLen");
        for (int i = 0; i < length; i++)
            box(W / 2 - length * 6 + i * 12 + 2, 102, 8, 8, i < login.length() ? 0xFFFFFFFF : 0x60FFFFFF);
        label("Type your passcode", W / 2, 120, 0xFFFFFFFF);
        if (tried && login.isEmpty()) label("Try again", W / 2, 134, 0xFFFFD0D0);
    }

    private void desktop() {
        int shown = 0;
        for (String[] app : APPS) {
            if (!app[2].isEmpty() && !installed(app[0])) continue;
            int x = 6 + shown / 6 * 44, y = BAR + 3 + shown / 6 * 0 + shown % 6 * 35;
            if (over(x - 2, y - 2, 42, 34)) box(x - 2, y - 2, 42, 34, 0x40FFFFFF);
            appIcon(app[0], x + 9, y, 20);
            small(app[1], x + 19, y + 23, 0xFFFFFFFF);
            String id = app[0];
            hit(x - 2, y - 2, 42, 34, () -> open(id));
            shown++;
        }

        int z = 0;
        for (LaptopWindow w : windows) {
            if (w.minimized) continue;
            z += 200; // each window draws fully above the one below, including pictures and items
            g.pose().pushPose();
            g.pose().translate(0, 0, z);
            drawWindow(w, w == front());
            g.pose().popPose();
        }
        target = desktop;

        g.pose().pushPose();
        g.pose().translate(0, 0, 4000);
        g.fill(0, 0, W, BAR - 3, 0xD0101418);
        g.drawString(font, state().getString("name"), 5, 2, 0xFFFFFF, false);
        long time = minecraft.level.getDayTime() + 6000;
        String clock = String.format("%02d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000);
        g.drawString(font, clock, W - font.width(clock) - 4, 2, 0xFFFFFF, false);
        String net = (state().getBoolean("linked") ? "BT  " : "") + (state().getBoolean("wifi") ? "Wi-Fi" : "No Wi-Fi");
        g.drawString(font, net, W - 44 - font.width(net), 2, state().getBoolean("wifi") ? 0xFFFFFF : 0xFF9999, false);
        if (!windows.isEmpty()) {
            int n = windows.size(), start = W / 2 - n * 11;
            box(start - 4, H - 23, n * 22 + 8, 22, 0xA0FFFFFF);
            List<LaptopWindow> byName = new ArrayList<>(windows);
            byName.sort(java.util.Comparator.comparing(w -> w.id));
            for (int i = 0; i < byName.size(); i++) {
                LaptopWindow w = byName.get(i);
                int x = start + i * 22 + 2;
                appIcon(w.id, x, H - 21, 18);
                if (w == front()) g.fill(x + 7, H - 2, x + 11, H - 1, 0xFF111111);
                hit(x, H - 21, 18, 18, () -> {
                    if (w == front()) w.minimized = true;
                    else focus(w);
                });
            }
        }
        g.pose().popPose();
    }

    private void drawWindow(LaptopWindow w, boolean active) {
        w.hits().clear();
        box(w.x + 2, w.y + 3, w.w, w.h, 0x50000000);
        box(w.x, w.y, w.w, w.h, paper());
        g.fill(w.x + 1, w.y, w.x + w.w - 1, w.y + BAR, dark() ? (active ? 0xFF48484A : 0xFF333335)
                : active ? 0xFFD1D1D8 : 0xFFE6E6EA);
        box(w.x + 5, w.y + 4, 7, 7, RED);
        box(w.x + 15, w.y + 4, 7, 7, 0xFFFEBC2E);
        box(w.x + 25, w.y + 4, 7, 7, GREEN);
        label(appName(w.id), w.x + w.w / 2, w.y + 3, ink());
        g.enableScissor((int) (left + w.x * scale), (int) (top + (w.y + BAR) * scale),
                (int) (left + (w.x + w.w) * scale), (int) (top + (w.y + w.h) * scale));
        target = new ArrayList<>();
        w.draw(w.x, w.y + BAR, w.w, w.h - BAR);
        for (Hit h : target) w.hits().add(new LaptopWindow.Area(h.x(), h.y(), h.w(), h.h(), h.run()));
        g.disableScissor();
        // resize grip
        for (int i = 0; i < 3; i++) g.fill(w.x + w.w - 3 - i * 2, w.y + w.h - 3, w.x + w.w - 2 - i * 2, w.y + w.h - 2, GREY);
        g.fill(w.x + w.w - 3, w.y + w.h - 7, w.x + w.w - 2, w.y + w.h - 2, GREY);
    }

    // ---------------------------------------------------------------- drawing helpers

    void appIcon(String id, int x, int y, int size) {
        if (id.equals("calculator")) {
            box(x, y, size, size, 0xFF333338);
            label("=", x + size / 2, y + size / 2 - 4, 0xFFFF9F0A);
        } else g.blit(ResourceLocation.fromNamespaceAndPath("blockphone", "textures/gui/" + id + ".png"),
                x, y, size, size, 0, 0, 64, 64, 64, 64);
    }

    void box(int x, int y, int w, int h, int colour) {
        g.fill(x + 2, y, x + w - 2, y + h, colour);
        g.fill(x, y + 2, x + 2, y + h - 2, colour);
        g.fill(x + w - 2, y + 2, x + w, y + h - 2, colour);
    }

    void disc(int x, int y, int size, int colour) {
        double r = size / 2.0;
        for (int i = 0; i < size; i++) {
            double d = i + 0.5 - r;
            int half = (int) Math.round(Math.sqrt(Math.max(0, r * r - d * d)));
            g.fill((int) (x + r) - half, y + i, (int) (x + r) + half, y + i + 1, colour);
        }
    }

    void label(String text, int centre, int y, int colour) {
        g.drawString(font, text, centre - font.width(text) / 2, y, colour, false);
    }

    void text(String text, int x, int y, int colour) { g.drawString(font, text, x, y, colour, false); }

    void scaled(String text, float x, float y, int colour, float size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, text, 0, 0, colour, false);
        g.pose().popPose();
    }

    void small(String text, int centre, int y, int colour) {
        scaled(text, centre - font.width(text) * 0.35f, y, colour, 0.7f);
    }

    boolean over(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    void hit(int x, int y, int w, int h, Runnable run) { target.add(new Hit(x, y, w, h, run)); }

    void button(int x, int y, int w, int h, String text, int colour, Runnable run) {
        box(x, y, w, h, colour);
        if (over(x, y, w, h)) box(x, y, w, h, 0x30FFFFFF);
        label(font.plainSubstrByWidth(text, w - 4), x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
        hit(x, y, w, h, run);
    }

    // ---------------------------------------------------------------- input

    @Override
    public void tick() {
        for (LaptopWindow w : windows) w.tick();
        // keeps messages, invites, networks and synced photos up to date
        if (++ticks % 40 == 0 && !windows.isEmpty()) ClientPhone.send("refresh");
    }

    @Override
    public void removed() {
        windows.forEach(LaptopWindow::closed);
        ClientPhone.viewfinder(false, false);
    }

    private boolean run(int x, int y, int w, int h, Runnable run) {
        if (mx < x || my < y || mx >= x + w || my >= y + h) return false;
        run.run();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mx = (int) ((mouseX - left) / scale);
        my = (int) ((mouseY - top) / scale);
        if (state().getBoolean("locked")) return true;
        // the taskbar sits above every window
        if (my >= H - 23 || my < BAR - 3) {
            for (int i = desktop.size() - 1; i >= 0; i--) {
                Hit h = desktop.get(i);
                if (h.y() == H - 21 && run(h.x(), h.y(), h.w(), h.h(), h.run())) return true;
            }
        }
        for (int i = windows.size() - 1; i >= 0; i--) {
            LaptopWindow w = windows.get(i);
            if (w.minimized || !over(w.x, w.y, w.w, w.h)) continue;
            focus(w);
            if (my < w.y + BAR) {
                if (mx < w.x + 14) close(w);
                else if (mx < w.x + 24) w.minimized = true;
                else if (mx < w.x + 34) w.maximize();
                else {
                    dragging = w;
                    resizing = false;
                    grabX = mx - w.x;
                    grabY = my - w.y;
                }
            } else if (mx >= w.x + w.w - 10 && my >= w.y + w.h - 10) {
                dragging = w;
                resizing = true;
                grabX = w.x + w.w - mx;
                grabY = w.y + w.h - my;
            } else {
                List<LaptopWindow.Area> areas = w.hits();
                for (int k = areas.size() - 1; k >= 0; k--) {
                    LaptopWindow.Area a = areas.get(k);
                    if (run(a.x(), a.y(), a.w(), a.h(), a.run())) break;
                }
            }
            return true;
        }
        for (int i = desktop.size() - 1; i >= 0; i--) {
            Hit h = desktop.get(i);
            if (run(h.x(), h.y(), h.w(), h.h(), h.run())) break;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        LaptopWindow w = dragging;
        if (w == null) return true;
        int x = (int) ((mouseX - left) / scale), y = (int) ((mouseY - top) / scale);
        if (resizing) {
            w.w = Math.max(w.minW, Math.min(W - w.x, x + grabX - w.x));
            w.h = Math.max(w.minH, Math.min(H - w.y, y + grabY - w.y));
        } else {
            w.x = Math.max(0, Math.min(W - w.w, x - grabX));
            w.y = Math.max(BAR - 3, Math.min(H - 30, y - grabY));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double sx, double sy) {
        for (int i = windows.size() - 1; i >= 0; i--) {
            LaptopWindow w = windows.get(i);
            if (w.minimized || !over(w.x, w.y, w.w, w.h)) continue;
            w.scroll = Math.max(0, w.scroll - (int) Math.signum(sy));
            break;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (state().getBoolean("locked")) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !login.isEmpty()) login = login.substring(0, login.length() - 1);
            return true;
        }
        LaptopWindow w = front();
        if (w != null) w.key(key);
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (state().getBoolean("locked")) {
            int length = state().getInt("passLen");
            if (c >= '0' && c <= '9' && login.length() < length) login += c;
            if (login.length() == length) {
                ClientPhone.send("unlock", tag("code", login));
                login = "";
                tried = true;
            }
            return true;
        }
        LaptopWindow w = front();
        if (w != null && StringUtil.isAllowedChatCharacter(c)) w.type(c);
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
