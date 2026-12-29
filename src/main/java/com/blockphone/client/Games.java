package com.blockphone.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import org.lwjgl.glfw.GLFW;

import java.util.*;

final class Games {
    private static final Random RNG = new Random();

    interface Game {
        void render(GuiGraphics g, Font font, int x, int y);
        default void tick() { }
        default void key(int key) { }
        default void click(int localX, int localY) { }
    }

    static Game create(String id) {
        return switch (id) {
            case "snake" -> new Snake();
            case "2048" -> new Merge();
            default -> new TicTacToe();
        };
    }

    static final class Snake implements Game {
        private final Deque<int[]> body = new ArrayDeque<>(List.of(new int[]{5, 5}));
        private int dx = 1, dy, nx = 1, ny, age;
        private int[] food = {9, 5};
        private boolean dead;

        public void tick() {
            if (dead || ++age % 4 != 0) return;
            dx = nx; dy = ny;
            int[] head = {body.peekFirst()[0] + dx, body.peekFirst()[1] + dy};
            if (head[0] < 0 || head[1] < 0 || head[0] > 11 || head[1] > 11 || occupied(head)) { dead = true; return; }
            body.addFirst(head);
            if (Arrays.equals(head, food)) {
                do food = new int[]{RNG.nextInt(12), RNG.nextInt(12)};
                while (occupied(food) && body.size() < 144);
            } else body.removeLast();
        }

        private boolean occupied(int[] c) { return body.stream().anyMatch(b -> Arrays.equals(b, c)); }

        public void key(int k) {
            if (k == GLFW.GLFW_KEY_UP && dy == 0) { nx = 0; ny = -1; }
            if (k == GLFW.GLFW_KEY_DOWN && dy == 0) { nx = 0; ny = 1; }
            if (k == GLFW.GLFW_KEY_LEFT && dx == 0) { nx = -1; ny = 0; }
            if (k == GLFW.GLFW_KEY_RIGHT && dx == 0) { nx = 1; ny = 0; }
        }

        public void render(GuiGraphics g, Font font, int x, int y) {
            g.fill(x, y, x + 120, y + 120, 0xFF102010);
            for (int[] b : body) g.fill(x + b[0] * 10 + 1, y + b[1] * 10 + 1, x + b[0] * 10 + 9, y + b[1] * 10 + 9, 0xFF55FF55);
            g.fill(x + food[0] * 10 + 2, y + food[1] * 10 + 2, x + food[0] * 10 + 8, y + food[1] * 10 + 8, 0xFFFF5555);
            g.drawString(font, (dead ? "Game over  " : "Arrow keys  ") + "Score " + (body.size() - 1), x, y + 126, 0xFFFFFF);
        }
    }

    /** 2048 */
    static final class Merge implements Game {
        private final int[] cells = new int[16];

        Merge() { spawn(); spawn(); }

        private void spawn() {
            List<Integer> free = new ArrayList<>();
            for (int i = 0; i < 16; i++) if (cells[i] == 0) free.add(i);
            if (!free.isEmpty()) cells[free.get(RNG.nextInt(free.size()))] = RNG.nextInt(10) == 0 ? 4 : 2;
        }

        public void key(int k) {
            if (k < GLFW.GLFW_KEY_RIGHT || k > GLFW.GLFW_KEY_UP) return;
            boolean moved = false;
            for (int line = 0; line < 4; line++) {
                int[] at = new int[4];
                for (int i = 0; i < 4; i++) at[i] = switch (k) {
                    case GLFW.GLFW_KEY_LEFT -> line * 4 + i;
                    case GLFW.GLFW_KEY_RIGHT -> line * 4 + 3 - i;
                    case GLFW.GLFW_KEY_UP -> i * 4 + line;
                    default -> (3 - i) * 4 + line;
                };
                int[] out = new int[4];
                int n = 0;
                boolean merged = false;
                for (int i : at) {
                    int v = cells[i];
                    if (v == 0) continue;
                    if (n > 0 && out[n - 1] == v && !merged) { out[n - 1] *= 2; merged = true; }
                    else { out[n++] = v; merged = false; }
                }
                for (int i = 0; i < 4; i++) { moved |= cells[at[i]] != out[i]; cells[at[i]] = out[i]; }
            }
            if (moved) spawn();
        }

        public void render(GuiGraphics g, Font font, int x, int y) {
            for (int i = 0; i < 16; i++) {
                int cx = x + i % 4 * 30, cy = y + i / 4 * 30;
                int shade = cells[i] == 0 ? 0 : Integer.numberOfTrailingZeros(cells[i]);
                g.fill(cx + 1, cy + 1, cx + 29, cy + 29, 0xFF404040 + shade * 0x100C00);
                if (cells[i] > 0) g.drawCenteredString(font, String.valueOf(cells[i]), cx + 15, cy + 11, 0xFFFFFF);
            }
            g.drawString(font, "Arrow keys", x, y + 126, 0xFFFFFF);
        }
    }

    static final class TicTacToe implements Game {
        private final char[] b = "         ".toCharArray();
        private static final int[][] LINES = {{0,1,2},{3,4,5},{6,7,8},{0,3,6},{1,4,7},{2,5,8},{0,4,8},{2,4,6}};

        private char winner() {
            for (int[] l : LINES) if (b[l[0]] != ' ' && b[l[0]] == b[l[1]] && b[l[1]] == b[l[2]]) return b[l[0]];
            return ' ';
        }

        private int finishing(char who) {
            for (int i = 0; i < 9; i++) {
                if (b[i] != ' ') continue;
                b[i] = who;
                boolean wins = winner() == who;
                b[i] = ' ';
                if (wins) return i;
            }
            return -1;
        }

        public void click(int x, int y) {
            if (x < 0 || y < 0 || x >= 120 || y >= 120) return;
            int i = y / 40 * 3 + x / 40;
            if (winner() != ' ' || b[i] != ' ') { if (winner() != ' ' || new String(b).indexOf(' ') < 0) Arrays.fill(b, ' '); return; }
            b[i] = 'X';
            if (winner() != ' ') return;
            int move = finishing('O');
            if (move < 0) move = finishing('X');
            List<Integer> free = new ArrayList<>();
            for (int j = 0; j < 9; j++) if (b[j] == ' ') free.add(j);
            if (free.isEmpty()) return;
            if (move < 0) move = b[4] == ' ' ? 4 : free.get(RNG.nextInt(free.size()));
            b[move] = 'O';
        }

        public void render(GuiGraphics g, Font font, int x, int y) {
            for (int i = 0; i < 9; i++) {
                int cx = x + i % 3 * 40, cy = y + i / 3 * 40;
                g.fill(cx + 1, cy + 1, cx + 39, cy + 39, 0xFF303050);
                g.drawCenteredString(font, String.valueOf(b[i]), cx + 20, cy + 16, 0xFFFFFF);
            }
            g.drawString(font, winner() == ' ' ? "You are X" : winner() + " wins! Click to reset", x, y + 126, 0xFFFFFF);
        }
    }
}
