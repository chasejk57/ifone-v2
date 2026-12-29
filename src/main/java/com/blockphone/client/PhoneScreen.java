package com.blockphone.client;

import com.blockphone.Board;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Style;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static com.blockphone.client.ClientPhone.*;

public class PhoneScreen extends Screen {
    private static final int W = 132, H = 264;
    private static final int BLUE = 0xFF0A84FF, GREEN = 0xFF34C759, RED = 0xFFFF3B30, GREY = 0xFF8E8E93;
    private static final int[][] WALLPAPERS = {
            {0xFF1D2B64, 0xFFF8CDDA}, {0xFF0F2027, 0xFF2C5364}, {0xFFFF512F, 0xFFF09819},
            {0xFF134E5E, 0xFF71B280}, {0xFF41295A, 0xFF2F0743}, {0xFF000000, 0xFF434343}};
    private static final String[][] GAMES = {{"snake", "Snake"}, {"2048", "2048"}, {"tictactoe", "XO"}};
    private static final String[][] APPS = {{"blink", "Blink"}, {"gram", "Blockgram"}, GAMES[0], GAMES[1], GAMES[2],
            {"chess", "Chess"}, {"checkers", "Checkers"}, {"connect4", "Connect 4"},
            {"telus", "Telus"}, {"bell", "Bell"}, {"rogers", "Rogers"},
            {"shop", "DropShop"}};
    private static final String[] LEVELS = {"Super Easy", "Easy", "Medium", "Hard", "Super Hard"};
    private static final int[] FILTERS = {0, 0x40FF8800, 0x400066FF, 0x40FF44AA, 0x80000018};
    private static final String[] FILTER_NAMES = {"None", "Warm", "Cool", "Pink", "Night"};

    private record Hit(int x, int y, int w, int h, Runnable run) { }

    private final List<Hit> hits = new ArrayList<>();
    private String app = "home", page = "", tab = "camera", draft = "", newName = "";
    private String code = "", firstCode = "", caption = "", picked = "", viewing = "", openPhoto = "";
    private int index, viewTicks, shownFilter, filter, seconds = 5, newLength;
    private boolean rang, selfie, toStory, dropdown, keypadUp, pendingUnlock, interactive = true;
    private UUID chatWith;
    private final Set<UUID> sendTo = new HashSet<>();
    private Games.Game game;
    private Consumer<String> picker;
    private GuiGraphics g;

    // placement of the phone in the window
    private float scale = 1, left, top;
    private int mouseX, mouseY;

    // animation clocks
    private long openedAt = now(), appAt, closeAt, pageAt, keypadAt, shakeAt, unlockAt, flashAt, switchAt, dropAt;
    private float iconX = W / 2f, iconY = H / 2f, closeFrom = 1;
    private double dragStart = -1;
    private float drag, down;
    private boolean fromBottom;
    private Hit pressed;
    private String dial = "", msgChat = "", matchId = "", entry = "", netKey = "";
    private int scroll;
    private Board board;
    private CompletableFuture<Integer> thinking;
    private int level, selected = -1, zoom = 2;
    private long thinkAt, mapAt;
    private final int[] map = new int[60 * 90];
    private final Set<UUID> group = new HashSet<>();
    private CompoundTag seenState;
    private boolean wasLocked = state.getBoolean("locked");

    public PhoneScreen() { super(Component.literal("BlockPhone")); }

    @Override public boolean isPauseScreen() { return false; }

    // ---------------------------------------------------------------- helpers

    private static long now() { return System.currentTimeMillis(); }

    private static float ease(long since, int ms) {
        float t = Math.min(1f, Math.max(0f, (now() - since) / (float) ms));
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private boolean dark() { return state.getBoolean("dark"); }
    private int bg() { return dark() ? 0xFF000000 : 0xFFF2F2F7; }
    private int card() { return dark() ? 0xFF1C1C1E : 0xFFFFFFFF; }
    private int ink() { return dark() ? 0xFFFFFFFF : 0xFF000000; }

    private static ListTag list(String name) { return state.getList(name, Tag.TAG_COMPOUND); }

    private static CompoundTag tag(String key, String value) {
        CompoundTag t = new CompoundTag();
        t.putString(key, value);
        return t;
    }

    private static CompoundTag friendTag(UUID id) {
        CompoundTag t = new CompoundTag();
        t.putUUID("to", id);
        return t;
    }

    private void round(int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        g.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            int in = r - (int) Math.round(Math.sqrt(r * r - d * d));
            g.fill(x + in, y + i, x + w - in, y + i + 1, color);
            g.fill(x + in, y + h - i - 1, x + w - in, y + h - i, color);
        }
    }

