package com.blockphone.client;

import com.blockphone.Board;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static com.blockphone.client.LaptopScreen.*;

/** The desktop versions of the phone apps. */
final class LaptopApps {
    private static final String[] LEVELS = {"Super Easy", "Easy", "Medium", "Hard", "Super Hard"};
    private static final int[] FILTERS = {0, 0x40FF8800, 0x400066FF, 0x40FF44AA, 0x80000018};
    private static final String[] FILTER_NAMES = {"No filter", "Warm", "Cool", "Pink", "Night"};
    private static LaptopScreen s;

    static LaptopWindow create(LaptopScreen screen, String id) {
        s = screen;
        return switch (id) {
            case "camera" -> new Camera();
            case "photos" -> new Photos();
            case "messages" -> new Messages();
            case "map" -> new MapApp();
            case "store" -> new Store();
            case "shop" -> new ShopApp();
            case "settings" -> new Settings();
            case "calculator" -> new Calculator();
            case "blink" -> new Blink();
            case "gram" -> new Gram();
            case "snake", "2048" -> new Arcade(id);
            default -> new BoardGame(id);
        };
    }

    private static boolean enter(int key) { return key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER; }

    private static String erase(String text, int key) {
        return key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty() ? text.substring(0, text.length() - 1) : text;
    }

    private static CompoundTag flag(String key, boolean value) {
        CompoundTag t = new CompoundTag();
        t.putBoolean(key, value);
        return t;
    }

    private static CompoundTag to(UUID id) {
        CompoundTag t = new CompoundTag();
        t.putUUID("to", id);
        return t;
    }

    private static String clip(String text, int width) { return s.font().plainSubstrByWidth(text, width); }

    private static void input(int x, int y, int w, String value, String hint, boolean focused) {
        s.box(x, y, w, 15, focused ? BLUE : GREY);
        s.box(x + 1, y + 1, w - 2, 13, card());
        String shown = value;
        while (s.font().width(shown) > w - 12) shown = shown.substring(1);
        s.text(value.isEmpty() ? hint : shown + (focused ? "_" : ""), x + 4, y + 4, value.isEmpty() ? GREY : ink());
    }

    private static void sidebar(int x, int y, int w, int h) {
        s.g.fill(x + 1, y, x + w, y + h - 2, dark() ? 0xFF29292B : 0xFFE4E4E9);
    }

    /** A grid of the photos on this laptop, scrolled by rows. */
    private static void photoGrid(LaptopWindow win, int x, int y, int w, int h, Consumer<String> choose) {
        ListTag photos = list("photos");
        if (photos.isEmpty()) {
            s.label("No photos yet. Use the Camera,", x + w / 2, y + 20, GREY);
            s.label("or pair your phone.", x + w / 2, y + 32, GREY);
            return;
        }
        int columns = Math.max(1, (w - 8) / 52), rows = (photos.size() + columns - 1) / columns;
        win.scroll = Math.min(win.scroll, Math.max(0, rows - Math.max(1, (h - 6) / 68)));
        for (int i = win.scroll * columns; i < photos.size(); i++) {
            int cx = x + 6 + (i % columns) * 52, cy = y + 4 + (i / columns - win.scroll) * 68;
            if (cy + 20 > y + h) break;
            String id = photos.getCompound(i).getString("image");
            ClientPhone.image(s.g, id, cx, cy, 48, 64);
            if (s.over(cx, cy, 48, 64)) s.g.fill(cx, cy, cx + 48, cy + 64, 0x40FFFFFF);
            s.hit(cx, cy, 48, 64, () -> choose.accept(id));
        }
    }

    /** A portrait picture as large as fits in the box. */
    private static int[] portrait(int x, int y, int w, int h) {
        int ph = Math.max(10, h), pw = ph * 33 / 50;
        if (pw > w) {
            pw = w;
            ph = pw * 50 / 33;
        }
        return new int[]{x + (w - pw) / 2, y + (h - ph) / 2, pw, ph};
    }

    private static void viewfinder(int x, int y, int w, int h, Consumer<String> shot) {
        int[] r = portrait(x, y, w, h - 26);
        s.g.fill(x + 1, y, x + w - 1, y + h - 26, 0xFF000000);
        ClientPhone.drawPreview(s.g, r[0], r[1], r[2], r[3]);
        s.button(x + w / 2 - 35, y + h - 22, 70, 18, "Take Photo", RED, () -> ClientPhone.takePhoto(shot));
    }

    // ---------------------------------------------------------------- camera and photos

    private static final class Camera extends LaptopWindow {
        private boolean front = true; // a laptop starts on its webcam
        private String last = "";

        Camera() { super("camera", 160, 190, 130, 110); }

        @Override boolean camera() { return true; }
        @Override boolean selfie() { return front; }

        @Override void draw(int x, int y, int w, int h) {
            viewfinder(x, y, w, h, photo -> last = photo);
            s.button(x + 4, y + h - 22, 30, 18, "Flip", GREY, () -> front = !front);
            if (!last.isEmpty()) {
                ClientPhone.image(s.g, last, x + w - 24, y + h - 23, 20, 20);
                s.hit(x + w - 24, y + h - 23, 20, 20, () -> s.open("photos"));
            }
        }
    }

    private static final class Photos extends LaptopWindow {
        private String open = "";

        Photos() { super("photos", 226, 170, 160, 120); }

        @Override void draw(int x, int y, int w, int h) {
            if (open.isEmpty()) {
                photoGrid(this, x, y, w, h, photo -> open = photo);
                return;
            }
            String photo = open;
            int[] r = portrait(x + 4, y + 4, w - 100, h - 8);
            ClientPhone.image(s.g, photo, r[0], r[1], r[2], r[3]);
            s.button(x + w - 92, y + 8, 86, 17, "All Photos", GREY, () -> open = "");
            s.button(x + w - 92, y + 30, 86, 17, "Wallpaper", BLUE,
                    () -> ClientPhone.send("wallpaperPhoto", tag("image", photo)));
            s.button(x + w - 92, y + 52, 86, 17, "Delete", RED, () -> {
                ClientPhone.send("deletePhoto", tag("image", photo));
                open = "";
            });
        }
    }

