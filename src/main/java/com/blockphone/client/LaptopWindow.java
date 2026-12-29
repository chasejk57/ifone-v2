package com.blockphone.client;

import java.util.ArrayList;
import java.util.List;

/** One window on the laptop desktop. */
abstract class LaptopWindow {
    record Area(int x, int y, int w, int h, Runnable run) { }

    final String id;
    int x, y, w, h, scroll;
    final int minW, minH;
    boolean minimized;
    private int[] restore;
    private final List<Area> areas = new ArrayList<>();

    LaptopWindow(String id, int w, int h, int minW, int minH) {
        this.id = id;
        this.w = w;
        this.h = h;
        this.minW = minW;
        this.minH = minH;
    }

    List<Area> hits() { return areas; }

    void maximize() {
        if (restore == null) {
            restore = new int[]{x, y, w, h};
            x = 0;
            y = LaptopScreen.BAR - 3;
            w = LaptopScreen.W;
            h = LaptopScreen.H - y - 24;
        } else {
            x = restore[0];
            y = restore[1];
            w = restore[2];
            h = restore[3];
            restore = null;
        }
    }

    /** Draws the inside of the window into the given box. */
    abstract void draw(int x, int y, int w, int h);

    void tick() { }
    void key(int key) { }
    void type(char c) { }
    void closed() { }
    boolean camera() { return false; }
    boolean selfie() { return false; }
    void showChat(String chat) { }
}
