package com.blockphone;

import java.util.*;

/** Rules and computer player. Upper case is side 0, lower case is side 1. A move is from*100+to. */
public final class Board {
    public final String game;
    public final int w, h;
    public char[] c;
    public int turn, plies;
    private String castle = "KQkq";
    private int extra = -1; // chess: en passant square. checkers: piece that must keep jumping
    private static final int[][] DIAG = {{1,1},{1,-1},{-1,1},{-1,-1}}, LINE = {{1,0},{-1,0},{0,1},{0,-1}},
            KNIGHT = {{1,2},{2,1},{-1,2},{-2,1},{1,-2},{2,-1},{-1,-2},{-2,-1}};

    public Board(String game) {
        this.game = game;
        w = game.equals("tictactoe") ? 3 : game.equals("connect4") ? 7 : 8;
        h = game.equals("tictactoe") ? 3 : game.equals("connect4") ? 6 : 8;
        c = new char[w * h];
        Arrays.fill(c, '.');
        if (game.equals("chess")) {
            String back = "rnbqkbnr";
            for (int x = 0; x < 8; x++) {
                c[x] = back.charAt(x); c[8 + x] = 'p';
                c[48 + x] = 'P'; c[56 + x] = Character.toUpperCase(back.charAt(x));
            }
        } else if (game.equals("checkers")) {
            for (int i = 0; i < 64; i++) if ((i / 8 + i % 8) % 2 == 1 && (i < 24 || i >= 40)) c[i] = i < 24 ? 'm' : 'M';
        }
    }

    public Board copy() {
        Board b = new Board(game);
        b.c = c.clone(); b.turn = turn; b.plies = plies; b.castle = castle; b.extra = extra;
        return b;
    }

    public String save() { return new String(c) + "," + turn + "," + plies + "," + extra + "," + castle; }

    public static Board load(String game, String s) {
        String[] p = s.split(",", 5);
        Board b = new Board(game);
        b.c = p[0].toCharArray(); b.turn = Integer.parseInt(p[1]); b.plies = Integer.parseInt(p[2]);
        b.extra = Integer.parseInt(p[3]); b.castle = p[4];
        return b;
    }

    public static int side(char p) { return p == '.' ? -1 : Character.isUpperCase(p) ? 0 : 1; }

    private boolean on(int x, int y) { return x >= 0 && y >= 0 && x < w && y < h; }

    public List<Integer> moves() {
        List<Integer> out = new ArrayList<>();
        if (game.equals("tictactoe")) {
            if (line(3) < 0) for (int i = 0; i < 9; i++) if (c[i] == '.') out.add(i * 101);
        } else if (game.equals("connect4")) {
            if (line(4) < 0) for (int x = 0; x < 7; x++)
                for (int y = 5; y >= 0; y--) if (c[y * 7 + x] == '.') { out.add((y * 7 + x) * 101); break; }
        } else if (game.equals("checkers")) {
            checkers(out, true);
            if (out.isEmpty() && extra < 0) checkers(out, false);
        } else {
            for (int m : pseudo(turn)) {
                Board b = copy();
                b.apply(m);
                if (!b.inCheck(turn)) out.add(m);
            }
        }
        return out;
    }

    private void checkers(List<Integer> out, boolean jumps) {
        for (int i = 0; i < 64; i++) {
            if (side(c[i]) != turn || (extra >= 0 && i != extra)) continue;
            boolean king = Character.toUpperCase(c[i]) == 'K';
            for (int[] d : DIAG) {
                if (!king && d[1] != (turn == 0 ? -1 : 1)) continue;
                int x = i % 8 + d[0], y = i / 8 + d[1];
                if (!on(x, y)) continue;
                if (!jumps) { if (c[y * 8 + x] == '.') out.add(i * 100 + y * 8 + x); continue; }
                int x2 = x + d[0], y2 = y + d[1];
                if (on(x2, y2) && side(c[y * 8 + x]) == 1 - turn && c[y2 * 8 + x2] == '.') out.add(i * 100 + y2 * 8 + x2);
            }
        }
    }