    // ---------------------------------------------------------------- messages

    private static final class Messages extends LaptopWindow {
        private String chat = "", draft = "";
        private boolean composing;
        private final List<UUID> group = new ArrayList<>();

        Messages() { super("messages", 270, 176, 210, 130); }

        @Override void showChat(String id) {
            chat = id;
            composing = false;
            draft = "";
        }

        @Override void draw(int x, int y, int w, int h) {
            int side = 90;
            sidebar(x, y, side, h);
            s.button(x + 5, y + 3, side - 10, 14, "New Message", BLUE, () -> {
                composing = true;
                group.clear();
            });
            ListTag chats = list("chats");
            CompoundTag current = null;
            int visible = Math.max(1, (h - 22) / 19);
            scroll = Math.min(scroll, Math.max(0, chats.size() - visible));
            for (int i = 0; i < chats.size(); i++) {
                CompoundTag c = chats.getCompound(i);
                String id = c.getString("id");
                if (id.equals(chat)) current = c;
                int row = i - scroll;
                if (row < 0 || row >= visible) continue;
                int ry = y + 20 + row * 19;
                if (id.equals(chat)) s.box(x + 3, ry, side - 6, 17, BLUE);
                s.text(clip(c.getString("title"), side - 12), x + 7, ry + 5, id.equals(chat) ? 0xFFFFFFFF : ink());
                s.hit(x + 3, ry, side - 6, 17, () -> showChat(id));
            }
            int rx = x + side + 4, rw = w - side - 8;
            if (composing) {
                compose(rx, y, rw, h);
                return;
            }
            if (state().getString("number").isEmpty()) {
                s.label("Pair your phone", rx + rw / 2, y + 24, ink());
                s.label("in Settings > Bluetooth", rx + rw / 2, y + 36, GREY);
                return;
            }
            if (current == null) {
                s.label("Pick a conversation", rx + rw / 2, y + 24, GREY);
                return;
            }
            ListTag msgs = current.getList("msgs", Tag.TAG_COMPOUND);
            int bottom = y + h - 22;
            for (int i = msgs.size() - 1; i >= 0; i--) {
                CompoundTag m = msgs.getCompound(i);
                boolean mine = m.getBoolean("mine");
                String line = (!mine && current.getBoolean("group") ? m.getString("from") + ": " : "") + m.getString("text");
                List<String> lines = new ArrayList<>();
                while (!line.isEmpty()) {
                    String part = clip(line, Math.max(30, rw - 40));
                    if (part.isEmpty()) break;
                    lines.add(part);
                    line = line.substring(part.length());
                }
                int high = lines.size() * 9 + 5, topY = bottom - high;
                if (topY < y + 2) break;
                int wide = 0;
                for (String part : lines) wide = Math.max(wide, s.font().width(part));
                int bx = mine ? rx + rw - wide - 10 : rx;
                s.box(bx, topY, wide + 10, high, mine ? BLUE : dark() ? 0xFF3A3A3C : 0xFFE5E5EA);
                for (int k = 0; k < lines.size(); k++)
                    s.text(lines.get(k), bx + 5, topY + 3 + k * 9, mine ? 0xFFFFFFFF : ink());
                bottom = topY - 3;
            }
            input(rx, y + h - 19, rw, draft, "Message, then Enter", true);
        }

        private void compose(int rx, int y, int rw, int h) {
            s.text("To:", rx, y + 6, ink());
            ListTag people = list("people");
            int ry = y + 18;
            for (int i = 0; i < people.size() && ry < y + h - 34; i++) {
                CompoundTag p = people.getCompound(i);
                if (p.getString("number").isEmpty()) continue;
                UUID id = p.getUUID("id");
                s.button(rx, ry, rw, 13, (group.contains(id) ? "\u2714 " : "") + p.getString("name"),
                        group.contains(id) ? GREEN : GREY, () -> { if (!group.remove(id)) group.add(id); });
                ry += 15;
            }
            s.button(rx, y + h - 19, rw / 2 - 2, 15, "Cancel", GREY, () -> composing = false);
            s.button(rx + rw / 2 + 2, y + h - 19, rw / 2 - 2, 15, "Start", BLUE, () -> {
                if (group.isEmpty()) return;
                CompoundTag members = new CompoundTag();
                for (UUID id : group) members.putBoolean(id.toString(), true);
                CompoundTag t = new CompoundTag();
                t.put("members", members);
                ClientPhone.send("newChat", t);
                composing = false;
            });
        }

        @Override void type(char c) { if (!chat.isEmpty() && draft.length() < 80) draft += c; }

        @Override void key(int key) {
            draft = erase(draft, key);
            if (enter(key) && !draft.isBlank() && !chat.isEmpty()) {
                CompoundTag t = tag("chat", chat);
                t.putString("text", draft);
                ClientPhone.send("message", t);
                draft = "";
            }
        }
    }

    // ---------------------------------------------------------------- map

    private static final class MapApp extends LaptopWindow {
        private int[] colours = new int[0];
        private int columns, rows, zoom = 1;
        private long drawnAt;

        MapApp() { super("map", 190, 160, 110, 100); }

