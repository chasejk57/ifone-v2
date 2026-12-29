package com.blockphone.client;

import com.blockphone.Board;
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
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;

/** A laptop: menu bar, dock, draggable windows, its own game layouts and a desktop Settings app. */
public class LaptopScreen extends Screen {
    private static final int W = 320, H = 200, BLUE = 0xFF0A84FF, GREEN = 0xFF28C840, RED = 0xFFFF5F57, GREY = 0xFF8E8E93;
    private static final String[][] GAMES = {{"chess", "Chess"}, {"checkers", "Checkers"}, {"connect4", "Connect 4"},
            {"tictactoe", "Tic-Tac-Toe"}, {"snake", "Snake"}, {"2048", "2048"}};
    private static final String[] LEVELS = {"Super Easy", "Easy", "Medium", "Hard", "Super Hard"};
    private static final String[] PANES = {"Wi-Fi", "Appearance", "Wallpaper", "Lock Screen", "General"};
    private static final int[][] WALLPAPERS = {
            {0xFF1D2B64, 0xFFF8CDDA}, {0xFF0F2027, 0xFF2C5364}, {0xFFFF512F, 0xFFF09819},
            {0xFF134E5E, 0xFF71B280}, {0xFF41295A, 0xFF2F0743}, {0xFF000000, 0xFF434343}};

    private record Hit(int x, int y, int w, int h, Runnable run) { }

    private final List<Hit> hits = new ArrayList<>();
    private GuiGraphics g;
    private float scale;
    private int left, top, mx, my, winX = 30, winY = 14, ticks;
    private double grabX = -1, grabY;

    private String window = "";
    // games
    private String game = "", mode = "menu", matchId = "";
    private Games.Game arcade;
    private Board board;
    private int level, selected = -1;
    private CompletableFuture<Integer> thinking;
    private long thinkAt;
    // settings
    private String pane = "Wi-Fi", field = "", entry = "", firstCode = "", netKey = "", note = "";
    private int newLength;
    // login
    private String login = "";
    private boolean tried;
    // calculator
    private String shown = "0";
    private double stored;
    private char op;
    private boolean fresh = true;

    public LaptopScreen() { super(Component.literal("Laptop")); }

    private static CompoundTag state() { return ClientPhone.state; }
    private static ListTag list(String name) { return state().getList(name, Tag.TAG_COMPOUND); }
    private boolean dark() { return state().getBoolean("dark"); }
    private int paper() { return dark() ? 0xFF1E1E20 : 0xFFF2F2F5; }
    private int card() { return dark() ? 0xFF2C2C2E : 0xFFFFFFFF; }
    private int ink() { return dark() ? 0xFFFFFFFF : 0xFF111111; }

    private static CompoundTag tag(String key, String value) {
        CompoundTag t = new CompoundTag();
        t.putString(key, value);
        return t;
    }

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

        box(-7, -9, W + 14, H + 16, 0xFF0E0F12);
        g.fill(W / 2 - 1, -6, W / 2 + 1, -4, 0xFF3A4A5A);
        box(-20, H + 7, W + 40, 10, 0xFFB9BEC6);
        g.fill(W / 2 - 24, H + 7, W / 2 + 24, H + 10, 0xFF8D939C);
        int[] wall = WALLPAPERS[Math.floorMod(state().getInt("wallpaper"), WALLPAPERS.length)];
        g.fillGradient(0, 0, W, H, wall[0], wall[1]);