    private void text(String s, float x, float y, int color, float size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, font.plainSubstrByWidth(s, (int) ((W - x - 3) / size)), 0, 0, color, false);
        g.pose().popPose();
    }

    private void text(String s, int x, int y) { text(s, x, y, ink(), 0.8f); }

    private void center(String s, float cx, float y, int color, float size) {
        text(s, cx - font.width(s) * size / 2f, y, color, size);
    }

    private void hit(int x, int y, int w, int h, Runnable run) {
        if (interactive) hits.add(new Hit(x, y, w, h, run));
    }

    private boolean hover(int x, int y, int w, int h) {
        return interactive && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private void button(int x, int y, int w, int h, String label, int color, Runnable run) {
        round(x, y, w, h, h / 2, color);
        if (hover(x, y, w, h)) round(x, y, w, h, h / 2, 0x30FFFFFF);
        center(label, x + w / 2f, y + (h - 6) / 2f, 0xFFFFFFFF, 0.75f);
        hit(x, y, w, h, run);
    }

    private void row(int y, String label, String value, Runnable run) {
        round(5, y, W - 10, 18, 6, card());
        if (run != null && hover(5, y, W - 10, 18)) round(5, y, W - 10, 18, 6, 0x22888888);
        text(label, 11, y + 6, ink(), 0.75f);
        if (!value.isEmpty()) text(value, W - 11 - font.width(value) * 0.75f, y + 6, GREY, 0.75f);
        if (run != null) hit(5, y, W - 10, 18, run);
    }

    private void title(String s) { text(s, 7, 20, ink(), 1.3f); }

    private void back(Runnable run) {
        text("< Back", 6, 19, BLUE, 0.75f);
        hit(2, 16, 34, 13, run);
    }

    private void icon(String name, int x, int y, int size) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(ResourceLocation.fromNamespaceAndPath("blockphone", "textures/gui/" + name + ".png"),
                x, y, size, size, 0, 0, 64, 64, 64, 64);
        RenderSystem.disableBlend();
    }

    private void subPage(String name) {
        page = name;
        pageAt = now();
        dropdown = false;
        code = "";
        firstCode = "";
        newLength = 0;
        index = 0;
    }

    private void closeSnap() {
        if (!viewing.isEmpty()) forget(viewing);
        viewing = "";
        caption = "";
        viewTicks = 0;
    }

    private void reset() {
        closeSnap();
        subPage("");
        dial = "";
        msgChat = "";
        entry = "";
        scroll = 0;
        board = null;
        thinking = null;
        group.clear();
        mapAt = 0;
        tab = "camera";
        draft = "";
        caption = "";
        picked = "";
        openPhoto = "";
        chatWith = null;
        picker = null;
        game = null;
        sendTo.clear();
        toStory = false;
    }

    private void launch(String id, float x, float y) {
        reset();
        iconX = x;
        iconY = y;
        boolean isGame = id.equals("snake") || id.equals("2048");
        app = isGame ? "game" : id;
        if (isGame) game = Games.create(id);
        appAt = now();
        send("refresh");
    }

    private void goHome(float from) {
        if (app.equals("home") || closeAt != 0) return;
        closeFrom = from;
        closeAt = now();
        viewfinder(false, false);
    }

    @Override
    public void removed() {
        closeSnap();
        viewfinder(false, false);
        if (demo) {
            demo = false;
            state = new CompoundTag();
        }
        var back = returnTo;
        returnTo = null;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (back != null) mc.tell(() -> { if (mc.screen == null) mc.setScreen(back); });
    }

    private boolean cameraShowing() {
        if (app.equals("blink") && !state.getBoolean("wifi")) return false;
        if (state.getBoolean("locked") || closeAt != 0 || picker != null) return false;
        if (app.equals("camera")) return true;
        return app.equals("blink") && tab.equals("camera") && picked.isEmpty() && viewing.isEmpty() && chatWith == null;
    }

    // ---------------------------------------------------------------- frame

    @Override
    public void render(GuiGraphics graphics, int mx, int my, float partial) {
        g = graphics;
        boolean camera = cameraShowing();
        viewfinder(camera, selfie);
        // hide the world while a camera is open, so only the phone shows the picture
        if (camera) g.fillGradient(0, 0, width, height, 0xFF101014, 0xFF000000);
        else renderTransparentBackground(g);

        if (demo && !startGame.isEmpty()) {
            String id = startGame;
            startGame = "";
            launch(id, W / 2f, H / 2f);
        }

        if (seenState != state) {
            seenState = state;
            boolean locked = state.getBoolean("locked");
            if (wasLocked && !locked) unlockAt = now();
            else if (locked && pendingUnlock) shakeAt = now();
            pendingUnlock = false;
            wasLocked = locked;
        }

        // an incoming call brings up the call screen
        if (!callState.equals("ringing")) rang = false;
        else if (!rang && !demo && !state.getBoolean("locked")) {
            rang = true;
            launch("phone", 20, H - 28);
        }

        hits.clear();
        scale = Math.min(1.3f, (height - 10f) / (H + 8));
        left = (width - W * scale) / 2f;
        top = (height - H * scale) / 2f + (1 - ease(openedAt, 280)) * height;
        mouseX = (int) ((mx - left) / scale);
        mouseY = (int) ((my - top) / scale);

        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1);
        round(-5, -5, W + 10, H + 10, 22, 0xFF3A3A3C);
        round(-3, -3, W + 6, H + 6, 20, 0xFF000000);

        if (state.getBoolean("locked")) {
            interactive = true;
            lockScreen(0);
        } else {
            boolean atHome = app.equals("home");
            float p = 1;
            if (!atHome) {
                if (closeAt != 0) {
                    p = closeFrom * (1 - ease(closeAt, 220));
                    if (now() - closeAt >= 220) {
                        closeAt = 0;
                        app = "home";
                        atHome = true;
                        reset();
                    }
                } else {
                    p = ease(appAt, 260) * (1 - drag / H * 0.8f);
                }
            }
            if (atHome || p < 0.999f) {
                interactive = atHome;
                home();
            }
            if (!atHome) {
                interactive = closeAt == 0 && p > 0.95f;
                float zoom = lerp(0.18f, 1, p);
                g.pose().pushPose();
                g.pose().translate(lerp(iconX, W / 2f, p), lerp(iconY, H / 2f, p), 0);
                g.pose().scale(zoom, zoom, 1);
                g.pose().translate(-W / 2f, -H / 2f, 0);
                appScreen();
                g.pose().popPose();
            }
            // slide the lock screen away after unlocking
            if (ease(unlockAt, 300) < 1) {
                interactive = false;
                lockScreen(-ease(unlockAt, 300) * H);
            }
        }

        interactive = true;
        g.pose().translate(0, 0, 150);
        statusBar();
        banner();
        boolean lightBar = !dark() && !app.equals("home") && !app.equals("game") && !camera && !state.getBoolean("locked");
        round(W / 2 - 24, H - 6, 48, 3, 1, lightBar ? 0xFF000000 : 0xFFFFFFFF);
        if (flashAt != 0 && ease(flashAt, 250) < 1)
            round(0, 0, W, H, 18, ((int) (255 * (1 - ease(flashAt, 250))) << 24) | 0xFFFFFF);
        g.pose().popPose();
    }

    private void statusBar() {
        boolean onLight = !dark() && !app.equals("home") && !app.equals("game")
                && !state.getBoolean("locked") && !cameraShowing();
        int color = onLight ? 0xFF000000 : 0xFFFFFFFF;
        long time = minecraft.level.getDayTime() + 6000;
        text(String.format("%02d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000), 8, 6, color, 0.7f);
        round(W / 2 - 19, 3, 38, 11, 5, 0xFF000000);
        for (int i = 0; i < 4; i++) g.fill(W - 34 + i * 3, 11 - i * 2, W - 32 + i * 3, 12, color);
        round(W - 20, 6, 13, 6, 2, color);
        if (state.getBoolean("wifi"))
            for (int i = 0; i < 3; i++) g.fill(W - 47 + i * 2, 5 + i * 3, W - 38 - i * 2, 6 + i * 3, color);
        g.fill(W - 6, 8, W - 5, 10, color);
    }

    private void banner() {
        boolean locked = state.getBoolean("locked");
        if (locked && keypadUp) return;
        NOTES.removeIf(n -> n.at != 0 && now() - n.at > 15300);
        int k = 0;
        for (Note n : new ArrayList<>(NOTES)) {
            if (!n.phone.isEmpty() && !n.phone.equals(state.getString("id"))) continue;
            if (n.at == 0) n.at = now();
            long age = now() - n.at;
            float shown = age < 15000 ? ease(n.at, 250) : 1 - (age - 15000) / 300f;
            int y = (int) lerp(-34, (locked ? 105 : 17) + k++ * 29, shown);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            round(5, y, W - 10, 27, 9, 0xF02C2C2E);
            text(n.title, 11, y + 5, 0xFFFFFFFF, 0.75f);
            text(n.body, 11, y + 16, 0xFFD1D1D6, 0.65f);
            g.pose().popPose();
            hit(5, y, W - 10, 27, () -> NOTES.remove(n)); // tap to dismiss
        }
    }

    private void wallpaper(int x, int y, int w, int h, int r) {
        String photo = state.getString("wallpaperImage");
        if (photo.isEmpty()) {
            int[] wall = WALLPAPERS[Math.floorMod(state.getInt("wallpaper"), WALLPAPERS.length)];
            round(x, y, w, h, r, wall[0]);
            g.fillGradient(x, y + r, x + w, y + h - r, wall[0], wall[1]);
            round(x, y + h - r * 2, w, r * 2, r, wall[1]);
        } else {
            round(x, y, w, h, r, 0xFF000000);
            image(g, photo, x, y + r / 2, w, h - r);
        }
    }

    private void lockScreen(float offset) {
        g.pose().pushPose();
        g.pose().translate(0, offset, 100);
        wallpaper(0, 0, W, H, 18);
        float up = keypadUp ? ease(keypadAt, 300) : 0;
        if (!keypadUp) center(state.getString("name") + "'s Phone", W / 2f, 86, 0xFFFFFFFF, 0.75f);
        long time = minecraft.level.getDayTime() + 6000;
        center(String.format("%d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000),
                W / 2f, lerp(48, 24, up), 0xFFFFFFFF, lerp(3.2f, 1.6f, up));
        if (!keypadUp) {
            float bob = (float) Math.sin(now() / 300.0) * 2;
            center("Swipe up to unlock", W / 2f, H - 24 + bob - drag * 0.6f, 0xFFFFFFFF, 0.75f);
        } else {
            g.pose().translate(0, (1 - up) * H, 0);
            round(0, 0, W, H, 18, 0x80000000);
            float shake = now() - shakeAt < 400 ? (float) Math.sin((now() - shakeAt) / 25.0) * 6 : 0;
            center("Enter Passcode", W / 2f, 56, 0xFFFFFFFF, 0.9f);
            int length = state.getInt("passLen");
            dots(length, 72, shake);
            keypad(92, digit -> {
                if (code.length() >= length) return;
                code += digit;
                if (code.length() == length) {
                    send("unlock", tag("code", code));
                    pendingUnlock = true;
                    code = "";
                }
            });
        }
        g.pose().popPose();
    }

    private void dots(int length, int y, float shake) {
        for (int i = 0; i < length; i++) {
            int x = (int) (W / 2f - length * 6 + i * 12 + 3 + shake);
            round(x, y, 7, 7, 3, 0xFF8E8E93);
            if (i >= code.length()) round(x + 1, y + 1, 5, 5, 2, 0xFF1C1C1E);
            else round(x, y, 7, 7, 3, 0xFFFFFFFF);
        }
    }

    private void keypad(int y, Consumer<String> press) {
        for (int i = 0; i < 10; i++) {
            String digit = String.valueOf((i + 1) % 10);
            int x = 17 + (i == 9 ? 1 : i % 3) * 35, cy = y + i / 3 * 33;
            round(x, cy, 28, 28, 14, hover(x, cy, 28, 28) ? 0xC0AAAAAA : 0x90555558);
            center(digit, x + 14, cy + 10, 0xFFFFFFFF, 1.2f);
            hit(x, cy, 28, 28, () -> press.accept(digit));
        }
    }

    private void home() {
        wallpaper(0, 0, W, H, 18);
        List<String[]> icons = new ArrayList<>();
        if (!demo) icons.addAll(List.of(new String[]{"store", "Store"}, new String[]{"map", "Map"}, new String[]{"settings", "Settings"}));
        for (String[] a : APPS) if (state.getString("apps").contains(a[0])) icons.add(a);
        for (int i = 0; i < icons.size(); i++)
            appIcon(icons.get(i)[0], icons.get(i)[1], 7 + i % 4 * 31, 24 + i / 4 * 36);
        if (demo) return; // demo phones have games only
        round(4, H - 45, W - 8, 34, 12, 0x60FFFFFF);
        String[] dock = {"phone", "messages", "camera", "photos"};
        for (int i = 0; i < 4; i++) appIcon(dock[i], "", 8 + i * 31, H - 40);
    }

    private void appIcon(String id, String label, int x, int y) {
        int grow = hover(x, y, 24, 24) ? 1 : 0;
        icon(id, x - grow, y - grow, 24 + grow * 2);
        if (!label.isEmpty()) center(label, x + 12, y + 27, 0xFFFFFFFF, 0.6f);
        hit(x, y, 24, 24, () -> launch(id, x + 12, y + 12));
    }

    private void appScreen() {
        boolean black = app.equals("game") || app.equals("camera") || cameraShowing();
        round(0, 0, W, H, 18, black ? 0xFF000000 : bg());
        // new pages slide in from the right
        float slide = (1 - ease(pageAt, 220)) * 40;
        g.pose().pushPose();
        g.pose().translate(slide, 0, 0);
        if (picker != null) photoGrid("Choose a Photo", id -> {
            Consumer<String> use = picker;
            picker = null;
            use.accept(id);
        }, () -> picker = null);
        else if (!state.getBoolean("wifi") && needsWifi()) noWifi();
        else switch (app) {
            case "phone" -> phone();
            case "camera" -> camera();
            case "photos" -> photos();
            case "blink" -> blink();
            case "gram" -> gram();
            case "store" -> store();
            case "settings" -> settings();
            case "telus", "bell", "rogers" -> carrier();
            case "chess", "checkers", "connect4", "tictactoe" -> boardApp();
            case "messages" -> messages();
            case "map" -> mapApp();
            case "shop" -> shop();
            case "game" -> game.render(g, font, 6, 40);
        }
        g.pose().popPose();
    }

    private boolean needsWifi() {
        if (app.equals("phone")) return callState.equals("none");
        return app.equals("shop") || app.equals("blink") || app.equals("gram") || app.equals("messages")
                || page.equals("online") || page.equals("match");
    }

    private void noWifi() {
        back(() -> goHome(1));
        center("No Wi-Fi", W / 2f, 100, ink(), 1.4f);
        center("Get near a working router", W / 2f, 122, GREY, 0.7f);
    }

    // ---------------------------------------------------------------- phone

    private void phone() {
        if (!callState.equals("none")) {
            ResourceLocation frame = remote();
            if (video && frame != null) draw(g, frame, 4, 40, W - 8, 170);
            else {
                round(W / 2 - 26, 52, 52, 52, 26, GREY);
                center(callName.isEmpty() ? "?" : callName.substring(0, 1).toUpperCase(), W / 2f, 71, 0xFFFFFFFF, 2);
            }
            center(callName, W / 2f, 24, ink(), 1.2f);
            String status = callState.equals("ringing") ? "incoming..." : callState.equals("calling") ? "calling..." : "connected";
            center(status, W / 2f, 115, GREY, 0.8f);
            if (callState.equals("ringing")) {
                button(14, 222, 46, 22, "Answer", GREEN, () -> send("answer"));
                button(72, 222, 46, 22, "Decline", RED, () -> send("hangup"));
            } else button(36, 222, 60, 22, "End", RED, () -> send("hangup"));
            return;
        }
        if (page.equals("contacts")) {
            back(() -> subPage(""));
            text("Contacts", 42, 19);
            int row = 0;
            ListTag online = list("online");
            for (int i = 0; i < online.size() && row < 9; i++) {
                CompoundTag c = online.getCompound(i);
                String number = c.getString("number");
                if (number.isEmpty()) continue;
                row(36 + row++ * 21, font.plainSubstrByWidth(c.getString("name"), 60), pretty(number),
                        () -> { subPage(""); dial = number; });
            }
            if (row == 0) text("Nobody online has a number", 8, 42);
            return;
        }
        title("Phone");
        String mine = state.getString("number");
        center(mine.isEmpty() ? "No number: get a carrier app" : "My number " + pretty(mine), W / 2f, 34, GREY, 0.6f);
        center(pretty(dial), W / 2f, 46, ink(), 1.1f);
        keypad(58, digit -> { if (dial.length() < 10) dial += digit; });
        button(10, 193, 52, 18, "Call", GREEN, () -> call(false));
        button(70, 193, 52, 18, "Video", BLUE, () -> call(true));
        button(10, 216, 52, 16, "Delete", GREY, () -> { if (!dial.isEmpty()) dial = dial.substring(0, dial.length() - 1); });
        button(70, 216, 52, 16, "Contacts", GREY, () -> subPage("contacts"));
    }

    private void call(boolean withVideo) {
        if (dial.length() != 10) return;
        CompoundTag t = tag("number", dial);
        t.putBoolean("video", withVideo);
        send("call", t);
    }

    private static String pretty(String n) {
        if (n.length() > 6) return "(" + n.substring(0, 3) + ") " + n.substring(3, 6) + "-" + n.substring(6);
        return n;
    }

    // ---------------------------------------------------------------- carriers

    private void carrier() {
        String name = app.substring(0, 1).toUpperCase() + app.substring(1);
        if (page.equals("wifi")) { wifiPage(); return; }
        if (page.equals("setpass")) {
            entryPage("Set Password", "Save", "wifi", () -> send("wifiPass", tag("text", entry)));
            return;
        }
        if (!page.equals("number")) {
            title(name);
            row(42, "Phone Number", ">", () -> subPage("number"));
            row(66, "Wi-Fi", ">", () -> { subPage("wifi"); send("refresh"); });
            return;
        }
        back(() -> subPage(""));
        text("Number", 42, 19);
        boolean here = app.equals(state.getString("carrier")) && state.getInt("days") > 0;
        String number = state.getString("number");
        center(here ? "Active: " + state.getInt("days") + " days left" : "1 iron every 30 days", W / 2f, 38, ink(), 0.75f);
        if (!here) {
            button(26, 50, 80, 18, "Pay 1 iron", BLUE, () -> send("pay", tag("carrier", app)));
            button(10, 74, 112, 18, "+ Wi-Fi: 1 diamond", GREEN, this::payData);
            if (!number.isEmpty()) center("Your number: " + pretty(number), W / 2f, 102, GREY, 0.7f);
        } else if (!number.isEmpty()) {
            center(pretty(number), W / 2f, 60, ink(), 1.2f);
            if (state.getBoolean("data")) center("Includes mobile internet", W / 2f, 80, GREY, 0.7f);
            else button(10, 82, 112, 18, "Add Wi-Fi: 1 diamond", GREEN, this::payData);
        } else {
            center("Choose a 10-digit number", W / 2f, 54, GREY, 0.7f);
            center(pretty(dial), W / 2f, 70, ink(), 1.1f);
            keypad(84, digit -> { if (dial.length() < 10) dial += digit; });
            button(10, 222, 52, 17, "Delete", GREY, () -> { if (!dial.isEmpty()) dial = dial.substring(0, dial.length() - 1); });
            button(70, 222, 52, 17, "Save", dial.length() == 10 ? GREEN : GREY, () -> {
                if (dial.length() == 10) send("number", tag("number", dial));
            });
        }
    }

    private void payData() {
        CompoundTag t = tag("carrier", app);
        t.putBoolean("data", true);
        send("pay", t);
    }

    private void wifiPage() {
        back(() -> subPage(""));
        text("Wi-Fi", 42, 19);
        int days = state.getInt("router");
        if (days < 0) {
            center("Place a router and", W / 2f, 60, ink(), 0.8f);
            center("stand next to it", W / 2f, 72, ink(), 0.8f);
            button(26, 92, 80, 18, "Check Again", GREY, () -> send("refresh"));
            return;
        }
        center(days > 0 ? "Router active: " + days + " days" : "Router needs a plan", W / 2f, 44, ink(), 0.75f);
        button(10, 62, 112, 24, "3 iron / 30 days", BLUE, () -> send("wifi", new CompoundTag()));
        button(10, 92, 112, 24, "20 iron / 365 days", GREEN, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("year", true);
            send("wifi", t);
        });
        button(10, 122, 112, 20, "Set Password", GREY, () -> { subPage("setpass"); entry = ""; });
        center("Range: 48 blocks", W / 2f, 150, GREY, 0.7f);
    }

    // ---------------------------------------------------------------- camera and photos

    private void viewfinderView(Consumer<String> shot) {
        drawPreview(g, 0, 18, W, 200);
        // shutter
        round(W / 2 - 16, 222, 32, 32, 16, 0xFFFFFFFF);
        round(W / 2 - 14, 224, 28, 28, 14, 0xFF000000);
        int press = hover(W / 2 - 16, 222, 32, 32) ? 1 : 0;
        round(W / 2 - 12 + press, 226 + press, 24 - press * 2, 24 - press * 2, 12, 0xFFFFFFFF);
        hit(W / 2 - 16, 222, 32, 32, () -> {
            flashAt = now();
            takePhoto(shot);
        });
        button(94, 229, 32, 18, "Flip", 0xFF2C2C2E, () -> selfie = !selfie);
        center(selfie ? "FRONT" : "BACK", W / 2f, 210, 0xFFFFD60A, 0.6f);
    }

    private void camera() {
        viewfinderView(null);
        ListTag photos = list("photos");
        if (photos.isEmpty()) return;
        image(g, photos.getCompound(0).getString("image"), 10, 227, 22, 22);
        hit(10, 227, 22, 22, () -> {
            String newest = photos.getCompound(0).getString("image");
            launch("photos", 21, 238);
            openPhoto = newest;
        });
    }

    private void photoGrid(String heading, Consumer<String> choose, Runnable goBack) {
        if (goBack != null) back(goBack);
        text(heading, goBack == null ? 7 : 42, goBack == null ? 20 : 19, ink(), goBack == null ? 1.3f : 0.75f);
        ListTag photos = list("photos");
        if (photos.isEmpty()) {
            text("No photos yet. Use the Camera.", 8, 46);
            return;
        }
        for (int i = 0; i < Math.min(12, photos.size()); i++) {
            String id = photos.getCompound(i).getString("image");
            int x = 4 + i % 3 * 42, y = 36 + i / 3 * 52;
            image(g, id, x, y, 40, 50);
            if (hover(x, y, 40, 50)) g.fill(x, y, x + 40, y + 50, 0x40FFFFFF);
            hit(x, y, 40, 50, () -> choose.accept(id));
        }
    }

    private void photos() {
        if (openPhoto.isEmpty()) {
            photoGrid("Photos", id -> { openPhoto = id; pageAt = now(); }, null);
            return;
        }
        String id = openPhoto;
        back(() -> openPhoto = "");
        image(g, id, 6, 32, 120, 182);
        button(6, 220, 120, 17, "Set as Wallpaper", BLUE, () -> {
            send("wallpaperPhoto", tag("image", id));
            note("Photos", "Wallpaper changed", "");
        });
        button(6, 240, 120, 15, "Delete", RED, () -> {
            send("deletePhoto", tag("image", id));
            openPhoto = "";
        });
    }

    // ---------------------------------------------------------------- settings

    private void settings() {
        switch (page) {
            case "wallpaper" -> wallpaperSettings();
            case "passcode" -> passcodeSettings();
            case "display" -> displaySettings();
            case "name" -> nameSettings();
            case "wifi" -> wifiSettings();
            case "bluetooth" -> bluetoothSettings();
            case "hotspot" -> hotspotSettings();
            case "hotpass" -> entryPage("Password", "Save", "hotspot", () -> send("hotspotPass", tag("text", entry)));
            case "wifipass" -> entryPage("Password", "Join", "wifi", () -> {
                CompoundTag t = tag("key", netKey);
                t.putString("pass", entry);
                send("join", t);
            });
            default -> {
                title("Settings");
                row(42, "Wallpaper", ">", () -> subPage("wallpaper"));
                row(63, "Passcode", ">", () -> subPage("passcode"));
                row(84, "Display & Brightness", ">", () -> subPage("display"));
                row(126, "Wi-Fi", state.getBoolean("wifiOff") ? "Off" : ">", () -> { subPage("wifi"); send("refresh"); });
                row(147, "Bluetooth", state.getBoolean("btOff") ? "Off" : ">", () -> { subPage("bluetooth"); send("refresh"); });
                row(168, "Personal Hotspot", state.getBoolean("hotspot") ? "On" : ">", () -> { subPage("hotspot"); send("refresh"); });
                row(105, "Phone Name", ">", () -> { subPage("name"); newName = state.getString("name"); });
            }
        }
    }

    private void wifiSettings() {
        back(() -> subPage(""));
        text("Wi-Fi", 42, 19);
        boolean on = !state.getBoolean("wifiOff");
        row(36, "Wi-Fi", "", () -> {});
        round(96, 40, 26, 14, 7, on ? GREEN : GREY);
        round(on ? 109 : 97, 41, 12, 12, 6, 0xFFFFFFFF);
        hit(90, 36, 36, 20, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("on", !on);
            send("wifiOn", t);
        });
        if (state.getBoolean("data")) text("Using your mobile plan", 8, 60, GREY, 0.65f);
        if (!on) return;
        text("Networks", 8, 72, GREY, 0.7f);
        ListTag nets = list("networks");
        for (int i = 0; i < nets.size(); i++) {
            CompoundTag n = nets.getCompound(i);
            boolean joined = n.getBoolean("joined"), locked = n.getBoolean("locked");
            String key = n.getString("key");
            String mark = joined ? (locked ? "Forget \u2714" : "\u2714") : "Locked";
            row(82 + i * 21, font.plainSubstrByWidth(n.getString("name"), 80), mark, () -> {
                if (joined && locked) send("forget", tag("key", key));
                else if (!joined) { subPage("wifipass"); netKey = key; entry = ""; }
            });
        }
        if (nets.isEmpty()) text("No networks in range", 8, 86);
    }

    private void toggle(int y, boolean on, String kind) {
        round(96, y + 4, 26, 14, 7, on ? GREEN : GREY);
        round(on ? 109 : 97, y + 5, 12, 12, 6, 0xFFFFFFFF);
        hit(90, y, 36, 20, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("on", !on);
            send(kind, t);
        });
    }

    private void bluetoothSettings() {
        back(() -> subPage(""));
        text("Bluetooth", 42, 19);
        boolean on = !state.getBoolean("btOff");
        row(36, "Bluetooth", "", () -> {});
        toggle(36, on, "bt");
        if (!on) return;
        text("Paired laptops", 8, 62, GREY, 0.7f);
        ListTag laptops = list("laptops");
        for (int i = 0; i < Math.min(6, laptops.size()); i++) {
            CompoundTag c = laptops.getCompound(i);
            UUID id = c.getUUID("id");
            row(72 + i * 21, font.plainSubstrByWidth(c.getString("name"), 80), "Forget", () -> {
                CompoundTag t = new CompoundTag();
                t.putUUID("laptop", id);
                send("unpair", t);
            });
        }
        if (laptops.isEmpty()) {
            text("None yet. Open a laptop,", 8, 76);
            text("then Settings > Bluetooth.", 8, 86);
        }
    }

    private void hotspotSettings() {
        back(() -> subPage(""));
        text("Hotspot", 42, 19);
        boolean on = state.getBoolean("hotspot");
        row(36, "Allow Others", "", () -> {});
        toggle(36, on, "hotspot");
        row(58, "Password", state.getBoolean("hotLocked") ? "Change >" : "None >", () -> { subPage("hotpass"); entry = ""; });
        if (!state.getBoolean("data")) {
            text("Needs the diamond plan", 8, 84, RED, 0.7f);
            text("so there is internet to share.", 8, 94, RED, 0.7f);
        } else if (on) text("Sharing within 10 blocks", 8, 84, GREY, 0.7f);
    }

    private void entryPage(String heading, String action, String returnTo, Runnable done) {
        back(() -> subPage(returnTo));
        text(heading, 42, 19);
        round(5, 40, W - 10, 18, 6, card());
        text(entry + "_", 11, 46, ink(), 0.75f);
        center("Type on your keyboard", W / 2f, 62, GREY, 0.65f);
        button(36, 76, 60, 17, action, BLUE, () -> {
            done.run();
            entry = "";
            subPage(returnTo);
        });
    }

    private void shop() {
        title("DropShop");
        text("Prices in iron", 8, 34, GREY, 0.65f);
        int shown = 6, max = com.blockphone.Shop.DEALS.length - shown;
        scroll = Math.max(0, Math.min(scroll, max * 31));
        int first = scroll / 31;
        for (int i = 0; i < shown; i++) {
            int n = first + i, y = 44 + i * 31;
            var deal = com.blockphone.Shop.DEALS[n];
            var stack = com.blockphone.CrateBlock.contents(n);
            round(4, y, W - 8, 29, 8, card());
            g.renderItem(stack, 9, y + 6);
            text(font.plainSubstrByWidth(deal.count() + "x " + stack.getHoverName().getString(), 80), 29, y + 6);
            text(deal.price() + " iron", 29, y + 18, GREY, 0.65f);
            button(96, y + 8, 28, 14, "Buy", 0xFFFF9500, () -> {
                CompoundTag t = new CompoundTag();
                t.putInt("deal", n);
                send("buy", t);
            });
        }
        round(W - 3, 44 + first * 120 / max, 2, 65, 1, GREY); // scroll bar
    }

    private boolean typingPass() { return page.equals("wifipass") || page.equals("setpass") || page.equals("hotpass"); }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (app.equals("shop")) scroll -= (int) Math.signum(sy) * 31;
        return true;
    }

    private void nameSettings() {
        back(() -> subPage(""));
        text("Phone Name", 42, 19);
        round(5, 40, W - 10, 18, 6, card());
        text(newName + "_", 11, 46, ink(), 0.75f);
        button(36, 66, 60, 17, "Save", BLUE, this::saveName);
    }

    private void saveName() {
        if (newName.isBlank()) return;
        send("rename", tag("name", newName));
        subPage("");
    }

    private void wallpaperSettings() {
        if (page.equals("wallpaper") && index == 1) {
            photoGrid("My Photos", id -> {
                send("wallpaperPhoto", tag("image", id));
                index = 0;
            }, () -> index = 0);
            return;
        }
        back(() -> subPage(""));
        text("Wallpaper", 42, 19);
        wallpaper(41, 34, 50, 100, 8);
        text("Built in", 8, 142, GREY, 0.7f);
        for (int i = 0; i < WALLPAPERS.length; i++) {
            int n = i;
            int x = 6 + i * 20;
            round(x, 152, 18, 34, 5, WALLPAPERS[i][0]);
            g.fillGradient(x, 166, x + 18, 180, WALLPAPERS[i][0], WALLPAPERS[i][1]);
            round(x, 176, 18, 10, 5, WALLPAPERS[i][1]);
            hit(x, 152, 18, 34, () -> {
                CompoundTag t = new CompoundTag();
                t.putInt("index", n);
                send("wallpaper", t);
            });
        }
        row(196, "My Photos", list("photos").size() + " >", () -> { index = 1; pageAt = now(); });
    }

    private void passcodeSettings() {
        back(() -> subPage(""));
        text("Passcode", 42, 19);
        int current = state.getBoolean("hasPass") ? state.getInt("passLen") : 0;
        if (newLength > 0) {
            center(firstCode.isEmpty() ? "Enter new passcode" : "Enter it again", W / 2f, 40, ink(), 0.85f);
            float shake = now() - shakeAt < 400 ? (float) Math.sin((now() - shakeAt) / 25.0) * 6 : 0;
            dots(newLength, 56, shake);
            keypad(76, this::newDigit);
            button(36, 222, 60, 16, "Cancel", GREY, () -> { newLength = 0; code = ""; firstCode = ""; });
            return;
        }
        String value = current == 0 ? "No passcode" : current + "-Digit";
        row(36, "Require", value + (dropdown ? " ^" : " v"), () -> { dropdown = !dropdown; dropAt = now(); });
        float open = dropdown ? ease(dropAt, 180) : 0;
        int y = 36;
        if (dropdown) {
            int[] lengths = {0, 4, 6};
            String[] names = {"1. No passcode", "2. 4-digit passcode", "3. 6-digit passcode"};
            for (int i = 0; i < 3; i++) {
                int length = lengths[i];
                row(y + (int) ((i + 1) * 19 * open), names[i], current == length ? "*" : "", () -> {
                    dropdown = false;
                    if (length == 0) send("setPass", tag("code", ""));
                    else startNewCode(length);
                });
            }
            y += (int) (57 * open);
        }
        if (current > 0) row(y + 26, "Change Passcode", ">", () -> startNewCode(current));
    }

    private void startNewCode(int length) {
        newLength = length;
        code = "";
        firstCode = "";
        pageAt = now();
    }

    private void newDigit(String digit) {
        if (code.length() >= newLength) return;
        code += digit;
        if (code.length() < newLength) return;
        if (firstCode.isEmpty()) firstCode = code;
        else if (firstCode.equals(code)) {
            send("setPass", tag("code", code));
            newLength = 0;
            firstCode = "";
        } else {
            shakeAt = now();
            firstCode = "";
        }
        code = "";
    }

    private void displaySettings() {
        back(() -> subPage(""));
        text("Display", 42, 19);
        row(36, "Dark Mode", "", null);
        float p = ease(switchAt, 200);
        float knob = dark() ? p : 1 - p;
        round(97, 38, 24, 14, 7, dark() ? GREEN : 0xFFD1D1D6);
        round(98 + Math.round(knob * 10), 39, 12, 12, 6, 0xFFFFFFFF);
        hit(92, 36, 34, 18, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("on", !dark());
            state.putBoolean("dark", !dark());
            switchAt = now();
            send("dark", t);
        });
        text(dark() ? "Dark" : "Light", 11, 60, GREY, 0.7f);
    }

    // ---------------------------------------------------------------- store and alerts

    private void store() {
        title("App Store");
        if (APPS.length > 5) button(92, 19, 34, 13, "More", GREY, () -> index = (index + 1) % ((APPS.length + 4) / 5));
        for (int i = 0; i < Math.min(5, APPS.length - index * 5); i++) {
            String[] entry = APPS[index * 5 + i];
            boolean has = state.getString("apps").contains(entry[0]);
            int y = 40 + i * 34;
            round(4, y, W - 8, 30, 9, card());
            icon(entry[0], 9, y + 4, 22);
            text(entry[1], 37, has ? y + 5 : y + 12);
            if (has) button(37, y + 16, 44, 11, "Uninstall", RED, () -> send("uninstall", tag("app", entry[0])));
            button(92, y + 8, 32, 14, has ? "OPEN" : "GET", has ? GREY : BLUE, () -> {
                if (has) launch(entry[0], 20, y + 15);
                else send("install", tag("app", entry[0]));
            });
        }
    }

    // ---------------------------------------------------------------- Blink

    private void blink() {
        if (!viewing.isEmpty()) {
            image(g, viewing, 0, 18, W, 200);
            g.fill(0, 18, W, 218, FILTERS[Math.floorMod(shownFilter, FILTERS.length)]);
            if (!caption.isEmpty()) {
                g.fill(0, 150, W, 164, 0x90000000);
                center(caption, W / 2f, 154, 0xFFFFFFFF, 0.75f);
            }
            center("Gone in " + (viewTicks / 20 + 1) + "s", W / 2f, 226, ink(), 0.8f);
            button(36, 238, 60, 15, "Close", GREY, this::closeSnap);
            return;
        }
        if (!picked.isEmpty()) {
            if (tab.equals("send")) sendPage();
            else editPage();
            return;
        }
        if (chatWith != null) { chatPage(); return; }
        switch (tab) {
            case "chat" -> chatList();
            case "stories" -> stories();
            default -> viewfinderView(id -> { picked = id; caption = ""; });
        }
        if (tab.equals("camera")) button(6, 229, 32, 18, "Chat", 0xFF2C2C2E, () -> switchTab("chat"));
        if (tab.equals("camera")) button(94, 22, 32, 14, "Stories", 0x80000000, () -> switchTab("stories"));
        else {
            String[][] tabs = {{"chat", "Chat"}, {"camera", "Camera"}, {"stories", "Stories"}};
            for (int i = 0; i < 3; i++) {
                String id = tabs[i][0];
                button(4 + i * 42, H - 26, 40, 15, tabs[i][1], tab.equals(id) ? 0xFFD4A900 : GREY, () -> switchTab(id));
            }
        }
    }

    private void switchTab(String id) {
        tab = id;
        index = 0;
        pageAt = now();
        send("refresh");
    }

    private void editPage() {
        image(g, picked, 0, 18, W, 200);
        g.fill(0, 18, W, 218, FILTERS[filter]);
        g.fill(0, 150, W, 164, 0x90000000);
        center(caption.isEmpty() ? "type a caption..." : caption + "_", W / 2f, 154, 0xFFFFFFFF, 0.75f);
        button(4, 222, 60, 15, FILTER_NAMES[filter], GREY, () -> filter = (filter + 1) % FILTERS.length);
        button(68, 222, 60, 15, seconds + " sec", GREY, () -> seconds = seconds == 3 ? 5 : seconds == 5 ? 10 : 3);
        button(4, 240, 60, 15, "Discard", RED, () -> { picked = ""; caption = ""; });
        button(68, 240, 60, 15, "Send to >", BLUE, () -> switchTab("send"));
    }

    private void sendPage() {
        title("Send To");
        row(36, (toStory ? "[x] " : "[ ] ") + "My Story", "", () -> toStory = !toStory);
        ListTag friends = list("friends");
        int pages = Math.max(1, (friends.size() + 5) / 6);
        index = Math.max(0, Math.min(index, pages - 1));
        for (int i = index * 6; i < Math.min(friends.size(), index * 6 + 6); i++) {
            CompoundTag c = friends.getCompound(i);
            UUID id = c.getUUID("id");
            row(58 + (i % 6) * 20, (sendTo.contains(id) ? "[x] " : "[ ] ") + c.getString("name"), "",
                    () -> { if (!sendTo.remove(id)) sendTo.add(id); });
        }
        if (pages > 1) button(36, 182, 60, 13, "More", GREY, () -> index = (index + 1) % pages);
        button(6, 232, 50, 18, "Back", GREY, () -> { sendTo.clear(); toStory = false; tab = "camera"; });
        button(60, 232, 66, 18, "Send", BLUE, () -> {
            if (!toStory && sendTo.isEmpty()) return;
            for (UUID id : sendTo) {
                CompoundTag t = snapTag();
                t.putUUID("to", id);
                send("snap", t);
            }
            if (toStory) send("story", snapTag());
            sendTo.clear();
            toStory = false;
            picked = "";
            caption = "";
            switchTab("camera");
        });
    }

    private CompoundTag snapTag() {
        CompoundTag t = tag("image", picked);
        t.putString("caption", caption);
        t.putInt("filter", filter);
        t.putInt("seconds", seconds);
        return t;
    }

    private void chatList() {
        title("Chat");
        ListTag friends = list("friends");
        if (friends.isEmpty()) text("No friends yet", 8, 42);
        int pages = Math.max(1, (friends.size() + 5) / 6);
        index = Math.max(0, Math.min(index, pages - 1));
        ListTag snaps = list("snaps");
        for (int i = index * 6; i < Math.min(friends.size(), index * 6 + 6); i++) {
            CompoundTag c = friends.getCompound(i);
            UUID id = c.getUUID("id");
            int y = 36 + (i % 6) * 29;
            CompoundTag waiting = null;
            for (int j = 0; j < snaps.size(); j++)
                if (snaps.getCompound(j).getUUID("fromId").equals(id)) { waiting = snaps.getCompound(j); break; }
            String status = waiting != null ? "New Snap - tap to view" : c.getInt("unread") > 0 ? "New Chat"
                    : c.getBoolean("online") ? "Online" : "Offline";
            int streak = c.getInt("streak");
            CompoundTag snap = waiting;
            round(4, y, W - 8, 27, 8, card());
            round(8, y + 4, 19, 19, 9, 0xFFD4A900);
            center(c.getString("name").substring(0, 1).toUpperCase(), 17.5f, y + 10, 0xFFFFFFFF, 0.9f);
            text(c.getString("name") + (streak > 0 ? " [" + streak + " day]" : ""), 31, y + 6);
            text(status, 31, y + 17, waiting != null ? RED : GREY, 0.65f);
            hit(4, y, W - 8, 27, () -> {
                if (snap != null) view(snap);
                else {
                    chatWith = id;
                    pageAt = now();
                    send("openChat", friendTag(id));
                }
            });
        }
        if (pages > 1) button(36, 214, 60, 13, "More", GREY, () -> index = (index + 1) % pages);
    }

    private void chatPage() {
        CompoundTag friend = null;
        ListTag friends = list("friends");
        for (int i = 0; i < friends.size(); i++)
            if (friends.getCompound(i).getUUID("id").equals(chatWith)) friend = friends.getCompound(i);
        if (friend == null) { chatWith = null; return; }
        back(() -> { chatWith = null; draft = ""; });
        text(friend.getString("name"), 42, 19);
        ListTag msgs = friend.getList("msgs", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, msgs.size() - 9), line = 0; i < msgs.size(); i++, line++) {
            CompoundTag m = msgs.getCompound(i);
            boolean mine = m.getBoolean("mine");
            int w = Math.min(120, (int) (font.width(m.getString("text")) * 0.7f) + 10);
            int x = mine ? W - 5 - w : 5, y = 34 + line * 20;
            round(x, y, w, 16, 8, mine ? BLUE : card());
            text(m.getString("text"), x + 5, y + 5, mine ? 0xFFFFFFFF : ink(), 0.7f);
        }
        round(5, 226, W - 10, 18, 9, card());
        String shown = draft;
        while (font.width(shown) * 0.75f > W - 30) shown = shown.substring(1);
        text(shown.isEmpty() ? "Message, then Enter" : shown + "_", 11, 232, shown.isEmpty() ? GREY : ink(), 0.75f);
    }

    private void stories() {
        title("Stories");
        ListTag stories = list("stories");
        if (stories.isEmpty()) text("No stories yet", 8, 42);
        int pages = Math.max(1, (stories.size() + 5) / 6);
        index = Math.max(0, Math.min(index, pages - 1));
        for (int i = index * 6; i < Math.min(stories.size(), index * 6 + 6); i++) {
            CompoundTag s = stories.getCompound(i);
            String name = s.getBoolean("mine") ? "My Story" : s.getString("name");
            String info = s.getBoolean("mine") ? s.getInt("views") + " views" : s.getBoolean("seen") ? "Seen" : "New";
            row(36 + (i % 6) * 22, name, info, () -> {
                view(s.getString("image"), s);
                send("viewStory", tag("id", s.getString("id")));
            });
        }
        if (pages > 1) button(36, 214, 60, 13, "More", GREY, () -> index = (index + 1) % pages);
    }

    private void view(String id, CompoundTag info) {
        viewing = id;
        caption = info.getString("caption");
        shownFilter = info.getInt("filter");
        viewTicks = info.getInt("seconds") * 20;
    }

    private void view(CompoundTag snap) {
        String id = snap.getString("image");
        view(id, snap);
        forget(id);
        expect(id);
        // "viewSnap" sends the picture itself, so image() must not request it again
        send("viewSnap", tag("image", id));
    }

    // ---------------------------------------------------------------- board games

    private void boardApp() {
        if (page.equals("play")) { offline(); return; }
        if (page.equals("match")) { match(); return; }
        String name = app.equals("connect4") ? "Connect 4" : app.substring(0, 1).toUpperCase() + app.substring(1);
        if (page.equals("levels")) {
            back(() -> subPage(""));
            text("Difficulty", 42, 19);
            for (int i = 0; i < 5; i++) {
                int n = i;
                button(16, 44 + i * 28, 100, 22, LEVELS[i], i < 2 ? GREEN : i == 2 ? BLUE : RED, () -> {
                    subPage("play");
                    level = n;
                    board = new Board(app);
                    selected = -1;
                    thinking = null;
                });
            }
        } else if (page.equals("online")) {
            back(() -> subPage(""));
            text("Online", 42, 19);
            int y = 36;
            ListTag matches = list("matches");
            for (int i = 0; i < matches.size() && y < 150; i++) {
                CompoundTag m = matches.getCompound(i);
                if (!m.getString("game").equals(app)) continue;
                boolean invited = !m.getBoolean("accepted") && m.getInt("side") == 1;
                String status = invited ? "Accept" : m.getBoolean("accepted") ? "Play" : "Waiting";
                row(y, font.plainSubstrByWidth(m.getString("name"), 70), status, () -> {
                    if (invited) send("accept", tag("match", m.getString("match")));
                    subPage("match");
                    matchId = m.getString("match");
                    selected = -1;
                });
                y += 21;
            }
            text("Invite a player", 8, y + 3, GREY, 0.7f);
            y += 14;
            ListTag online = list("gamers");
            for (int i = 0; i < online.size() && y < 236; i++, y += 21) {
                CompoundTag c = online.getCompound(i);
                row(y, font.plainSubstrByWidth(c.getString("name"), 70), "Invite", () -> {
                    CompoundTag t = friendTag(c.getUUID("id"));
                    t.putString("game", app);
                    send("invite", t);
                });
            }
        } else {
            title(name);
            icon(app, W / 2 - 28, 50, 56);
            if (!demo) button(16, 132, 100, 26, "Play Online", BLUE, () -> subPage("online"));
            button(16, 166, 100, 26, "Play Offline", GREEN, () -> subPage("levels"));
        }
    }

    private void offline() {
        back(() -> subPage("levels"));
        text(LEVELS[level], 50, 19);
        int winner = board.winner();
        if (winner < 0 && board.turn == 1) {
            if (thinking == null) {
                Board copy = board.copy();
                int l = level;
                thinking = CompletableFuture.supplyAsync(() -> copy.think(l));
                thinkAt = now();
            } else if (thinking.isDone() && now() - thinkAt > 400) {
                board.apply(thinking.join());
                thinking = null;
            }
        }
        boardView(board, 0, winner < 0 && board.turn == 0, m -> board.apply(m));
        String status = winner == 0 ? "You win!" : winner == 1 ? "Computer wins" : winner == 2 ? "Draw"
                : board.turn == 0 ? "Your turn" : "Thinking...";
        center(status, W / 2f, 188, ink(), 1f);
        button(36, 210, 60, 18, "New Game", BLUE, () -> {
            board = new Board(app);
            thinking = null;
            selected = -1;
        });
    }

    private void match() {
        back(() -> subPage("online"));
        CompoundTag m = null;
        for (int i = 0; i < list("matches").size(); i++)
            if (list("matches").getCompound(i).getString("match").equals(matchId)) m = list("matches").getCompound(i);
        if (m == null) {
            text("Game ended", 40, 60);
            return;
        }
        Board b = Board.load(app, m.getString("board"));
        int side = m.getInt("side"), winner = b.winner();
        text(m.getString("name"), 50, 19);
        boolean mine = m.getBoolean("accepted") && winner < 0 && b.turn == side;
        boardView(b, side, mine, move -> {
            CompoundTag t = tag("match", matchId);
            t.putInt("move", move);
            send("move", t);
        });
        String status = !m.getBoolean("accepted") ? "Waiting..." : winner == 2 ? "Draw"
                : winner >= 0 ? (winner == side ? "You win!" : "You lose") : mine ? "Your turn" : "Their turn";
        center(status, W / 2f, 188, ink(), 1f);
        button(36, 210, 60, 18, "Leave", RED, () -> {
            send("resign", tag("match", matchId));
            subPage("online");
        });
    }

    private void boardView(Board b, int side, boolean canMove, IntConsumer play) {
        boolean flip = side == 1 && (b.game.equals("chess") || b.game.equals("checkers"));
        int size = 128 / b.w, ox = 2, oy = 40;
        List<Integer> moves = canMove ? b.moves() : List.of();
        for (int i = 0; i < b.c.length; i++) {
            int sq = i, v = flip ? b.c.length - 1 - i : i;
            int x = ox + v % b.w * size, y = oy + v / b.w * size;
            boolean checkered = b.w == 8;
            g.fill(x, y, x + size, y + size, b.game.equals("connect4") ? 0xFF1458C8
                    : checkered ? ((i / 8 + i % 8) % 2 == 0 ? 0xFFEEEED2 : 0xFF769656) : 0xFF8E8E93);
            if (!checkered && b.game.equals("tictactoe")) g.fill(x + 1, y + 1, x + size - 1, y + size - 1, card());
            if (i == selected) g.fill(x, y, x + size, y + size, 0x90FFD60A);
            char p = b.c[i];
            int colour = Board.side(p) == 0 ? 0xFFFFFFFF : 0xFF111111;
            if (b.game.equals("connect4"))
                round(x + 2, y + 2, size - 4, size - 4, size, p == '.' ? 0xFF0B2A5E : Board.side(p) == 0 ? RED : 0xFFFFD60A);
            else if (p != '.' && b.game.equals("tictactoe"))
                center(p == 'X' ? "X" : "O", x + size / 2f, y + size / 2f - 10, p == 'X' ? BLUE : RED, 3f);
            else if (p != '.' && b.game.equals("checkers")) {
                round(x + 2, y + 2, size - 4, size - 4, size, Board.side(p) == 0 ? RED : 0xFF111111);
                if (Character.toUpperCase(p) == 'K') center("\u2605", x + size / 2f, y + 4, 0xFFFFD60A, 1f);
            } else if (p != '.') {
                String glyph = "\u265A\u265B\u265C\u265D\u265E\u265F".substring("kqrbnp".indexOf(Character.toLowerCase(p))).substring(0, 1);
                center(glyph, x + size / 2f + 0.5f, y + 3.5f, 0xFF777777, 1.4f);
                center(glyph, x + size / 2f, y + 3, colour, 1.4f);
            }
            boolean target = false;
            for (int m : moves) if (selected >= 0 && m / 100 == selected && m % 100 == sq) target = true;
            if (target) round(x + size / 2 - 3, y + size / 2 - 3, 6, 6, 3, 0xA0222222);
            hit(x, y, size, size, () -> {
                if (!canMove) return;
                for (int m : moves) {
                    boolean placing = b.game.equals("tictactoe") || b.game.equals("connect4");
                    boolean match = b.game.equals("connect4") ? m % 100 % 7 == sq % 7
                            : placing ? m % 100 == sq : m / 100 == selected && m % 100 == sq;
                    if (match) { selected = -1; play.accept(m); return; }
                }
                selected = Board.side(b.c[sq]) == side ? sq : -1;
            });
        }
    }

    // ---------------------------------------------------------------- Messages

    void showChat(String id) {
        app = "messages";
        subPage("");
        msgChat = id;
        draft = "";
    }

    private void messages() {
        CompoundTag chat = null;
        ListTag chats = list("chats");
        for (int i = 0; i < chats.size(); i++)
            if (chats.getCompound(i).getString("id").equals(msgChat)) chat = chats.getCompound(i);
        if (chat != null) { conversation(chat); return; }
        if (page.equals("new")) {
            back(() -> { subPage(""); group.clear(); });
            text("New Message", 42, 19);
            ListTag people = list("people");
            int y = 36;
            for (int i = 0; i < people.size(); i++) {
                CompoundTag c = people.getCompound(i);
                if (c.getString("number").isEmpty() || y > 204) continue;
                UUID id = c.getUUID("id");
                row(y, font.plainSubstrByWidth(c.getString("name"), 90), group.contains(id) ? "\u2714" : "",
                        () -> { if (!group.remove(id)) group.add(id); });
                y += 21;
            }
            if (y == 36) text("Nobody has a number yet", 8, 42);
            button(26, 228, 80, 18, group.size() > 1 ? "Start Group" : "Start Chat", group.isEmpty() ? GREY : BLUE, () -> {
                CompoundTag members = new CompoundTag();
                for (UUID id : group) members.putBoolean(id.toString(), true);
                CompoundTag t = new CompoundTag();
                t.put("members", members);
                send("newChat", t);
                group.clear();
            });
            return;
        }
        title("Messages");
        button(104, 19, 22, 14, "+", BLUE, () -> subPage("new"));
        for (int i = chats.size() - 1, y = 38; i >= 0 && y < 230; i--, y += 28) {
            CompoundTag c = chats.getCompound(i);
            ListTag msgs = c.getList("msgs", Tag.TAG_COMPOUND);
            round(4, y, W - 8, 26, 7, card());
            round(8, y + 5, 16, 16, 8, GREY);
            center(c.getString("title").isEmpty() ? "?" : c.getString("title").substring(0, 1), 16, y + 9, 0xFFFFFFFF, 1f);
            text(font.plainSubstrByWidth(c.getString("title"), 115), 28, y + 4);
            if (!msgs.isEmpty()) text(font.plainSubstrByWidth(msgs.getCompound(msgs.size() - 1).getString("text"), 140), 28, y + 15, GREY, 0.65f);
            String id = c.getString("id");
            hit(4, y, W - 8, 26, () -> { msgChat = id; draft = ""; pageAt = now(); });
        }
        if (chats.isEmpty()) text("No messages yet", 8, 42);
    }

    private void conversation(CompoundTag chat) {
        back(() -> { msgChat = ""; draft = ""; subPage(""); });
        String number = chat.getString("number");
        if (number.isEmpty()) text(chat.getString("title"), 42, 19);
        else {
            text(font.plainSubstrByWidth(chat.getString("title"), 40), 40, 19);
            button(74, 16, 24, 13, "Call", GREEN, () -> callFromChat(number, false));
            button(101, 16, 27, 13, "Video", BLUE, () -> callFromChat(number, true));
        }
        ListTag msgs = chat.getList("msgs", Tag.TAG_COMPOUND);
        int bottom = 232;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            CompoundTag m = msgs.getCompound(i);
            boolean mine = m.getBoolean("mine"), named = !mine && chat.getBoolean("group");
            var lines = font.getSplitter().splitLines(m.getString("text"), 120, Style.EMPTY);
            int height = lines.size() * 8 + 6, top = bottom - height;
            if (top - (named ? 8 : 0) < 32) break;
            int wide = 0;
            for (var line : lines) wide = Math.max(wide, (int) (font.width(line.getString()) * 0.75f));
            int x = mine ? W - 16 - wide : 4;
            round(x, top, wide + 12, height, 7, mine ? BLUE : dark() ? 0xFF2C2C2E : 0xFFE5E5EA);
            for (int k = 0; k < lines.size(); k++)
                text(lines.get(k).getString(), x + 6, top + 4 + k * 8, mine ? 0xFFFFFFFF : ink(), 0.75f);
            if (named) text(m.getString("from"), 8, top - 7, GREY, 0.6f);
            bottom = top - (named ? 11 : 3);
        }
        round(5, 236, W - 10, 16, 8, card());
        String shown = draft;
        while (font.width(shown) * 0.75f > 108) shown = shown.substring(1);
        text(draft.isEmpty() ? "Message" : shown + "_", 11, 241, draft.isEmpty() ? GREY : ink(), 0.75f);
    }

    private void callFromChat(String number, boolean withVideo) {
        launch("phone", W / 2f, H / 2f);
        dial = number;
        call(withVideo);
    }

    // ---------------------------------------------------------------- map

    private void mapApp() {
        var level = minecraft.level;
        var me = minecraft.player.blockPosition();
        if (now() - mapAt > 500) {
            mapAt = now();
            var pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < map.length; i++) {
                int x = me.getX() + (i % 60 - 30) * zoom, z = me.getZ() + (i / 60 - 45) * zoom;
                map[i] = 0xFF2C2C2E;
                if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                if (level.dimensionType().hasCeiling()) {
                    y = me.getY() + 1;
                    while (y > me.getY() - 24 && level.getBlockState(pos.set(x, y, z)).isAir()) y--;
                }
                pos.set(x, y, z);
                map[i] = 0xFF000000 | level.getBlockState(pos).getMapColor(level, pos).col;
            }
        }
        for (int i = 0; i < map.length; i++) {
            int x = 6 + i % 60 * 2, y = 34 + i / 60 * 2;
            g.fill(x, y, x + 2, y + 2, map[i]);
        }
        title("Map");
        // red dot is you, the white dot shows which way you face
        double yaw = Math.toRadians(minecraft.player.getYRot());
        round(63 - (int) Math.round(Math.sin(yaw) * 6), 121 + (int) Math.round(Math.cos(yaw) * 6), 3, 3, 1, 0xFFFFFFFF);
        round(61, 119, 7, 7, 3, RED);
        text("N", 63, 37, 0xFFFFFFFF, 0.8f);
        center("X " + me.getX() + "  Y " + me.getY() + "  Z " + me.getZ(), W / 2f, 218, ink(), 0.75f);
        button(30, 232, 32, 16, "+", BLUE, () -> { zoom = Math.max(1, zoom / 2); mapAt = 0; });
        button(70, 232, 32, 16, "-", BLUE, () -> { zoom = Math.min(8, zoom * 2); mapAt = 0; });
    }

    // ---------------------------------------------------------------- Blockgram

    private void gram() {
        if (!picked.isEmpty()) {
            back(() -> { picked = ""; caption = ""; });
            text("New Post", 42, 19);
            image(g, picked, 20, 34, 92, 140);
            round(5, 182, W - 10, 18, 9, card());
            text(caption.isEmpty() ? "Write a caption..." : caption + "_", 11, 188,
                    caption.isEmpty() ? GREY : ink(), 0.75f);
            button(26, 208, 80, 18, "Share", 0xFFC13584, () -> {
                CompoundTag t = tag("image", picked);
                t.putString("caption", caption);
                send("post", t);
                picked = "";
                caption = "";
            });
            return;
        }
        title("Blockgram");
        button(98, 19, 28, 14, "+", 0xFFC13584, () -> picker = id -> picked = id);
        ListTag posts = list("posts");
        if (posts.isEmpty()) {
            text("No posts yet", 8, 44);
            return;
        }
        index = Math.max(0, Math.min(index, posts.size() - 1));
        CompoundTag post = posts.getCompound(index);
        round(7, 37, 14, 14, 7, 0xFFC13584);
        text(post.getString("name"), 25, 41);
        image(g, post.getString("image"), 6, 54, 120, 148);
        boolean liked = post.getBoolean("liked");
        button(6, 207, 44, 15, liked ? "Liked" : "Like", liked ? RED : GREY,
                () -> send("like", tag("id", post.getString("id"))));
        text(post.getInt("likeCount") + " likes", 55, 212);
        text(post.getString("caption"), 8, 227);
        button(6, 240, 36, 14, "Newer", GREY, () -> { index--; pageAt = now(); });
        button(90, 240, 36, 14, "Older", GREY, () -> { index++; pageAt = now(); });
    }

    // ---------------------------------------------------------------- input

    @Override
    public void tick() {
        if (game != null) game.tick();
        if (!viewing.isEmpty() && --viewTicks <= 0) closeSnap();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int x = (int) ((mx - left) / scale), y = (int) ((my - top) / scale);
        fromBottom = y >= H - 9 && x >= 0 && x < W;
        dragStart = my;
        pressed = null;
        if (fromBottom) return true;
        if (game != null && closeAt == 0) game.click(x - 6, y - 40);
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (x >= h.x() && x < h.x() + h.w() && y >= h.y() && y < h.y() + h.h()) {
                pressed = h; // runs on release, unless this turns into a swipe
                break;
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragStart < 0) return true;
        float moved = (float) ((dragStart - my) / scale);
        if (app.equals("shop") && !fromBottom && !state.getBoolean("locked")) {
            if (Math.abs(moved) > 8) pressed = null;
            if (Math.abs(moved) >= 20) {
                scroll += moved > 0 ? 31 : -31;
                dragStart = my;
            }
            return true;
        }
        drag = fromBottom || state.getBoolean("locked") ? Math.max(0, moved) : 0;
        down = Math.max(0, -moved);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragStart < 0) return true;
        if (down > 35) {
            if (!state.getBoolean("locked")) goHome(1);
        } else if (drag > 35) swipeUp();
        else if (drag < 8 && down < 8 && pressed != null) pressed.run().run();
        dragStart = -1;
        pressed = null;
        drag = 0;
        down = 0;
        return true;
    }

    private void swipeUp() {
        if (state.getBoolean("locked")) {
            if (!keypadUp) {
                keypadUp = true;
                keypadAt = now();
            }
        } else goHome(1 - drag / H * 0.8f);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        boolean naming = app.equals("settings") && page.equals("name");
        if (naming && key == GLFW.GLFW_KEY_ENTER) saveName();
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (typingPass() && !entry.isEmpty()) entry = entry.substring(0, entry.length() - 1);
            else if (naming && !newName.isEmpty()) newName = newName.substring(0, newName.length() - 1);
            else if ((chatWith != null || !msgChat.isEmpty()) && !draft.isEmpty()) draft = draft.substring(0, draft.length() - 1);
            else if (!picked.isEmpty() && !caption.isEmpty()) caption = caption.substring(0, caption.length() - 1);
            else if ((app.equals("phone") || app.equals("telus") || app.equals("bell") || app.equals("rogers"))
                    && !dial.isEmpty()) dial = dial.substring(0, dial.length() - 1);
            else if (!code.isEmpty()) code = code.substring(0, code.length() - 1);
        }
        if (chatWith != null && !draft.isBlank()
                && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            CompoundTag t = friendTag(chatWith);
            t.putString("text", draft);
            send("chat", t);
            draft = "";
        }
        if (!msgChat.isEmpty() && !draft.isBlank()
                && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            CompoundTag t = tag("chat", msgChat);
            t.putString("text", draft);
            send("message", t);
            draft = "";
        }
        if (game != null) game.key(key);
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (!StringUtil.isAllowedChatCharacter(c)) return true;
        if (app.equals("settings") && page.equals("name") && newName.length() < 16) newName += c;
        if (typingPass() && entry.length() < 16) entry += c;
        if (!picked.isEmpty() && caption.length() < 40) caption += c;
        if (chatWith != null && draft.length() < 40) draft += c;
        if (!msgChat.isEmpty() && draft.length() < 80) draft += c;
        if ((app.equals("phone") || app.equals("telus") || app.equals("bell") || app.equals("rogers"))
                && c >= '0' && c <= '9' && dial.length() < 10) dial += c;
        return true;
    }
}