        @Override void draw(int x, int y, int w, int h) {
            int c = Math.max(1, (w - 8) / 2), r = Math.max(1, (h - 8) / 2);
            var level = s.mc().level;
            var me = s.mc().player.blockPosition();
            if (c != columns || r != rows || System.currentTimeMillis() - drawnAt > 700) {
                columns = c;
                rows = r;
                drawnAt = System.currentTimeMillis();
                colours = new int[c * r];
                var pos = new BlockPos.MutableBlockPos();
                for (int i = 0; i < colours.length; i++) {
                    int wx = me.getX() + (i % c - c / 2) * zoom, wz = me.getZ() + (i / c - r / 2) * zoom;
                    colours[i] = 0xFF2C2C2E;
                    if (!level.getChunkSource().hasChunk(wx >> 4, wz >> 4)) continue;
                    int wy = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
                    if (level.dimensionType().hasCeiling()) {
                        wy = me.getY() + 1;
                        while (wy > me.getY() - 24 && level.getBlockState(pos.set(wx, wy, wz)).isAir()) wy--;
                    }
                    pos.set(wx, wy, wz);
                    colours[i] = 0xFF000000 | level.getBlockState(pos).getMapColor(level, pos).col;
                }
            }
            for (int i = 0; i < colours.length; i++) {
                int px = x + 4 + i % columns * 2, py = y + 4 + i / columns * 2;
                s.g.fill(px, py, px + 2, py + 2, colours[i]);
            }
            s.disc(x + 4 + columns / 2 * 2 - 3, y + 4 + rows / 2 * 2 - 3, 7, RED);
            s.text("X " + me.getX() + " Z " + me.getZ(), x + 8, y + h - 14, 0xFFFFFFFF);
            s.button(x + w - 42, y + h - 20, 16, 15, "+", BLUE, () -> { zoom = Math.max(1, zoom / 2); drawnAt = 0; });
            s.button(x + w - 23, y + h - 20, 16, 15, "-", BLUE, () -> { zoom = Math.min(8, zoom * 2); drawnAt = 0; });
        }
    }

    // ---------------------------------------------------------------- app store and shop

    private static final class Store extends LaptopWindow {
        Store() { super("store", 220, 180, 180, 100); }

        @Override void draw(int x, int y, int w, int h) {
            List<String[]> apps = new ArrayList<>();
            for (String[] app : APPS) if (!app[2].isEmpty()) apps.add(app);
            int visible = Math.max(1, (h - 6) / 24);
            scroll = Math.min(scroll, Math.max(0, apps.size() - visible));
            for (int i = 0; i < visible && i + scroll < apps.size(); i++) {
                String id = apps.get(i + scroll)[0];
                int ry = y + 4 + i * 24;
                boolean has = installed(id);
                s.box(x + 5, ry, w - 10, 22, card());
                s.appIcon(id, x + 9, ry + 2, 18);
                s.text(appName(id), x + 32, ry + 7, ink());
                s.button(x + w - 48, ry + 4, 38, 14, has ? "Open" : "Get", has ? GREY : BLUE, () -> {
                    if (has) s.open(id);
                    else ClientPhone.send("install", tag("app", id));
                });
                if (has) s.button(x + w - 104, ry + 4, 52, 14, "Uninstall", RED,
                        () -> ClientPhone.send("uninstall", tag("app", id)));
            }
        }
    }

    private static final class ShopApp extends LaptopWindow {
        ShopApp() { super("shop", 250, 170, 130, 100); }