        if (state().getBoolean("locked")) loginScreen();
        else desktop();
        g.pose().popPose();
    }

    private void loginScreen() {
        label(state().getString("name"), W / 2, 62, 0xFFFFFFFF);
        int length = state().getInt("passLen");
        for (int i = 0; i < length; i++)
            box(W / 2 - length * 6 + i * 12 + 2, 84, 8, 8, i < login.length() ? 0xFFFFFFFF : 0x60FFFFFF);
        label("Type your passcode", W / 2, 102, 0xFFFFFFFF);
        if (tried && login.isEmpty()) label("Try again", W / 2, 116, 0xFFFFD0D0);
    }

    private void desktop() {
        g.fill(0, 0, W, 11, 0xC0101418);
        g.drawString(font, state().getString("name"), 5, 2, 0xFFFFFF, false);
        String online = state().getBoolean("wifi") ? "Wi-Fi" : "No Wi-Fi";
        g.drawString(font, online, W - 40 - font.width(online), 2, state().getBoolean("wifi") ? 0xFFFFFF : 0xFF9999, false);
        long time = minecraft.level.getDayTime() + 6000;
        g.drawString(font, String.format("%02d:%02d", time / 1000 % 24, time % 1000 * 60 / 1000), W - 32, 2, 0xFFFFFF, false);

        desktopIcon("chess", "Games", 8, 18, "games");
        desktopIcon("settings", "Settings", 8, 56, "settings");

        if (!window.isEmpty()) drawWindow();

        box(W / 2 - 46, H - 30, 92, 27, 0x90FFFFFF);
        dockIcon("chess", W / 2 - 40, "games");
        dockIcon("settings", W / 2 - 11, "settings");
        dockIcon("", W / 2 + 18, "calculator");
    }

    private int winW() { return window.equals("calculator") ? 124 : window.equals("games") ? 190 : 260; }
    private int winH() { return window.equals("calculator") ? 138 : window.equals("games") ? 124 : 166; }

    private void open(String name) {
        window = name;
        field = "";
        entry = "";
        note = "";
        if (name.equals("settings")) ClientPhone.send("refresh");
    }

    private void drawWindow() {
        int w = winW(), h = winH();
        int x = Math.min(winX, W - w), y = Math.min(winY, H - h);
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        box(x + 2, y + 3, w, h, 0x60000000);
        box(x, y, w, h, paper());
        g.fill(x + 1, y, x + w - 1, y + 14, dark() ? 0xFF3A3A3C : 0xFFD8D8DE);
        box(x + 5, y + 4, 7, 7, RED);
        g.fill(x + 15, y + 4, x + 22, y + 11, 0xFFFEBC2E);
        g.fill(x + 25, y + 4, x + 32, y + 11, GREEN);
        String title = window.equals("play") ? gameName() : window.substring(0, 1).toUpperCase() + window.substring(1);
        label(title, x + w / 2, y + 3, ink());
        hit(x, y, w, h, () -> { }); // clicks do not fall through the window
        hit(x + 3, y + 2, 11, 11, () -> open(""));
        switch (window) {
            case "games" -> launcher(x, y);
            case "play" -> play(x, y);
            case "settings" -> settings(x, y);
            default -> calculator(x, y, w);
        }
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- games

    private String gameName() {
        for (String[] entry : GAMES) if (entry[0].equals(game)) return entry[1];
        return "Game";
    }

    private boolean arcadeGame() { return game.equals("snake") || game.equals("2048"); }

    private void launcher(int x, int y) {
        for (int i = 0; i < GAMES.length; i++) {
            String id = GAMES[i][0];
            int ix = x + 8 + i % 3 * 59, iy = y + 20 + i / 3 * 50;
            if (over(ix, iy, 56, 46)) box(ix, iy, 56, 46, 0x300A84FF);
            icon(id, ix + 16, iy + 3, 24);
            label(GAMES[i][1], ix + 28, iy + 32, ink());
            hit(ix, iy, 56, 46, () -> {
                game = id;
                mode = "menu";
                selected = -1;
                board = null;
                thinking = null;
                arcade = arcadeGame() ? Games.create(id) : null;
                open("play");
            });
        }
    }

    private void play(int x, int y) {
        if (arcade != null) {
            g.fill(x + 6, y + 18, x + 150, y + 162, 0xFF101014);
            arcade.render(g, font, x + 18, y + 24);
            label("Arrow keys", x + 205, y + 40, ink());
            if (game.equals("2048")) label("Join matching tiles", x + 205, y + 54, GREY);
            else label("Eat the red food", x + 205, y + 54, GREY);
            button(x + 165, y + 130, 80, 18, "New Game", BLUE, () -> arcade = Games.create(game));
            return;
        }
        int bx = x + 6, by = y + 18, px = x + 156, pw = 98;
        CompoundTag match = null;
        if (mode.equals("match")) {
            ListTag matches = list("matches");
            for (int i = 0; i < matches.size(); i++)
                if (matches.getCompound(i).getString("match").equals(matchId)) match = matches.getCompound(i);
        }
        if (mode.equals("cpu")) computerSide(bx, by, px, y);
        else if (match != null) matchSide(match, bx, by, px, y);
        else {
            boardView(new Board(game), bx, by, 0, false, m -> { });
            if (mode.equals("levels")) {
                for (int i = 0; i < LEVELS.length; i++) {
                    int n = i;
                    button(px, y + 20 + i * 21, pw, 17, LEVELS[i], i < 2 ? GREEN : i == 2 ? BLUE : RED, () -> {
                        level = n;
                        board = new Board(game);
                        selected = -1;
                        thinking = null;
                        mode = "cpu";
                    });
                }
                button(px, y + 140, pw, 16, "Back", GREY, () -> mode = "menu");
            } else if (mode.equals("online") || mode.equals("match")) onlineSide(px, y, pw);
            else {
                button(px, y + 40, pw, 22, "Play Computer", GREEN, () -> mode = "levels");
                button(px, y + 68, pw, 22, "Play Online", BLUE, () -> {
                    mode = "online";
                    ClientPhone.send("refresh");
                });
            }
        }
    }

    private void computerSide(int bx, int by, int px, int y) {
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
        boardView(board, bx, by, 0, winner < 0 && board.turn == 0, m -> board.apply(m));
        label(LEVELS[level], px + 49, y + 24, GREY);
        label(winner == 0 ? "You win!" : winner == 1 ? "Computer wins" : winner == 2 ? "Draw"
                : board.turn == 0 ? "Your turn" : "Thinking...", px + 49, y + 42, ink());
        button(px, y + 118, 98, 17, "New Game", BLUE, () -> {
            board = new Board(game);
            thinking = null;
            selected = -1;
        });
        button(px, y + 140, 98, 16, "Menu", GREY, () -> mode = "menu");
    }

    private void onlineSide(int px, int y, int pw) {
        int row = y + 18, last = y + 122;
        if (!state().getBoolean("wifi")) {
            label("No Wi-Fi", px + 49, y + 36, RED);
            button(px, y + 54, pw, 17, "Open Settings", BLUE, () -> {
                pane = "Wi-Fi";
                open("settings");
            });
        } else {
            ListTag matches = list("matches");
            for (int i = 0; i < matches.size() && row <= last; i++) {
                CompoundTag m = matches.getCompound(i);
                if (!m.getString("game").equals(game)) continue;
                boolean invited = !m.getBoolean("accepted") && m.getInt("side") == 1;
                String what = invited ? "Accept " : m.getBoolean("accepted") ? "Play " : "Sent ";
                button(px, row, pw, 15, what + m.getString("name"), invited ? GREEN : BLUE, () -> {
                    if (invited) ClientPhone.send("accept", tag("match", m.getString("match")));
                    matchId = m.getString("match");
                    selected = -1;
                    mode = "match";
                });
                row += 17;
            }
            ListTag gamers = list("gamers");
            for (int i = 0; i < gamers.size() && row <= last; i++, row += 17) {
                CompoundTag other = gamers.getCompound(i);
                UUID id = other.getUUID("id");
                button(px, row, pw, 15, "Invite " + other.getString("name"), GREY, () -> {
                    CompoundTag t = tag("game", game);
                    t.putUUID("to", id);
                    ClientPhone.send("invite", t);
                });
            }
            if (row == y + 18) label("Nobody online", px + 49, y + 40, GREY);
        }
        button(px, y + 140, pw, 16, "Back", GREY, () -> mode = "menu");
    }

    private void matchSide(CompoundTag m, int bx, int by, int px, int y) {
        Board b = Board.load(game, m.getString("board"));
        int side = m.getInt("side"), winner = b.winner();
        boolean mine = m.getBoolean("accepted") && winner < 0 && b.turn == side;
        boardView(b, bx, by, side, mine, move -> {
            CompoundTag t = tag("match", matchId);
            t.putInt("move", move);
            ClientPhone.send("move", t);
        });
        label(font.plainSubstrByWidth("vs " + m.getString("name"), 98), px + 49, y + 24, GREY);
        label(!m.getBoolean("accepted") ? "Waiting..." : winner == 2 ? "Draw"
                : winner >= 0 ? (winner == side ? "You win!" : "You lose") : mine ? "Your turn" : "Their turn",
                px + 49, y + 42, ink());
        button(px, y + 118, 98, 17, "Leave Game", RED, () -> {
            ClientPhone.send("resign", tag("match", matchId));
            mode = "online";
        });
        button(px, y + 140, 98, 16, "Back", GREY, () -> mode = "online");
    }

    private void boardView(Board b, int ox, int oy, int side, boolean canMove, IntConsumer move) {
        boolean chess = b.game.equals("chess"), checkers = b.game.equals("checkers"), four = b.game.equals("connect4");
        boolean flip = side == 1 && (chess || checkers);
        int size = 144 / b.w;
        List<Integer> moves = canMove ? b.moves() : List.of();
        for (int i = 0; i < b.c.length; i++) {
            int sq = i, v = flip ? b.c.length - 1 - i : i;
            int x = ox + v % b.w * size, y = oy + v / b.w * size;
            int square = four ? 0xFF1458C8 : b.w == 8 ? ((i / 8 + i % 8) % 2 == 0 ? 0xFFF0D9B5 : 0xFFB58863) : card();
            g.fill(x, y, x + size, y + size, square);
            if (b.w == 3) g.renderOutline(x, y, size, size, GREY);
            if (i == selected) g.fill(x, y, x + size, y + size, 0x90FFD60A);
            char p = b.c[i];
            int owner = Board.side(p);
            if (four) disc(x + 2, y + 2, size - 4, p == '.' ? 0xFF0B2A5E : owner == 0 ? RED : 0xFFFFD60A);
            else if (p != '.' && checkers) {
                disc(x + 2, y + 2, size - 4, owner == 0 ? 0xFFB22222 : 0xFF1A1A1A);
                if (Character.toUpperCase(p) == 'K') label("\u2605", x + size / 2, y + 5, 0xFFFFD60A);
            } else if (p != '.' && chess) {
                String glyph = String.valueOf("\u265A\u265B\u265C\u265D\u265E\u265F".charAt("kqrbnp".indexOf(Character.toLowerCase(p))));
                big(glyph, x + size / 2f + 0.5f, y + 3.5f, 0xFF777777, 1.5f);
                big(glyph, x + size / 2f, y + 3, owner == 0 ? 0xFFFFFFFF : 0xFF111111, 1.5f);
            } else if (p != '.') big(p == 'X' ? "X" : "O", x + size / 2f, y + size / 2f - 12, p == 'X' ? BLUE : RED, 3f);
            for (int m : moves)
                if (selected >= 0 && m / 100 == selected && m % 100 == sq) disc(x + size / 2 - 3, y + size / 2 - 3, 6, 0xA0222222);
            hit(x, y, size, size, () -> {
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

    // ---------------------------------------------------------------- settings

    private void settings(int x, int y) {
        g.fill(x + 1, y + 14, x + 72, y + winH() - 2, dark() ? 0xFF29292B : 0xFFE4E4E9);
        for (int i = 0; i < PANES.length; i++) {
            String name = PANES[i];
            int ry = y + 20 + i * 17;
            if (pane.equals(name)) box(x + 4, ry, 65, 15, BLUE);
            g.drawString(font, name, x + 8, ry + 4, pane.equals(name) ? 0xFFFFFF : ink(), false);
            hit(x + 4, ry, 65, 15, () -> {
                pane = name;
                field = "";
                entry = "";
                note = "";
                ClientPhone.send("refresh");
            });
        }
        int cx = x + 80, cw = 172;
        g.drawString(font, pane, cx, y + 20, ink(), false);
        switch (pane) {
            case "Wi-Fi" -> wifiPane(cx, y, cw);
            case "Appearance" -> {
                themeTile(cx, y + 36, false);
                themeTile(cx + 90, y + 36, true);
            }
            case "Wallpaper" -> {
                for (int i = 0; i < WALLPAPERS.length; i++) {
                    int n = i;
                    int sx = cx + i % 3 * 58, sy = y + 36 + i / 3 * 44;
                    if (state().getInt("wallpaper") == i) box(sx - 2, sy - 2, 56, 40, BLUE);
                    g.fillGradient(sx, sy, sx + 52, sy + 36, WALLPAPERS[i][0], WALLPAPERS[i][1]);
                    hit(sx, sy, 52, 36, () -> {
                        CompoundTag t = new CompoundTag();
                        t.putInt("index", n);
                        ClientPhone.send("wallpaper", t);
                    });
                }
            }
            case "Lock Screen" -> lockPane(cx, y, cw);
            default -> {
                g.drawString(font, "Laptop name", cx, y + 38, GREY, false);
                input(cx, y + 50, cw, "name", field.equals("name") ? entry : state().getString("name"));
                button(cx, y + 74, 60, 16, "Save", BLUE, () -> {
                    if (field.equals("name") && !entry.isBlank()) ClientPhone.send("rename", tag("name", entry));
                    field = "";
                    entry = "";
                });
            }
        }
    }

    private void wifiPane(int cx, int y, int cw) {
        boolean on = !state().getBoolean("wifiOff");
        box(cx + cw - 30, y + 18, 28, 13, on ? GREEN : GREY);
        g.fill(cx + cw - (on ? 14 : 28), y + 20, cx + cw - (on ? 4 : 18), y + 29, 0xFFFFFFFF);
        hit(cx + cw - 30, y + 18, 28, 13, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("on", !on);
            ClientPhone.send("wifiOn", t);
        });
        if (!on) return;
        if (field.equals("wifi")) {
            g.drawString(font, "Password", cx, y + 40, GREY, false);
            input(cx, y + 52, cw, "wifi", "*".repeat(entry.length()));
            button(cx, y + 76, 60, 16, "Join", BLUE, this::enter);
            button(cx + 66, y + 76, 60, 16, "Cancel", GREY, () -> { field = ""; entry = ""; });
            return;
        }
        ListTag nets = list("networks");
        if (nets.isEmpty()) g.drawString(font, "No networks in range", cx, y + 40, GREY, false);
        for (int i = 0; i < nets.size(); i++) {
            CompoundTag n = nets.getCompound(i);
            boolean joined = n.getBoolean("joined"), locked = n.getBoolean("locked");
            String key = n.getString("key");
            int ry = y + 36 + i * 19;
            box(cx, ry, cw, 17, card());
            g.drawString(font, font.plainSubstrByWidth(n.getString("name"), 90), cx + 5, ry + 5, ink(), false);
            String status = joined ? (locked ? "Forget" : "Connected") : "Join...";
            g.drawString(font, status, cx + cw - 5 - font.width(status), ry + 5, joined ? BLUE : GREY, false);
            hit(cx, ry, cw, 17, () -> {
                if (joined && locked) ClientPhone.send("forget", tag("key", key));
                else if (!joined) {
                    field = "wifi";
                    netKey = key;
                    entry = "";
                }
            });
        }
    }

    private void lockPane(int cx, int y, int cw) {
        int current = state().getBoolean("hasPass") ? state().getInt("passLen") : 0;
        if (field.equals("code")) {
            g.drawString(font, firstCode.isEmpty() ? "New passcode" : "Type it again", cx, y + 40, GREY, false);
            input(cx, y + 52, cw, "code", "*".repeat(entry.length()));
            button(cx, y + 76, 60, 16, "Cancel", GREY, () -> { field = ""; entry = ""; firstCode = ""; });
        } else {
            g.drawString(font, current == 0 ? "No passcode" : current + "-digit passcode", cx, y + 40, ink(), false);
            button(cx, y + 56, 110, 16, "No passcode", current == 0 ? BLUE : GREY,
                    () -> ClientPhone.send("setPass", tag("code", "")));
            button(cx, y + 76, 110, 16, "4-digit passcode", current == 4 ? BLUE : GREY, () -> newCode(4));
            button(cx, y + 96, 110, 16, "6-digit passcode", current == 6 ? BLUE : GREY, () -> newCode(6));
            if (current > 0) button(cx, y + 120, 110, 16, "Change passcode", GREEN, () -> newCode(current));
        }
        if (!note.isEmpty()) g.drawString(font, note, cx, y + 146, RED, false);
    }

    private void newCode(int length) {
        newLength = length;
        field = "code";
        entry = "";
        firstCode = "";
        note = "";
    }

    private void themeTile(int x, int y, boolean night) {
        if (dark() == night) box(x - 2, y - 2, 84, 56, BLUE);
        box(x, y, 80, 52, night ? 0xFF1E1E20 : 0xFFF2F2F5);
        g.fill(x + 8, y + 10, x + 72, y + 20, night ? 0xFF3A3A3C : 0xFFD8D8DE);
        label(night ? "Dark" : "Light", x + 40, y + 34, night ? 0xFFFFFFFF : 0xFF111111);
        hit(x, y, 80, 52, () -> {
            CompoundTag t = new CompoundTag();
            t.putBoolean("on", night);
            state().putBoolean("dark", night);
            ClientPhone.send("dark", t);
        });
    }

    private void input(int x, int y, int w, String name, String value) {
        box(x, y, w, 18, field.equals(name) ? BLUE : GREY);
        box(x + 1, y + 1, w - 2, 16, card());
        g.drawString(font, value + (field.equals(name) ? "_" : ""), x + 6, y + 5, ink(), false);
        hit(x, y, w, 18, () -> {
            if (!field.equals(name)) {
                entry = name.equals("name") ? state().getString("name") : "";
                field = name;
            }
        });
    }

    /** Enter key, or the Join button. */
    private void enter() {
        if (field.equals("wifi")) {
            CompoundTag t = tag("key", netKey);
            t.putString("pass", entry);
            ClientPhone.send("join", t);
            field = "";
        } else if (field.equals("name")) {
            if (!entry.isBlank()) ClientPhone.send("rename", tag("name", entry));
            field = "";
        }
        entry = "";
    }

    // ---------------------------------------------------------------- calculator

    private void calculator(int x, int y, int w) {
        box(x + 6, y + 18, w - 12, 20, 0xFF222428);
        g.drawString(font, shown, x + w - 11 - font.width(shown), y + 24, 0xFFFFFF, false);
        String keys = "789/456*123-C0=+";
        for (int i = 0; i < keys.length(); i++) {
            char k = keys.charAt(i);
            int bx = x + 6 + i % 4 * 29, by = y + 42 + i / 4 * 23;
            boolean number = Character.isDigit(k);
            box(bx, by, 26, 20, over(bx, by, 26, 20) ? 0xFFAAAAB4 : number ? 0xFFFFFFFF : 0xFFFF9F0A);
            label(String.valueOf(k), bx + 13, by + 6, number ? 0xFF111111 : 0xFFFFFFFF);
            hit(bx, by, 26, 20, () -> press(k));
        }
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

    // ---------------------------------------------------------------- drawing helpers

    private void desktopIcon(String texture, String name, int x, int y, String opens) {
        if (over(x - 4, y - 2, 38, 36)) box(x - 4, y - 2, 38, 36, 0x40FFFFFF);
        icon(texture, x + 4, y, 22);
        label(name, x + 15, y + 25, 0xFFFFFFFF);
        hit(x - 4, y - 2, 38, 36, () -> open(opens));
    }

    private void dockIcon(String texture, int x, String opens) {
        boolean hover = over(x, H - 27, 22, 22);
        int y = H - (hover ? 30 : 27);
        if (texture.isEmpty()) {
            box(x, y, 22, 22, 0xFF333338);
            label("=", x + 11, y + 7, 0xFFFF9F0A);
        } else icon(texture, x, y, 22);
        if (window.equals(opens)) g.fill(x + 10, H - 5, x + 13, H - 4, 0xFF222222);
        hit(x, H - 27, 22, 22, () -> open(opens));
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

    private void disc(int x, int y, int size, int colour) {
        double r = size / 2.0;
        for (int i = 0; i < size; i++) {
            double d = i + 0.5 - r;
            int half = (int) Math.round(Math.sqrt(Math.max(0, r * r - d * d)));
            g.fill((int) (x + r) - half, y + i, (int) (x + r) + half, y + i + 1, colour);
        }
    }

    private void button(int x, int y, int w, int h, String text, int colour, Runnable run) {
        box(x, y, w, h, colour);
        if (over(x, y, w, h)) box(x, y, w, h, 0x30FFFFFF);
        label(font.plainSubstrByWidth(text, w - 6), x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
        hit(x, y, w, h, run);
    }

    private void label(String text, int centre, int y, int colour) {
        g.drawString(font, text, centre - font.width(text) / 2, y, colour, false);
    }

    private void big(String text, float centre, float y, int colour, float size) {
        g.pose().pushPose();
        g.pose().translate(centre - font.width(text) * size / 2, y, 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, text, 0, 0, colour, false);
        g.pose().popPose();
    }

    private boolean over(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    private void hit(int x, int y, int w, int h, Runnable run) { hits.add(new Hit(x, y, w, h, run)); }

    // ---------------------------------------------------------------- input

    @Override
    public void tick() {
        if (arcade != null && window.equals("play")) arcade.tick();
        // keep invites, moves and networks up to date
        if (++ticks % 40 == 0 && (window.equals("play") && arcade == null || window.equals("settings")))
            ClientPhone.send("refresh");
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (int) ((mouseX - left) / scale), y = (int) ((mouseY - top) / scale);
        if (!window.isEmpty() && !state().getBoolean("locked")) {
            int wx = Math.min(winX, W - winW()), wy = Math.min(winY, H - winH());
            if (x >= wx + 34 && x < wx + winW() && y >= wy && y < wy + 14) {
                grabX = x - wx;
                grabY = y - wy;
                return true;
            }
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
            winX = Math.max(0, Math.min(W - winW(), (int) ((mouseX - left) / scale - grabX)));
            winY = Math.max(11, Math.min(H - winH(), (int) ((mouseY - top) / scale - grabY)));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        grabX = -1;
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (state().getBoolean("locked") && !login.isEmpty()) login = login.substring(0, login.length() - 1);
            else if (!field.isEmpty() && !entry.isEmpty()) entry = entry.substring(0, entry.length() - 1);
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && window.equals("settings")) enter();
        if (arcade != null && window.equals("play")) arcade.key(key);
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
        if (window.equals("calculator") && "0123456789+-*/=".indexOf(c) >= 0) press(c);
        if (window.equals("settings") && !field.isEmpty() && StringUtil.isAllowedChatCharacter(c)) {
            if (field.equals("code")) codeDigit(c);
            else if (entry.length() < 16) entry += c;
        }
        return true;
    }

    private void codeDigit(char c) {
        if (c < '0' || c > '9') return;
        entry += c;
        note = "";
        if (entry.length() < newLength) return;
        if (firstCode.isEmpty()) firstCode = entry;
        else if (firstCode.equals(entry)) {
            ClientPhone.send("setPass", tag("code", entry));
            field = "";
            firstCode = "";
        } else {
            note = "Didn't match, start again";
            firstCode = "";
        }
        entry = "";
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