    private List<Integer> pseudo(int s) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            if (side(c[i]) != s) continue;
            int x = i % 8, y = i / 8;
            char type = Character.toLowerCase(c[i]);
            if (type == 'p') {
                int dy = s == 0 ? -1 : 1, ny = y + dy;
                if (ny < 0 || ny > 7) continue;
                if (c[ny * 8 + x] == '.') {
                    out.add(i * 100 + ny * 8 + x);
                    if (y == (s == 0 ? 6 : 1) && c[(ny + dy) * 8 + x] == '.') out.add(i * 100 + (ny + dy) * 8 + x);
                }
                for (int dx = -1; dx <= 1; dx += 2) {
                    if (!on(x + dx, ny)) continue;
                    int to = ny * 8 + x + dx;
                    if (side(c[to]) == 1 - s || to == extra) out.add(i * 100 + to);
                }
                continue;
            }
            int[][][] sets = type == 'n' ? new int[][][]{KNIGHT} : type == 'b' ? new int[][][]{DIAG}
                    : type == 'r' ? new int[][][]{LINE} : new int[][][]{DIAG, LINE};
            boolean slides = type == 'b' || type == 'r' || type == 'q';
            for (int[][] set : sets) for (int[] d : set)
                for (int nx = x + d[0], ny = y + d[1]; on(nx, ny); nx += d[0], ny += d[1]) {
                    int to = ny * 8 + nx;
                    if (side(c[to]) != s) out.add(i * 100 + to);
                    if (c[to] != '.' || !slides) break;
                }
            // castling: not out of, through or into check
            int home = s == 0 ? 60 : 4;
            if (type == 'k' && i == home && !attacked(home, 1 - s)) {
                if (castle.indexOf(s == 0 ? 'K' : 'k') >= 0 && c[home + 1] == '.' && c[home + 2] == '.'
                        && Character.toLowerCase(c[home + 3]) == 'r' && side(c[home + 3]) == s && !attacked(home + 1, 1 - s))
                    out.add(i * 100 + home + 2);
                if (castle.indexOf(s == 0 ? 'Q' : 'q') >= 0 && c[home - 1] == '.' && c[home - 2] == '.' && c[home - 3] == '.'
                        && Character.toLowerCase(c[home - 4]) == 'r' && side(c[home - 4]) == s && !attacked(home - 1, 1 - s))
                    out.add(i * 100 + home - 2);
            }
        }
        return out;
    }

    private boolean attacked(int sq, int by) {
        int x = sq % 8, y = sq / 8;
        for (int dx = -1; dx <= 1; dx += 2) {
            int py = y + (by == 0 ? 1 : -1);
            if (on(x + dx, py) && c[py * 8 + x + dx] == (by == 0 ? 'P' : 'p')) return true;
        }
        for (int[] d : KNIGHT) if (on(x + d[0], y + d[1]) && is((y + d[1]) * 8 + x + d[0], by, "n")) return true;
        for (int[][] set : new int[][][]{DIAG, LINE}) for (int[] d : set) {
            int dist = 1;
            for (int nx = x + d[0], ny = y + d[1]; on(nx, ny); nx += d[0], ny += d[1], dist++) {
                if (c[ny * 8 + nx] == '.') continue;
                if (is(ny * 8 + nx, by, set == DIAG ? "bq" : "rq") || (dist == 1 && is(ny * 8 + nx, by, "k"))) return true;
                break;
            }
        }
        return false;
    }

    private boolean is(int sq, int s, String types) { return side(c[sq]) == s && types.indexOf(Character.toLowerCase(c[sq])) >= 0; }

    public boolean inCheck(int s) {
        for (int i = 0; i < 64; i++) if (c[i] == (s == 0 ? 'K' : 'k')) return attacked(i, 1 - s);
        return false;
    }

    public void apply(int m) {
        int from = m / 100, to = m % 100;
        plies++;
        if (game.equals("tictactoe") || game.equals("connect4")) {
            c[to] = turn == 0 ? 'X' : 'o';
        } else if (game.equals("checkers")) {
            char p = c[from];
            c[from] = '.';
            boolean jump = Math.abs(to / 8 - from / 8) == 2;
            if (jump) c[(from + to) / 2] = '.';
            boolean crowned = p == (turn == 0 ? 'M' : 'm') && to / 8 == (turn == 0 ? 0 : 7);
            c[to] = crowned ? (turn == 0 ? 'K' : 'k') : p;
            if (jump && !crowned) {
                extra = to;
                List<Integer> more = new ArrayList<>();
                checkers(more, true);
                if (!more.isEmpty()) return; // same player jumps again
            }
            extra = -1;
        } else {
            char p = c[from], type = Character.toLowerCase(p);
            if (type == 'p' && to == extra) c[to + (turn == 0 ? 8 : -8)] = '.';
            c[to] = p; c[from] = '.';
            extra = type == 'p' && Math.abs(to - from) == 16 ? (to + from) / 2 : -1;
            if (type == 'p' && (to < 8 || to >= 56)) c[to] = turn == 0 ? 'Q' : 'q';
            if (type == 'k' && Math.abs(to - from) == 2) {
                int rook = to > from ? from + 3 : from - 4;
                c[(from + to) / 2] = c[rook]; c[rook] = '.';
            }
            if (type == 'k') castle = castle.replace(turn == 0 ? "K" : "k", "").replace(turn == 0 ? "Q" : "q", "");
            for (int sq : new int[]{from, to}) {
                if (sq == 63) castle = castle.replace("K", "");
                if (sq == 56) castle = castle.replace("Q", "");
                if (sq == 7) castle = castle.replace("k", "");
                if (sq == 0) castle = castle.replace("q", "");
            }
        }
        turn = 1 - turn;
    }

    private int line(int n) {
        for (int i = 0; i < c.length; i++) {
            if (c[i] == '.') continue;
            for (int[] d : new int[][]{{1,0},{0,1},{1,1},{-1,1}}) {
                int k = 1;
                while (k < n && on(i % w + d[0] * k, i / w + d[1] * k) && c[(i / w + d[1] * k) * w + i % w + d[0] * k] == c[i]) k++;
                if (k == n) return side(c[i]);
            }
        }
        return -1;
    }

    /** -1 still playing, 0 or 1 that side won, 2 draw. */
    public int winner() {
        if (game.equals("tictactoe") || game.equals("connect4")) {
            int s = line(game.equals("tictactoe") ? 3 : 4);
            return s >= 0 ? s : moves().isEmpty() ? 2 : -1;
        }
        if (moves().isEmpty()) return game.equals("chess") && !inCheck(turn) ? 2 : 1 - turn;
        boolean bare = game.equals("chess") && new String(c).replace(".", "").length() == 2;
        return bare || plies >= 300 ? 2 : -1;
    }

    private int score(int me) {
        int total = 0;
        if (game.equals("connect4")) {
            for (int i = 0; i < c.length; i++)
                for (int[] d : new int[][]{{1,0},{0,1},{1,1},{-1,1}}) {
                    if (!on(i % 7 + d[0] * 3, i / 7 + d[1] * 3)) continue;
                    int a = 0, b = 0;
                    for (int k = 0; k < 4; k++) {
                        int s = side(c[(i / 7 + d[1] * k) * 7 + i % 7 + d[0] * k]);
                        if (s == me) a++; else if (s >= 0) b++;
                    }
                    if (b == 0) total += a * a;
                    if (a == 0) total -= b * b;
                }
            return total;
        }
        if (game.equals("tictactoe")) return 0;
        for (int i = 0; i < c.length; i++) {
            if (c[i] == '.') continue;
            char t = Character.toLowerCase(c[i]);
            int v = switch (t) { case 'p', 'm' -> 100; case 'n', 'b' -> 320; case 'r' -> 500; case 'q' -> 900; case 'k' -> game.equals("chess") ? 0 : 170; default -> 0; };
            if (t != 'k') v += 12 - 2 * (Math.abs(i % 8 * 2 - 7) + Math.abs(i / 8 * 2 - 7)) / 2;
            total += side(c[i]) == me ? v : -v;
        }
        return total;
    }

    private int search(int me, int depth, int alpha, int beta) {
        if (depth <= 0) return score(me);
        List<Integer> list = moves();
        if (list.isEmpty()) {
            int s = winner();
            return s == 2 || s < 0 ? 0 : s == me ? 100000 + depth : -100000 - depth;
        }
        list.sort(Comparator.comparingInt(m -> c[m % 100] == '.' ? 1 : 0)); // captures first
        boolean max = turn == me;
        for (int m : list) {
            Board b = copy();
            b.apply(m);
            int v = b.search(me, depth - 1, alpha, beta);
            if (max) alpha = Math.max(alpha, v); else beta = Math.min(beta, v);
            if (alpha >= beta) break;
        }
        return max ? alpha : beta;
    }

    /** level 0 = super easy ... 4 = super hard */
    public int think(int level) {
        List<Integer> list = moves();
        Random r = new Random();
        Collections.shuffle(list, r);
        if (level == 0 || (level == 1 && r.nextInt(5) < 2)) return list.get(0);
        int[] depths = game.equals("chess") ? new int[]{0, 1, 2, 3, 4}
                : game.equals("tictactoe") ? new int[]{0, 1, 2, 4, 9} : new int[]{0, 1, 3, 5, 8};
        int best = list.get(0), top = -1_000_000;
        for (int m : list) {
            Board b = copy();
            b.apply(m);
            int s = b.winner();
            int v = s == turn ? 200000 : s == 2 ? 0 : b.search(turn, depths[level] - 1, top, 1_000_000);
            if (v > top) { top = v; best = m; }
        }
        return best;
    }
}