        @Override void draw(int x, int y, int w, int h) {
            int count = com.blockphone.Shop.DEALS.length;
            int columns = Math.max(1, (w - 6) / 120), rows = (count + columns - 1) / columns;
            int visible = Math.max(1, (h - 6) / 32);
            scroll = Math.min(scroll, Math.max(0, rows - visible));
            int cw = (w - 6) / columns;
            for (int i = scroll * columns; i < count && i < (scroll + visible) * columns; i++) {
                int n = i;
                var deal = com.blockphone.Shop.DEALS[i];
                var stack = com.blockphone.CrateBlock.contents(i);
                int cx = x + 3 + i % columns * cw, cy = y + 4 + (i / columns - scroll) * 32;
                s.box(cx + 1, cy, cw - 2, 29, card());
                s.g.renderItem(stack, cx + 5, cy + 6);
                s.text(clip(deal.count() + "x " + stack.getHoverName().getString(), cw - 30), cx + 25, cy + 5, ink());
                s.text(deal.price() + " iron", cx + 25, cy + 17, GREY);
                s.button(cx + cw - 34, cy + 14, 28, 12, "Buy", 0xFFFF9500, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putInt("deal", n);
                    ClientPhone.send("buy", t);
                });
            }
        }
    }

    // ---------------------------------------------------------------- settings

    private static final class Settings extends LaptopWindow {
        private static final String[] PANES = {"Wi-Fi", "Bluetooth", "Appearance", "Wallpaper", "Lock Screen", "General"};
        private String pane = "Wi-Fi", field = "", entry = "", first = "", netKey = "", note = "";
        private UUID pairing;
        private int length;

        Settings() { super("settings", 260, 180, 240, 160); }

        private void clear() {
            field = "";
            entry = "";
            first = "";
            note = "";
        }

        @Override void draw(int x, int y, int w, int h) {
            sidebar(x, y, 74, h);
            for (int i = 0; i < PANES.length; i++) {
                String name = PANES[i];
                int ry = y + 4 + i * 17;
                if (pane.equals(name)) s.box(x + 4, ry, 67, 15, BLUE);
                s.text(name, x + 8, ry + 4, pane.equals(name) ? 0xFFFFFFFF : ink());
                s.hit(x + 4, ry, 67, 15, () -> {
                    pane = name;
                    scroll = 0;
                    clear();
                    ClientPhone.send("refresh");
                });
            }
            int cx = x + 82, cw = w - 90;
            s.text(pane, cx, y + 6, ink());
            switch (pane) {
                case "Wi-Fi" -> wifi(cx, y, cw);
                case "Bluetooth" -> bluetooth(cx, y, cw);
                case "Appearance" -> {
                    theme(cx, y + 24, false);
                    theme(cx + 76, y + 24, true);
                }
                case "Wallpaper" -> wallpapers(cx, y, cw, h);
                case "Lock Screen" -> lock(cx, y);
                default -> {
                    s.text("Laptop name", cx, y + 22, GREY);
                    input(cx, y + 34, cw, field.equals("name") ? entry : state().getString("name"), "", field.equals("name"));
                    s.hit(cx, y + 34, cw, 15, () -> {
                        if (!field.equals("name")) entry = state().getString("name");
                        field = "name";
                    });
                    s.button(cx, y + 56, 60, 15, "Save", BLUE, this::submit);
                }
            }
        }

        private void toggle(int cx, int y, int cw, boolean on, String kind) {
            s.box(cx + cw - 28, y + 4, 28, 13, on ? GREEN : GREY);
            s.g.fill(cx + cw - (on ? 12 : 26), y + 6, cx + cw - (on ? 2 : 16), y + 15, 0xFFFFFFFF);
            s.hit(cx + cw - 28, y + 4, 28, 13, () -> ClientPhone.send(kind, flag("on", !on)));
        }

        private void password(int cx, int y, int cw, String title) {
            s.text(title, cx, y + 22, GREY);
            input(cx, y + 34, cw, "*".repeat(entry.length()), "", true);
            s.button(cx, y + 56, 60, 15, "OK", BLUE, this::submit);
            s.button(cx + 66, y + 56, 60, 15, "Cancel", GREY, this::clear);
        }

        private void wifi(int cx, int y, int cw) {
            boolean on = !state().getBoolean("wifiOff");
            toggle(cx, y, cw, on, "wifiOn");
            if (!on) return;
            if (field.equals("wifi")) {
                password(cx, y, cw, "Network password");
                return;
            }
            ListTag nets = list("networks");
            if (nets.isEmpty()) s.text("No networks in range", cx, y + 24, GREY);
            for (int i = 0; i < nets.size(); i++) {
                CompoundTag n = nets.getCompound(i);
                boolean joined = n.getBoolean("joined"), locked = n.getBoolean("locked");
                String key = n.getString("key");
                int ry = y + 22 + i * 18;
                s.box(cx, ry, cw, 16, card());
                s.text(clip(n.getString("name"), cw - 60), cx + 5, ry + 4, ink());
                String status = joined ? (locked ? "Forget" : "Connected") : "Join...";
                s.text(status, cx + cw - 5 - s.font().width(status), ry + 4, joined ? BLUE : GREY);
                s.hit(cx, ry, cw, 16, () -> {
                    if (joined && locked) ClientPhone.send("forget", tag("key", key));
                    else if (!joined) {
                        field = "wifi";
                        netKey = key;
                        entry = "";
                    }
                });
            }
        }

        private void bluetooth(int cx, int y, int cw) {
            boolean on = !state().getBoolean("btOff");
            toggle(cx, y, cw, on, "bt");
            if (!on) return;
            if (field.equals("pair")) {
                password(cx, y, cw, "Phone passcode");
                return;
            }
            String paired = state().getString("linkName");
            int ry = y + 22;
            if (!paired.isEmpty()) {
                s.box(cx, ry, cw, 30, card());
                s.text(clip(paired, cw - 60), cx + 5, ry + 5, ink());
                s.text(state().getBoolean("linked") ? "Connected" : "Out of range or off", cx + 5, ry + 17,
                        state().getBoolean("linked") ? GREEN : GREY);
                s.button(cx + cw - 50, ry + 8, 46, 14, "Forget", RED, () -> ClientPhone.send("unpair"));
                ry += 36;
            }
            s.text("Your phones", cx, ry, GREY);
            ry += 11;
            ListTag devices = list("devices");
            if (devices.isEmpty()) s.text("Carry a phone to pair it", cx, ry, ink());
            for (int i = 0; i < Math.min(4, devices.size()); i++, ry += 18) {
                CompoundTag device = devices.getCompound(i);
                UUID id = device.getUUID("id");
                boolean secured = device.getBoolean("hasPass");
                s.button(cx, ry, cw, 16, "Pair " + device.getString("name"), BLUE, () -> {
                    pairing = id;
                    entry = "";
                    if (secured) field = "pair";
                    else submitPair();
                });
            }
        }

        private void submitPair() {
            CompoundTag t = tag("code", entry);
            t.putUUID("phone", pairing);
            ClientPhone.send("pair", t);
            clear();
        }

        private void wallpapers(int cx, int y, int cw, int h) {
            if (field.equals("myphotos")) {
                s.button(cx + cw - 40, y + 3, 40, 13, "Back", GREY, this::clear);
                photoGrid(this, cx - 6, y + 18, cw + 6, h - 20, photo -> {
                    ClientPhone.send("wallpaperPhoto", tag("image", photo));
                    clear();
                });
                return;
            }
            for (int i = 0; i < WALLPAPERS.length; i++) {
                int n = i, sx = cx + i % 3 * 50, sy = y + 22 + i / 3 * 36;
                if (state().getString("wallpaperImage").isEmpty() && state().getInt("wallpaper") == i)
                    s.box(sx - 2, sy - 2, 48, 32, BLUE);
                s.g.fillGradient(sx, sy, sx + 44, sy + 28, WALLPAPERS[i][0], WALLPAPERS[i][1]);
                s.hit(sx, sy, 44, 28, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putInt("index", n);
                    ClientPhone.send("wallpaper", t);
                });
            }
            s.button(cx, y + 100, 90, 16, "My Photos", BLUE, () -> {
                field = "myphotos";
                scroll = 0;
            });
        }

        private void lock(int cx, int y) {
            int current = state().getBoolean("hasPass") ? state().getInt("passLen") : 0;
            if (field.equals("code")) {
                s.text(first.isEmpty() ? "New passcode" : "Type it again", cx, y + 22, GREY);
                input(cx, y + 34, 110, "*".repeat(entry.length()), "", true);
                s.button(cx, y + 56, 60, 15, "Cancel", GREY, this::clear);
            } else {
                s.button(cx, y + 22, 110, 16, "No passcode", current == 0 ? BLUE : GREY,
                        () -> ClientPhone.send("setPass", tag("code", "")));
                s.button(cx, y + 42, 110, 16, "4-digit passcode", current == 4 ? BLUE : GREY, () -> newCode(4));
                s.button(cx, y + 62, 110, 16, "6-digit passcode", current == 6 ? BLUE : GREY, () -> newCode(6));
                if (current > 0) s.button(cx, y + 86, 110, 16, "Change passcode", GREEN, () -> newCode(current));
            }
            if (!note.isEmpty()) s.text(note, cx, y + 110, RED);
        }

        private void newCode(int digits) {
            clear();
            length = digits;
            field = "code";
        }

        private void theme(int x, int y, boolean night) {
            if (dark() == night) s.box(x - 2, y - 2, 70, 50, BLUE);
            s.box(x, y, 66, 46, night ? 0xFF1E1E20 : 0xFFF2F2F5);
            s.g.fill(x + 6, y + 8, x + 60, y + 18, night ? 0xFF3A3A3C : 0xFFD8D8DE);
            s.label(night ? "Dark" : "Light", x + 33, y + 30, night ? 0xFFFFFFFF : 0xFF111111);
            s.hit(x, y, 66, 46, () -> {
                state().putBoolean("dark", night);
                ClientPhone.send("dark", flag("on", night));
            });
        }

        private void submit() {
            if (field.equals("wifi")) {
                CompoundTag t = tag("key", netKey);
                t.putString("pass", entry);
                ClientPhone.send("join", t);
                clear();
            } else if (field.equals("pair")) submitPair();
            else if (field.equals("name")) {
                if (!entry.isBlank()) ClientPhone.send("rename", tag("name", entry));
                clear();
            }
        }

        @Override void key(int key) {
            entry = erase(entry, key);
            if (enter(key)) submit();
        }

        @Override void type(char c) {
            if (field.equals("code")) {
                if (c < '0' || c > '9') return;
                entry += c;
                note = "";
                if (entry.length() < length) return;
                if (first.isEmpty()) first = entry;
                else if (first.equals(entry)) {
                    ClientPhone.send("setPass", tag("code", entry));
                    clear();
                    return;
                } else {
                    note = "Didn't match, start again";
                    first = "";
                }
                entry = "";
            } else if ((field.equals("wifi") || field.equals("pair") || field.equals("name")) && entry.length() < 16) entry += c;
        }
    }

    // ---------------------------------------------------------------- calculator

    private static final class Calculator extends LaptopWindow {
        private String shown = "0";
        private double stored;
        private char op;
        private boolean fresh = true;

        Calculator() { super("calculator", 124, 146, 100, 120); }

        @Override void draw(int x, int y, int w, int h) {
            s.box(x + 6, y + 4, w - 12, 20, 0xFF222428);
            s.text(shown, x + w - 11 - s.font().width(shown), y + 10, 0xFFFFFFFF);
            String keys = "789/456*123-C0=+";
            int kw = (w - 10) / 4, kh = (h - 32) / 4;
            for (int i = 0; i < keys.length(); i++) {
                char k = keys.charAt(i);
                s.button(x + 6 + i % 4 * kw, y + 28 + i / 4 * kh, kw - 2, kh - 2, String.valueOf(k),
                        Character.isDigit(k) ? GREY : 0xFFFF9F0A, () -> press(k));
            }
        }

        @Override void type(char c) { if ("0123456789+-*/=".indexOf(c) >= 0) press(c); }

        @Override void key(int key) { if (enter(key)) press('='); }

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
    }

    // ---------------------------------------------------------------- Blink

    private static final class Blink extends LaptopWindow {
        private String tab = "Camera", picked = "", caption = "", viewing = "", shownCaption = "", draft = "";
        private int filter, shownFilter, seconds = 5, viewTicks;
        private boolean toStory;
        private final List<UUID> sendTo = new ArrayList<>();
        private UUID friend;

        Blink() { super("blink", 250, 190, 200, 150); }

        @Override boolean camera() { return tab.equals("Camera") && picked.isEmpty() && viewing.isEmpty(); }
        @Override boolean selfie() { return true; }

        @Override void draw(int x, int y, int w, int h) {
            sidebar(x, y, 56, h);
            String[] tabs = {"Camera", "Chat", "Stories"};
            for (int i = 0; i < tabs.length; i++) {
                String name = tabs[i];
                s.button(x + 4, y + 4 + i * 18, 48, 15, name, tab.equals(name) ? 0xFFC9A400 : GREY, () -> {
                    closeView();
                    tab = name;
                    picked = "";
                    friend = null;
                    scroll = 0;
                });
            }
            int cx = x + 60, cw = w - 64;
            if (!viewing.isEmpty()) {
                int[] r = portrait(cx, y + 4, cw, h - 30);
                ClientPhone.image(s.g, viewing, r[0], r[1], r[2], r[3]);
                s.g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], FILTERS[Math.floorMod(shownFilter, FILTERS.length)]);
                s.label(shownCaption, cx + cw / 2, y + h - 22, ink());
                s.label("Gone in " + (viewTicks / 20 + 1) + "s", cx + cw / 2, y + h - 11, GREY);
                return;
            }
            if (!picked.isEmpty()) {
                edit(cx, y, cw, h);
                return;
            }
            switch (tab) {
                case "Chat" -> chats(cx, y, cw, h);
                case "Stories" -> stories(cx, y, cw, h);
                default -> viewfinder(cx, y + 2, cw, h - 2, photo -> {
                    picked = photo;
                    caption = "";
                });
            }
        }

        private void edit(int cx, int y, int cw, int h) {
            int[] r = portrait(cx, y + 4, cw / 2, h - 30);
            ClientPhone.image(s.g, picked, r[0], r[1], r[2], r[3]);
            s.g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], FILTERS[filter]);
            int sx = cx + cw / 2 + 4, sw = cw / 2 - 6;
            s.button(sx, y + 4, sw, 13, FILTER_NAMES[filter], GREY, () -> filter = (filter + 1) % FILTERS.length);
            s.button(sx, y + 19, sw, 13, seconds + " sec", GREY, () -> seconds = seconds == 3 ? 5 : seconds == 5 ? 10 : 3);
            s.button(sx, y + 34, sw, 13, "My Story", toStory ? GREEN : GREY, () -> toStory = !toStory);
            ListTag friends = list("friends");
            for (int i = scroll, ry = y + 49; i < friends.size() && ry < y + h - 44; i++, ry += 15) {
                CompoundTag f = friends.getCompound(i);
                UUID id = f.getUUID("id");
                s.button(sx, ry, sw, 13, f.getString("name"), sendTo.contains(id) ? GREEN : GREY,
                        () -> { if (!sendTo.remove(id)) sendTo.add(id); });
            }
            input(cx, y + h - 22, cw - 92, caption, "Caption", true);
            s.button(cx + cw - 88, y + h - 22, 42, 15, "Discard", RED, () -> picked = "");
            s.button(cx + cw - 42, y + h - 22, 40, 15, "Send", BLUE, () -> {
                if (!toStory && sendTo.isEmpty()) return;
                for (UUID id : sendTo) {
                    CompoundTag t = snap();
                    t.putUUID("to", id);
                    ClientPhone.send("snap", t);
                }
                if (toStory) ClientPhone.send("story", snap());
                sendTo.clear();
                toStory = false;
                picked = "";
            });
        }

        private CompoundTag snap() {
            CompoundTag t = tag("image", picked);
            t.putString("caption", caption);
            t.putInt("filter", filter);
            t.putInt("seconds", seconds);
            return t;
        }

        private void view(CompoundTag info) {
            viewing = info.getString("image");
            shownCaption = info.getString("caption");
            shownFilter = info.getInt("filter");
            viewTicks = info.getInt("seconds") * 20;
        }

        private void chats(int cx, int y, int cw, int h) {
            ListTag friends = list("friends"), snaps = list("snaps");
            CompoundTag open = null;
            for (int i = 0; i < friends.size(); i++)
                if (friends.getCompound(i).getUUID("id").equals(friend)) open = friends.getCompound(i);
            if (open != null) {
                s.button(cx, y + 3, 30, 12, "Back", GREY, () -> friend = null);
                s.text(open.getString("name"), cx + 36, y + 5, ink());
                ListTag msgs = open.getList("msgs", Tag.TAG_COMPOUND);
                int fit = Math.max(1, (h - 40) / 11);
                for (int i = Math.max(0, msgs.size() - fit), row = 0; i < msgs.size(); i++, row++) {
                    CompoundTag m = msgs.getCompound(i);
                    String line = (m.getBoolean("mine") ? "Me: " : "") + m.getString("text");
                    s.text(clip(line, cw - 4), cx, y + 19 + row * 11, m.getBoolean("mine") ? BLUE : ink());
                }
                input(cx, y + h - 19, cw, draft, "Message, then Enter", true);
                return;
            }
            if (friends.isEmpty()) s.text("No friends yet", cx, y + 8, GREY);
            for (int i = scroll, ry = y + 4; i < friends.size() && ry < y + h - 18; i++, ry += 19) {
                CompoundTag f = friends.getCompound(i);
                UUID id = f.getUUID("id");
                CompoundTag waiting = null;
                for (int j = 0; j < snaps.size(); j++)
                    if (snaps.getCompound(j).getUUID("fromId").equals(id)) { waiting = snaps.getCompound(j); break; }
                CompoundTag snap = waiting;
                String status = snap != null ? "New Snap" : f.getInt("unread") > 0 ? "New Chat" : "Chat";
                s.button(cx, ry, cw, 16, f.getString("name") + "  -  " + status, snap != null ? RED : GREY, () -> {
                    if (snap == null) {
                        friend = id;
                        ClientPhone.send("openChat", to(id));
                        return;
                    }
                    view(snap);
                    ClientPhone.forget(viewing);
                    ClientPhone.expect(viewing);
                    ClientPhone.send("viewSnap", tag("image", viewing));
                });
            }
        }

        private void stories(int cx, int y, int cw, int h) {
            ListTag stories = list("stories");
            if (stories.isEmpty()) s.text("No stories yet", cx, y + 8, GREY);
            for (int i = scroll, ry = y + 4; i < stories.size() && ry < y + h - 18; i++, ry += 19) {
                CompoundTag story = stories.getCompound(i);
                String name = story.getBoolean("mine") ? "My Story - " + story.getInt("views") + " views"
                        : story.getString("name");
                s.button(cx, ry, cw, 16, name, story.getBoolean("seen") || story.getBoolean("mine") ? GREY : 0xFF7B1FA2, () -> {
                    view(story);
                    ClientPhone.send("viewStory", tag("id", story.getString("id")));
                });
            }
        }

        private void closeView() {
            if (!viewing.isEmpty()) ClientPhone.forget(viewing);
            viewing = "";
        }

        @Override void closed() { closeView(); }

        @Override void tick() { if (!viewing.isEmpty() && --viewTicks <= 0) closeView(); }

        @Override void type(char c) {
            if (!picked.isEmpty()) { if (caption.length() < 40) caption += c; }
            else if (friend != null && draft.length() < 40) draft += c;
        }

        @Override void key(int key) {
            if (!picked.isEmpty()) caption = erase(caption, key);
            else draft = erase(draft, key);
            if (enter(key) && friend != null && picked.isEmpty() && !draft.isBlank()) {
                CompoundTag t = to(friend);
                t.putString("text", draft);
                ClientPhone.send("chat", t);
                draft = "";
            }
        }
    }

    // ---------------------------------------------------------------- Blockgram

    private static final class Gram extends LaptopWindow {
        private boolean posting;
        private String picked = "", caption = "";

        Gram() { super("gram", 250, 190, 180, 150); }

        @Override void draw(int x, int y, int w, int h) {
            if (posting && picked.isEmpty()) {
                s.button(x + 5, y + 3, 40, 13, "Back", GREY, () -> posting = false);
                photoGrid(this, x, y + 18, w, h - 20, photo -> picked = photo);
                return;
            }
            if (posting) {
                int[] r = portrait(x + 4, y + 4, w - 8, h - 30);
                ClientPhone.image(s.g, picked, r[0], r[1], r[2], r[3]);
                input(x + 5, y + h - 21, w - 100, caption, "Caption", true);
                s.button(x + w - 90, y + h - 21, 40, 15, "Cancel", GREY, () -> { posting = false; picked = ""; });
                s.button(x + w - 46, y + h - 21, 40, 15, "Share", 0xFFC13584, () -> {
                    CompoundTag t = tag("image", picked);
                    t.putString("caption", caption);
                    ClientPhone.send("post", t);
                    posting = false;
                    picked = "";
                    caption = "";
                });
                return;
            }
            s.button(x + 5, y + 3, 60, 13, "+ New Post", 0xFFC13584, () -> {
                posting = true;
                picked = "";
                scroll = 0;
            });
            ListTag posts = list("posts");
            if (posts.isEmpty()) {
                s.text("No posts yet", x + 8, y + 24, GREY);
                return;
            }
            int columns = Math.max(1, (w - 8) / 110), rows = (posts.size() + columns - 1) / columns;
            scroll = Math.min(scroll, rows - 1);
            int cw = (w - 8) / columns;
            for (int i = scroll * columns; i < posts.size(); i++) {
                CompoundTag post = posts.getCompound(i);
                int cx = x + 4 + i % columns * cw, cy = y + 20 + (i / columns - scroll) * 140;
                if (cy > y + h) break;
                s.box(cx + 2, cy, cw - 4, 136, card());
                s.text(clip(post.getString("name"), cw - 14), cx + 7, cy + 4, ink());
                ClientPhone.image(s.g, post.getString("image"), cx + 7, cy + 15, cw - 14, 92);
                s.text(clip(post.getString("caption"), cw - 14), cx + 7, cy + 110, ink());
                boolean liked = post.getBoolean("liked");
                s.button(cx + 7, cy + 121, 44, 12, (liked ? "Liked " : "Like ") + post.getInt("likeCount"),
                        liked ? RED : GREY, () -> ClientPhone.send("like", tag("id", post.getString("id"))));
            }
        }

        @Override void type(char c) { if (posting && !picked.isEmpty() && caption.length() < 40) caption += c; }
        @Override void key(int key) { caption = erase(caption, key); }
    }

    // ---------------------------------------------------------------- games

    private static final class Arcade extends LaptopWindow {
        private Games.Game game;

        Arcade(String id) {
            super(id, 150, 190, 100, 110);
            game = Games.create(id);
        }

        @Override void draw(int x, int y, int w, int h) {
            float size = Math.max(0.4f, Math.min((w - 12) / 130f, (h - 30) / 140f));
            s.g.fill(x + 1, y, x + w - 1, y + h - 2, 0xFF101014);
            s.g.pose().pushPose();
            s.g.pose().translate(x + (w - 120 * size) / 2, y + 6, 0);
            s.g.pose().scale(size, size, 1);
            game.render(s.g, s.font(), 0, 0);
            s.g.pose().popPose();
            s.button(x + w / 2 - 35, y + h - 20, 70, 15, "New Game", BLUE, () -> game = Games.create(id));
        }

        @Override void tick() { if (!minimized) game.tick(); }
        @Override void key(int key) { game.key(key); }
    }

    private static final class BoardGame extends LaptopWindow {
        private String mode = "menu", matchId = "";
        private Board board;
        private int level, selected = -1;
        private CompletableFuture<Integer> thinking;
        private long thinkAt;

        BoardGame(String id) { super(id, 250, 170, 200, 140); }

        @Override void draw(int x, int y, int w, int h) {
            int side = 98, space = Math.min(h - 8, w - side - 12);
            int bx = x + 5, by = y + 4, px = x + w - side - 3;
            CompoundTag match = null;
            ListTag matches = list("matches");
            for (int i = 0; i < matches.size(); i++)
                if (matches.getCompound(i).getString("match").equals(matchId)) match = matches.getCompound(i);
            if (mode.equals("cpu")) {
                computer(bx, by, space, px, y, h);
                return;
            }
            if (mode.equals("match") && match != null) {
                match(match, bx, by, space, px, y, h);
                return;
            }
            board(new Board(id), bx, by, space, 0, false, m -> { });
            if (mode.equals("levels")) {
                for (int i = 0; i < LEVELS.length; i++) {
                    int n = i;
                    s.button(px, y + 4 + i * 18, side, 15, LEVELS[i], i < 2 ? GREEN : i == 2 ? BLUE : RED, () -> {
                        level = n;
                        board = new Board(id);
                        selected = -1;
                        thinking = null;
                        mode = "cpu";
                    });
                }
                s.button(px, y + h - 19, side, 15, "Back", GREY, () -> mode = "menu");
            } else if (mode.equals("menu")) {
                s.button(px, y + 24, side, 20, "Play Computer", GREEN, () -> mode = "levels");
                s.button(px, y + 50, side, 20, "Play Online", BLUE, () -> {
                    mode = "online";
                    ClientPhone.send("refresh");
                });
            } else online(px, y, h, side);
        }

        private void online(int px, int y, int h, int side) {
            int row = y + 4, last = y + h - 36;
            if (!state().getBoolean("wifi")) {
                s.label("No Wi-Fi", px + side / 2, row + 10, RED);
                s.button(px, row + 26, side, 15, "Settings", BLUE, () -> s.open("settings"));
            } else {
                ListTag matches = list("matches");
                for (int i = 0; i < matches.size() && row <= last; i++) {
                    CompoundTag m = matches.getCompound(i);
                    if (!m.getString("game").equals(id)) continue;
                    boolean invited = !m.getBoolean("accepted") && m.getInt("side") == 1;
                    String what = invited ? "Accept " : m.getBoolean("accepted") ? "Play " : "Sent ";
                    s.button(px, row, side, 14, what + m.getString("name"), invited ? GREEN : BLUE, () -> {
                        if (invited) ClientPhone.send("accept", tag("match", m.getString("match")));
                        matchId = m.getString("match");
                        selected = -1;
                        mode = "match";
                    });
                    row += 16;
                }
                ListTag gamers = list("gamers");
                for (int i = 0; i < gamers.size() && row <= last; i++, row += 16) {
                    CompoundTag other = gamers.getCompound(i);
                    UUID them = other.getUUID("id");
                    s.button(px, row, side, 14, "Invite " + other.getString("name"), GREY, () -> {
                        CompoundTag t = tag("game", id);
                        t.putUUID("to", them);
                        ClientPhone.send("invite", t);
                    });
                }
                if (row == y + 4) s.label("Nobody online", px + side / 2, row + 14, GREY);
            }
            s.button(px, y + h - 19, side, 15, "Back", GREY, () -> mode = "menu");
        }

        private void computer(int bx, int by, int space, int px, int y, int h) {
            int winner = board.winner();
            if (winner < 0 && board.turn == 1) {
                if (thinking == null) {
                    Board copy = board.copy();
                    int strength = level;
                    thinking = CompletableFuture.supplyAsync(() -> copy.think(strength));
                    thinkAt = System.currentTimeMillis();
                } else if (thinking.isDone() && System.currentTimeMillis() - thinkAt > 400) {
                    board.apply(thinking.join());
                    thinking = null;
                }
            }
            board(board, bx, by, space, 0, winner < 0 && board.turn == 0, m -> board.apply(m));
            s.label(LEVELS[level], px + 49, y + 10, GREY);
            s.label(winner == 0 ? "You win!" : winner == 1 ? "Computer wins" : winner == 2 ? "Draw"
                    : board.turn == 0 ? "Your turn" : "Thinking...", px + 49, y + 26, ink());
            s.button(px, y + h - 37, 98, 15, "New Game", BLUE, () -> {
                board = new Board(id);
                thinking = null;
                selected = -1;
            });
            s.button(px, y + h - 19, 98, 15, "Menu", GREY, () -> mode = "menu");
        }

        private void match(CompoundTag m, int bx, int by, int space, int px, int y, int h) {
            Board b = Board.load(id, m.getString("board"));
            int side = m.getInt("side"), winner = b.winner();
            boolean mine = m.getBoolean("accepted") && winner < 0 && b.turn == side;
            board(b, bx, by, space, side, mine, move -> {
                CompoundTag t = tag("match", matchId);
                t.putInt("move", move);
                ClientPhone.send("move", t);
            });
            s.label(clip("vs " + m.getString("name"), 98), px + 49, y + 10, GREY);
            s.label(!m.getBoolean("accepted") ? "Waiting..." : winner == 2 ? "Draw"
                    : winner >= 0 ? (winner == side ? "You win!" : "You lose") : mine ? "Your turn" : "Their turn",
                    px + 49, y + 26, ink());
            s.button(px, y + h - 37, 98, 15, "Leave Game", RED, () -> {
                ClientPhone.send("resign", tag("match", matchId));
                mode = "online";
            });
            s.button(px, y + h - 19, 98, 15, "Back", GREY, () -> mode = "online");
        }

        private void board(Board b, int ox, int oy, int space, int side, boolean canMove, java.util.function.IntConsumer move) {
            boolean chess = b.game.equals("chess"), checkers = b.game.equals("checkers"), four = b.game.equals("connect4");
            boolean flip = side == 1 && (chess || checkers);
            int size = Math.max(8, space / Math.max(b.w, b.h));
            float unit = size / 18f;
            List<Integer> moves = canMove ? b.moves() : List.of();
            for (int i = 0; i < b.c.length; i++) {
                int sq = i, v = flip ? b.c.length - 1 - i : i;
                int x = ox + v % b.w * size, y = oy + v / b.w * size;
                int square = four ? 0xFF1458C8 : b.w == 8 ? ((i / 8 + i % 8) % 2 == 0 ? 0xFFF0D9B5 : 0xFFB58863) : card();
                s.g.fill(x, y, x + size, y + size, square);
                if (b.w == 3) s.g.renderOutline(x, y, size, size, GREY);
                if (i == selected) s.g.fill(x, y, x + size, y + size, 0x90FFD60A);
                char p = b.c[i];
                int owner = Board.side(p);
                if (four) s.disc(x + 2, y + 2, size - 4, p == '.' ? 0xFF0B2A5E : owner == 0 ? RED : 0xFFFFD60A);
                else if (p != '.' && checkers) {
                    s.disc(x + 2, y + 2, size - 4, owner == 0 ? 0xFFB22222 : 0xFF1A1A1A);
                    if (Character.toUpperCase(p) == 'K') s.label("\u2605", x + size / 2, y + size / 2 - 4, 0xFFFFD60A);
                } else if (p != '.') {
                    String glyph = chess ? String.valueOf("\u265A\u265B\u265C\u265D\u265E\u265F".charAt("kqrbnp".indexOf(Character.toLowerCase(p))))
                            : p == 'X' ? "X" : "O";
                    float big = (chess ? 1.5f : 1.1f) * unit;
                    int colour = chess ? (owner == 0 ? 0xFFFFFFFF : 0xFF111111) : p == 'X' ? BLUE : RED;
                    float gx = x + (size - s.font().width(glyph) * big) / 2, gy = y + (size - 8 * big) / 2;
                    if (chess) s.scaled(glyph, gx + 0.6f, gy + 0.6f, 0xFF777777, big);
                    s.scaled(glyph, gx, gy, colour, big);
                }
                for (int m : moves)
                    if (selected >= 0 && m / 100 == selected && m % 100 == sq) s.disc(x + size / 2 - 3, y + size / 2 - 3, 6, 0xA0222222);
                s.hit(x, y, size, size, () -> {
                    if (!canMove) return;
                    for (int m : moves) {
                        boolean placing = b.game.equals("tictactoe") || b.game.equals("connect4");
                        boolean fits = b.game.equals("connect4") ? m % 100 % 7 == sq % 7
                                : placing ? m % 100 == sq : m / 100 == selected && m % 100 == sq;
                        if (fits) {
                            selected = -1;
                            move.accept(m);
                            return;
                        }
                    }
                    selected = Board.side(b.c[sq]) == side ? sq : -1;
                });
            }
        }
    }
}
