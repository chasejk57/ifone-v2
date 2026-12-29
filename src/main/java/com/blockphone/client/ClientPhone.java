package com.blockphone.client;

import com.blockphone.Net;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL30;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import java.util.*;
import java.util.function.Consumer;

public final class ClientPhone {
    static CompoundTag state = new CompoundTag();
    static boolean demo; // a demo phone or laptop game window: nothing goes to the server

    static String startGame = "";
    static net.minecraft.client.gui.screens.Screen returnTo;

    /** A game opened from the laptop; closing it goes back to the laptop. */
    static void openGame(String id, net.minecraft.client.gui.screens.Screen from) {
        startGame = id;
        returnTo = from;
        openDemo();
    }

    static void openDemo() {
        demo = true;
        state = new CompoundTag();
        state.putBoolean("demo", true);
        state.putString("apps", "snake,2048,tictactoe,chess,checkers,connect4,");
        Minecraft.getInstance().setScreen(new PhoneScreen());
    }
    static String callState = "none", callName = "";
    static boolean video, front;
    static final class Note {
        final String title, body, phone;
        long at; // 0 until it has been on the phone's screen
        Note(String title, String body, String phone) { this.title = title; this.body = body; this.phone = phone; }
    }
    static final List<Note> NOTES = new ArrayList<>();

    static void note(String title, String body, String phone) {
        NOTES.add(0, new Note(title, body, phone));
        while (NOTES.size() > 3) NOTES.remove(NOTES.size() - 1);
    }
    private static Consumer<String> afterShot;
    private static TextureTarget preview;
    private static boolean viewfinder;
    static int previewFrames;
    private static final Map<ResourceLocation, int[]> SIZES = new HashMap<>();
    private static final int PREVIEW_W = 264, PREVIEW_H = 400;

    private static final Map<String, ResourceLocation> IMAGES = new HashMap<>();
    private static final Set<String> REQUESTED = new HashSet<>();
    private static ResourceLocation remoteFrame;
    private static CameraType oldCamera;
    private static boolean shutter;
    private static long lastFrame;
    private static TextureTarget video30;
    private static DynamicTexture remoteTex;
    private static final int VW = 96, VH = 144;
    private static int ticks;

    private static final KeyMapping OPEN = key("open", GLFW.GLFW_KEY_P);
    private static final KeyMapping ANSWER = key("answer", GLFW.GLFW_KEY_Y);
    private static final KeyMapping HANGUP = key("hangup", GLFW.GLFW_KEY_H);

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.blockphone." + name, InputConstants.Type.KEYSYM, code, "key.categories.blockphone");
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> { e.register(OPEN); e.register(ANSWER); e.register(HANGUP); });
        NeoForge.EVENT_BUS.addListener(ClientPhone::tick);
        NeoForge.EVENT_BUS.addListener(ClientPhone::capture);
        NeoForge.EVENT_BUS.addListener(ClientPhone::hud);
        // bring the third person camera in close for selfies
        NeoForge.EVENT_BUS.addListener((CalculateDetachedCameraDistanceEvent e) -> {
            if (viewfinder && front) e.setDistance(1.7f);
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> reset());
    }

    static void send(String kind, CompoundTag data) {
        if (demo && !kind.equals("hangup") && !kind.equals("answer") && !kind.equals("frame")) return;
        PacketDistributor.sendToServer(new Net.Action(kind, data));
    }

    static void send(String kind) { send(kind, new CompoundTag()); }

    public static void handle(String kind, CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        switch (kind) {
            case "demo" -> openDemo();
            case "state" -> {
                if (demo && !data.getBoolean("open")) return;
                demo = false;
                state = data;
                if (data.getBoolean("laptop")) {
                    if (data.getBoolean("open") && !(mc.screen instanceof LaptopScreen)) mc.setScreen(new LaptopScreen());
                } else if (data.getBoolean("open") && !(mc.screen instanceof PhoneScreen)) mc.setScreen(new PhoneScreen());
            }
            case "notify" -> {
                ding(1.4f);
                note(data.getString("title"), data.getString("body"), data.getString("phone"));
                if (mc.screen instanceof LaptopScreen) send("refresh");
                if (mc.screen instanceof PhoneScreen) send("refresh");
                else SystemToast.add(mc.getToasts(), new SystemToast.SystemToastId(4000L),
                        Component.literal(data.getString("title")), Component.literal(data.getString("body")));
            }
            case "close" -> {
                if (mc.screen instanceof PhoneScreen || mc.screen instanceof LaptopScreen) mc.setScreen(null);
                state = new CompoundTag();
            }
            case "call" -> {
                callState = data.getString("state");
                callName = data.getString("name");
                video = data.getBoolean("video");
                if (!callState.equals("active")) remoteFrame = drop(remoteFrame);
            }
            case "frame" -> {
                if (callState.equals("active")) showFrame(data.getByteArray("png"));
            }
            case "openChat" -> {
                if (mc.screen instanceof PhoneScreen screen) screen.showChat(data.getString("chat"));
                if (mc.screen instanceof LaptopScreen laptop) laptop.showChat(data.getString("chat"));
            }
            case "image" -> {
                ResourceLocation t = texture(data.getByteArray("png"));
                if (t != null) IMAGES.put(data.getString("image"), t);
            }
        }
    }

    private static ResourceLocation texture(byte[] png) {
        try {
            NativeImage img = NativeImage.read(new ByteArrayInputStream(png));
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("blockphone", "dyn/" + UUID.randomUUID());
            SIZES.put(id, new int[]{img.getWidth(), img.getHeight()});
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(img));
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    private static ResourceLocation drop(ResourceLocation id) {
        if (id != null) {
            Minecraft.getInstance().getTextureManager().release(id);
            SIZES.remove(id);
        }
        return null;
    }

    /** Fills the box, cropping the picture to keep its shape. */
    static void draw(GuiGraphics g, ResourceLocation tex, int x, int y, int w, int h) {
        int[] size = SIZES.getOrDefault(tex, new int[]{w, h});
        int tw = size[0], th = size[1], uw = tw, vh = th;
        if (tw * h > th * w) uw = Math.max(1, th * w / h);
        else vh = Math.max(1, tw * h / w);
        g.blit(tex, x, y, w, h, (tw - uw) / 2f, (th - vh) / 2f, uw, vh, tw, th);
    }

    /** Draws a saved picture, asking the server for it the first time. */
    static void image(GuiGraphics g, String id, int x, int y, int w, int h) {
        ResourceLocation tex = IMAGES.get(id);
        if (tex != null) { draw(g, tex, x, y, w, h); return; }
        g.fill(x, y, x + w, y + h, 0xFF333333);
        if (REQUESTED.add(id)) {
            CompoundTag t = new CompoundTag();
            t.putString("image", id);
            send("getImage", t);
        }
    }

    /** The server is about to send this one on its own. */
    static void expect(String id) { REQUESTED.add(id); }

    static void forget(String id) {
        drop(IMAGES.remove(id));
        REQUESTED.remove(id);
    }

    static ResourceLocation remote() { return remoteFrame; }

    static void ding(float pitch) {
        Minecraft.getInstance().getSoundManager()
                .play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), pitch));
    }

    /** Called by the phone every frame while a camera is on screen, and once when it goes away. */
    static void viewfinder(boolean on, boolean selfie) {
        Minecraft mc = Minecraft.getInstance();
        if (!on) {
            if (viewfinder && oldCamera != null) mc.options.setCameraType(oldCamera);
            viewfinder = false;
            shutter = false;
            afterShot = null;
            return;
        }
        if (!viewfinder) oldCamera = mc.options.getCameraType();
        if (!viewfinder || front != selfie) previewFrames = 0;
        viewfinder = true;
        front = selfie;
        mc.options.setCameraType(selfie ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
    }

    static void takePhoto(Consumer<String> then) {
        if (!viewfinder || shutter) return;
        afterShot = then;
        shutter = true;
    }

    /** Draws the live camera picture inside the phone. */
    static void drawPreview(GuiGraphics g, int x, int y, int w, int h) {
        if (preview == null || previewFrames < 3) {
            g.fill(x, y, x + w, y + h, 0xFF000000);
            return;
        }
        g.flush();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, preview.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(m, x, y, 0).setUv(0, 1);
        b.addVertex(m, x, y + h, 0).setUv(0, 0);
        b.addVertex(m, x + w, y + h, 0).setUv(1, 0);
        b.addVertex(m, x + w, y, 0).setUv(1, 1);
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    /** Copies the middle of the game picture into a small portrait texture on the graphics card. */
    private static void updatePreview() {
        if (preview == null) preview = new TextureTarget(PREVIEW_W, PREVIEW_H, false, Minecraft.ON_OSX);
        blit(preview, PREVIEW_W, PREVIEW_H);
        previewFrames++;
    }

    private static void blit(TextureTarget target, int tw, int th) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int w = Math.min(main.width, main.height * tw / th);
        int h = Math.min(main.height, w * th / tw);
        int x = (main.width - w) / 2, y = (main.height - h) / 2;
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
        GL30.glBlitFramebuffer(x, y, x + w, y + h, 0, 0, tw, th, GL30.GL_COLOR_BUFFER_BIT, GL30.GL_LINEAR);
        // the game picture can carry junk transparency, so force it solid
        target.bindWrite(false);
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.clearColor(0, 0, 0, 1);
        RenderSystem.clear(GL30.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.colorMask(true, true, true, true);
        main.bindWrite(true);
    }

    /** Runs after the world is drawn and before the HUD, so pictures come out clean. */
    private static void capture(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (viewfinder) updatePreview();
        if (shutter && previewFrames >= 3) {
            shutter = false;
            byte[] png = grabPreview();
            if (png == null) return;
            String id = UUID.randomUUID().toString();
            CompoundTag t = new CompoundTag();
            t.putByteArray("png", png);
            t.putString("image", id);
            ResourceLocation local = texture(png);
            if (local != null) IMAGES.put(id, local);
            send("photo", t);
            ding(2.0f);
            Consumer<String> then = afterShot;
            afterShot = null;
            if (then != null) Minecraft.getInstance().tell(() -> then.accept(id));
            return;
        }
        long now = System.currentTimeMillis();
        if (video && callState.equals("active") && now - lastFrame >= 33) {
            lastFrame = Math.max(now - 33, lastFrame + 33);
            byte[] jpg = videoFrame();
            if (jpg == null) return;
            CompoundTag t = new CompoundTag();
            t.putByteArray("png", jpg);
            send("frame", t);
        }
    }

    private static byte[] videoFrame() {
        if (video30 == null) video30 = new TextureTarget(VW, VH, false, Minecraft.ON_OSX);
        blit(video30, VW, VH);
        try (NativeImage img = new NativeImage(VW, VH, false)) {
            RenderSystem.bindTexture(video30.getColorTextureId());
            img.downloadTexture(0, true);
            img.flipY();
            BufferedImage out = new BufferedImage(VW, VH, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < VH; y++)
                for (int x = 0; x < VW; x++) {
                    int p = img.getPixelRGBA(x, y); // stored as ABGR
                    out.setRGB(x, y, (p & 255) << 16 | (p & 0xFF00) | (p >> 16 & 255));
                }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.setUseCache(false);
            ImageIO.write(out, "jpg", bytes);
            return bytes.size() <= 12_000 ? bytes.toByteArray() : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private static void showFrame(byte[] jpg) {
        try {
            ImageIO.setUseCache(false);
            BufferedImage in = ImageIO.read(new ByteArrayInputStream(jpg));
            if (in == null || in.getWidth() != VW || in.getHeight() != VH) return;
            if (remoteFrame == null) {
                remoteTex = new DynamicTexture(new NativeImage(VW, VH, false));
                remoteFrame = ResourceLocation.fromNamespaceAndPath("blockphone", "dyn/call");
                SIZES.put(remoteFrame, new int[]{VW, VH});
                Minecraft.getInstance().getTextureManager().register(remoteFrame, remoteTex);
            }
            for (int y = 0; y < VH; y++)
                for (int x = 0; x < VW; x++) {
                    int p = in.getRGB(x, y);
                    remoteTex.getPixels().setPixelRGBA(x, y, 0xFF000000 | (p & 255) << 16 | (p & 0xFF00) | (p >> 16 & 255));
                }
            remoteTex.upload();
        } catch (IOException ex) {
            // a bad frame is skipped
        }
    }

    private static byte[] grabPreview() {
        try (NativeImage full = new NativeImage(PREVIEW_W, PREVIEW_H, false)) {
            RenderSystem.bindTexture(preview.getColorTextureId());
            full.downloadTexture(0, true);
            full.flipY();
            return shrink(full);
        }
    }

    /** Portrait crop, shrunk until it fits in one packet. */
    private static byte[] shrink(NativeImage full) {
        int w = Math.min(full.getWidth(), full.getHeight() * 33 / 50);
        int h = Math.min(full.getHeight(), w * 50 / 33);
        for (int size : new int[]{150, 132, 112, 96, 80}) {
            try (NativeImage small = new NativeImage(size * 33 / 50, size, false)) {
                full.resizeSubRectTo((full.getWidth() - w) / 2, (full.getHeight() - h) / 2, w, h, small);
                byte[] png = small.asByteArray();
                if (png.length <= 29_000) return png;
            } catch (java.io.IOException ex) {
                return null;
            }
        }
        return null;
    }

    private static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        while (OPEN.consumeClick()) send("open");
        while (ANSWER.consumeClick()) if (callState.equals("ringing")) send("answer");
        while (HANGUP.consumeClick()) {
            if (!callState.equals("none")) send("hangup");
        }
        if (callState.equals("ringing") && ticks++ % 30 == 0) ding(1.0f);
    }

    private static void hud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = e.getGuiGraphics();
        int w = g.guiWidth();
        if (callState.equals("none") || mc.screen instanceof PhoneScreen) return;
        int x = w - 134, y = 6;
        g.fill(x, y, x + 128, y + (video && callState.equals("active") ? 160 : 30), 0xD0000000);
        g.drawString(mc.font, callName + " (" + callState + ")", x + 4, y + 4, 0xFFFFFF);
        g.drawString(mc.font, callState.equals("ringing") ? "Y answer / H decline" : "H hang up", x + 4, y + 17, 0xAAAAAA);
        if (video && remoteFrame != null) draw(g, remoteFrame, x + 24, y + 30, 80, 122);
    }

    private static void reset() {
        viewfinder(false, false);
        NOTES.clear();
        callState = "none";
        remoteFrame = drop(remoteFrame);
        IMAGES.values().forEach(ClientPhone::drop);
        IMAGES.clear();
        REQUESTED.clear();
        state = new CompoundTag();
    }
}
