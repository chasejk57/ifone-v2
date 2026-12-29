package com.blockphone;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class PhoneServer {
    private static final class Call {
        UUID caller, callee;
        boolean video, active;
        UUID other(UUID me) { return me.equals(caller) ? callee : caller; }
    }

    private static final Map<UUID, Call> CALLS = new HashMap<>();
    private static final Set<UUID> UNLOCKED = new HashSet<>();
    private static final Map<UUID, Integer> FAILS = new HashMap<>();
    private static final Map<UUID, Long> WAIT = new HashMap<>();

    static void reset() { CALLS.clear(); UNLOCKED.clear(); FAILS.clear(); WAIT.clear(); }

    static void logout(Player p) {
        if (p instanceof ServerPlayer sp) hangUp(sp);
        UNLOCKED.remove(p.getUUID());
    }

    static boolean hasPhone(ServerPlayer p) {
        return p.getInventory().contains(s -> s.is(BlockPhone.PHONE.get()));
    }

    static void open(ServerPlayer p) {
        UNLOCKED.remove(p.getUUID());
        sendState(p, true);
    }

    private static boolean locked(ServerPlayer p, PhoneData d) {
        return d.user(p.getUUID()).contains("pass") && !UNLOCKED.contains(p.getUUID());
    }

    private static void sendState(ServerPlayer p, boolean open) {
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(p.getUUID());
        CompoundTag s = new CompoundTag();
        boolean locked = locked(p, d);
        if (!u.getString("name").equals(p.getGameProfile().getName())) {
            u.putString("name", p.getGameProfile().getName());
            d.setDirty();
        }
        s.putBoolean("open", open);
        s.putBoolean("locked", locked);
        s.putBoolean("hasPass", u.contains("pass"));
        s.putInt("passLen", u.contains("passLen") ? u.getInt("passLen") : 4);
        s.putBoolean("dark", u.getBoolean("dark"));
        s.putString("wallpaperImage", u.getString("wallpaperImage"));
        s.putInt("wallpaper", u.getInt("wallpaper"));
        if (!locked) {
            s.putString("apps", u.getString("apps"));
            s.put("photos", PhoneData.list(u, "photos").copy());
            s.put("snaps", PhoneData.list(u, "snaps").copy());
            s.put("notes", PhoneData.list(u, "notes").copy());
            ListTag feed = d.posts.copy();
            for (int i = 0; i < feed.size(); i++) {
                CompoundTag post = feed.getCompound(i);
                post.putBoolean("liked", post.getCompound("likes").contains(p.getUUID().toString()));
                post.putInt("likeCount", post.getCompound("likes").size());
                post.remove("likes");
            }
            s.put("posts", feed);
            ListTag online = new ListTag();
            for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
                if (o == p) continue;
                CompoundTag c = new CompoundTag();
                c.putUUID("id", o.getUUID());
                c.putString("name", o.getGameProfile().getName());
                online.add(c);
            }
            s.put("online", online);
            s.put("friends", friends(p, d));
            d.expireStories();
            ListTag stories = d.stories.copy();
            for (int i = 0; i < stories.size(); i++) {
                CompoundTag story = stories.getCompound(i);
                story.putBoolean("mine", story.getUUID("author").equals(p.getUUID()));
                story.putInt("views", story.getCompound("viewers").size());
                story.putBoolean("seen", story.getCompound("viewers").contains(p.getUUID().toString()));
                story.remove("viewers");
            }
            s.put("stories", stories);
        }
        Net.send(p, "state", s);
    }

    private static void notify(ServerPlayer p, String title, String body) {
        PhoneData d = PhoneData.get(p.server);
        CompoundTag n = new CompoundTag();
        n.putString("title", title);
        n.putString("body", body);
        ListTag notes = PhoneData.list(d.user(p.getUUID()), "notes");
        notes.add(0, n.copy());
        while (notes.size() > 12) notes.remove(notes.size() - 1);
        d.setDirty();
        // no preview on a locked phone
        if (d.user(p.getUUID()).contains("pass")) n.putString("body", "Unlock to view");
        if (hasPhone(p)) Net.send(p, "notify", n);
    }

    static void handle(ServerPlayer p, String kind, CompoundTag in) {
        if (kind.equals("hangup")) { hangUp(p); return; }
        if (!hasPhone(p)) return;
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(p.getUUID());
        String name = p.getGameProfile().getName();

        switch (kind) {
            case "open" -> { open(p); return; }
            case "unlock" -> { unlock(p, u, in.getString("code")); return; }
            case "answer" -> { answer(p); return; }
            case "frame" -> { frame(p, in.getByteArray("png")); return; }
        }
        if (locked(p, d)) {
            // the lock screen still shows the wallpaper
            if (kind.equals("getImage") && in.getString("image").equals(u.getString("wallpaperImage")))
                sendImage(p, d, u, in.getString("image"));
            return;
        }

        switch (kind) {
            case "refresh" -> { }
            case "setPass" -> {
                String code = in.getString("code");
                if (code.isEmpty()) { u.remove("pass"); u.remove("passLen"); }
                else if (code.matches("\\d{4}|\\d{6}")) {
                    u.putString("pass", hash(p, code));
                    u.putInt("passLen", code.length());
                    UNLOCKED.add(p.getUUID());
                }
            }
            case "dark" -> u.putBoolean("dark", in.getBoolean("on"));
            case "wallpaper" -> { u.putInt("wallpaper", Math.floorMod(in.getInt("index"), 6)); u.remove("wallpaperImage"); }
            case "wallpaperPhoto" -> { if (owns(u, "photos", in.getString("image"))) u.putString("wallpaperImage", in.getString("image")); }
            case "install" -> {
                String app = in.getString("app");
                if (List.of("snake", "2048", "tictactoe").contains(app) && !u.getString("apps").contains(app))
                    u.putString("apps", u.getString("apps") + app + ",");
            }
            case "clearNotes" -> u.remove("notes");
            case "photo" -> {
                byte[] png = in.getByteArray("png");
                if (!validPng(png)) return;
                String id = in.getString("image");
                if (!id.matches("[0-9a-f-]{36}") || d.images.contains(id)) return;
                d.images.putByteArray(id, png);
                CompoundTag photo = new CompoundTag();
                photo.putString("image", id);
                ListTag photos = PhoneData.list(u, "photos");
                photos.add(0, photo);
                while (photos.size() > 12) photos.remove(photos.size() - 1);
            }
            case "deletePhoto" -> removeByImage(PhoneData.list(u, "photos"), in.getString("image"));
            case "getImage" -> { sendImage(p, d, u, in.getString("image")); return; }
            case "post" -> {
                if (!owns(u, "photos", in.getString("image"))) return;
                CompoundTag post = new CompoundTag();
                post.putString("id", UUID.randomUUID().toString());
                post.putUUID("author", p.getUUID());
                post.putString("name", name);
                post.putString("image", in.getString("image"));
                post.putString("caption", cut(in.getString("caption")));
                post.put("likes", new CompoundTag());
                d.posts.add(0, post);
                while (d.posts.size() > 25) d.posts.remove(d.posts.size() - 1);
                for (ServerPlayer o : p.server.getPlayerList().getPlayers())
                    if (o != p) notify(o, "Blockgram", name + " posted a photo");
            }
            case "like" -> {
                for (int i = 0; i < d.posts.size(); i++) {
                    CompoundTag post = d.posts.getCompound(i);
                    if (!post.getString("id").equals(in.getString("id"))) continue;
                    CompoundTag likes = post.getCompound("likes");
                    String me = p.getUUID().toString();
                    if (likes.contains(me)) likes.remove(me);
                    else {
                        likes.putBoolean(me, true);
                        ServerPlayer author = p.server.getPlayerList().getPlayer(post.getUUID("author"));
                        if (author != null && author != p) notify(author, "Blockgram", name + " liked your photo");
                    }
                }
            }
            case "snap" -> {
                if (!owns(u, "photos", in.getString("image"))) return;
                UUID to = in.getUUID("to");
                if (to.equals(p.getUUID()) || !d.users.contains(to.toString())) return;
                CompoundTag snap = new CompoundTag();
                snap.putString("image", in.getString("image"));
                snap.putString("from", name);
                snap.putUUID("fromId", p.getUUID());
                snap.putString("caption", cut(in.getString("caption")));
                snap.putInt("filter", in.getInt("filter"));
                snap.putInt("seconds", Math.max(3, Math.min(10, in.getInt("seconds"))));
                ListTag inbox = PhoneData.list(d.user(to), "snaps");
                inbox.add(snap);
                while (inbox.size() > 10) inbox.remove(0);
                streak(d.pair(p.getUUID(), to), p.getUUID());
                ServerPlayer target = p.server.getPlayerList().getPlayer(to);
                if (target != null) notify(target, "Blink", name + " sent you a snap");
                notify(p, "Blink", "Snap sent");
            }
            // Sends the picture one last time, then removes it: snaps can be viewed once.
            case "viewSnap" -> {
                ListTag inbox = PhoneData.list(u, "snaps");
                for (int i = 0; i < inbox.size(); i++) {
                    CompoundTag snap = inbox.getCompound(i);
                    if (!snap.getString("image").equals(in.getString("image"))) continue;
                    sendImage(p, d, u, in.getString("image"));
                    ServerPlayer from = p.server.getPlayerList().getPlayer(snap.getUUID("fromId"));
                    inbox.remove(i);
                    if (from != null) notify(from, "Blink", name + " opened your snap");
                    break;
                }
            }
            case "story" -> {
                if (!owns(u, "photos", in.getString("image"))) return;
                CompoundTag story = new CompoundTag();
                story.putString("id", UUID.randomUUID().toString());
                story.putUUID("author", p.getUUID());
                story.putString("name", name);
                story.putString("image", in.getString("image"));
                story.putString("caption", cut(in.getString("caption")));
                story.putInt("filter", in.getInt("filter"));
                story.putInt("seconds", Math.max(3, Math.min(10, in.getInt("seconds"))));
                story.putLong("time", System.currentTimeMillis());
                story.put("viewers", new CompoundTag());
                d.stories.add(0, story);
                while (d.stories.size() > 20) d.stories.remove(d.stories.size() - 1);
                notify(p, "Blink", "Added to your story");
            }
            case "viewStory" -> {
                for (int i = 0; i < d.stories.size(); i++) {
                    CompoundTag story = d.stories.getCompound(i);
                    if (!story.getString("id").equals(in.getString("id")) || story.getUUID("author").equals(p.getUUID())) continue;
                    story.getCompound("viewers").putBoolean(p.getUUID().toString(), true);
                }
            }
            case "chat" -> {
                UUID to = in.getUUID("to");
                String text = cut(in.getString("text")).strip();
                if (text.isEmpty() || to.equals(p.getUUID()) || !d.users.contains(to.toString())) return;
                CompoundTag msg = new CompoundTag();
                msg.putString("from", name);
                msg.putString("text", text);
                ListTag msgs = PhoneData.list(d.pair(p.getUUID(), to), "msgs");
                msgs.add(msg);
                while (msgs.size() > 12) msgs.remove(0);
                CompoundTag unread = d.user(to).getCompound("unread");
                unread.putInt(p.getUUID().toString(), unread.getInt(p.getUUID().toString()) + 1);
                d.user(to).put("unread", unread);
                ServerPlayer target = p.server.getPlayerList().getPlayer(to);
                if (target != null) notify(target, "Blink", name + ": " + text);
            }
            case "openChat" -> u.getCompound("unread").remove(in.getUUID("to").toString());
            case "call" -> call(p, in.getUUID("to"), in.getBoolean("video"));
            default -> { return; }
        }
        d.setDirty();
        sendState(p, false);
    }

    private static ListTag friends(ServerPlayer p, PhoneData d) {
        ListTag out = new ListTag();
        CompoundTag unread = d.user(p.getUUID()).getCompound("unread");
        for (String key : d.users.getAllKeys()) {
            String name = d.users.getCompound(key).getString("name");
            if (key.equals(p.getUUID().toString()) || name.isEmpty()) continue;
            UUID id = UUID.fromString(key);
            CompoundTag pair = d.pair(p.getUUID(), id);
            CompoundTag f = new CompoundTag();
            f.putUUID("id", id);
            f.putString("name", name);
            f.putBoolean("online", p.server.getPlayerList().getPlayer(id) != null);
            f.putInt("unread", unread.getInt(key));
            f.putInt("streak", pair.getLong("streakDay") >= today() - 1 ? pair.getInt("streak") : 0);
            f.put("msgs", PhoneData.list(pair, "msgs").copy());
            out.add(f);
        }
        return out;
    }

    private static long today() { return System.currentTimeMillis() / 86_400_000L; }

    /** A streak grows on each day that both friends send a snap. */
    private static void streak(CompoundTag pair, UUID sender) {
        long day = today();
        pair.putLong("sent_" + sender, day);
        long both = pair.getAllKeys().stream().filter(k -> k.startsWith("sent_") && pair.getLong(k) == day).count();
        if (both < 2 || pair.getLong("streakDay") == day) return;
        pair.putInt("streak", pair.getLong("streakDay") == day - 1 ? pair.getInt("streak") + 1 : 1);
        pair.putLong("streakDay", day);
    }

    private static void unlock(ServerPlayer p, CompoundTag u, String code) {
        long now = System.currentTimeMillis();
        if (now < WAIT.getOrDefault(p.getUUID(), 0L)) { notify(p, "Passcode", "Wait 30 seconds"); return; }
        if (hash(p, code).equals(u.getString("pass"))) {
            UNLOCKED.add(p.getUUID());
            FAILS.remove(p.getUUID());
        } else if (FAILS.merge(p.getUUID(), 1, Integer::sum) >= 5) {
            WAIT.put(p.getUUID(), now + 30_000);
            FAILS.remove(p.getUUID());
        }
        sendState(p, false);
    }

    private static void call(ServerPlayer p, UUID target, boolean video) {
        ServerPlayer to = p.server.getPlayerList().getPlayer(target);
        if (to == null || to == p || !hasPhone(to)) { notify(p, "Phone", "Unavailable"); return; }
        if (CALLS.containsKey(p.getUUID()) || CALLS.containsKey(target)) { notify(p, "Phone", "Line busy"); return; }
        Call c = new Call();
        c.caller = p.getUUID();
        c.callee = target;
        c.video = video;
        CALLS.put(c.caller, c);
        CALLS.put(c.callee, c);
        callState(p, "calling", to.getGameProfile().getName(), video);
        callState(to, "ringing", p.getGameProfile().getName(), video);
        notify(to, video ? "FaceCall" : "Phone", p.getGameProfile().getName() + " is calling");
    }

    private static void answer(ServerPlayer p) {
        Call c = CALLS.get(p.getUUID());
        if (c == null || c.active || !c.callee.equals(p.getUUID())) return;
        ServerPlayer caller = p.server.getPlayerList().getPlayer(c.caller);
        if (caller == null) { hangUp(p); return; }
        c.active = true;
        boolean audio = ModList.get().isLoaded("voicechat") && Voice.join(caller, p);
        if (!audio) {
            notify(p, "Phone", "No voice: check Simple Voice Chat");
            notify(caller, "Phone", "No voice: check Simple Voice Chat");
        }
        callState(p, "active", caller.getGameProfile().getName(), c.video);
        callState(caller, "active", p.getGameProfile().getName(), c.video);
    }

    private static void hangUp(ServerPlayer p) {
        Call c = CALLS.remove(p.getUUID());
        if (c == null) return;
        UUID otherId = c.other(p.getUUID());
        CALLS.remove(otherId);
        ServerPlayer other = p.server.getPlayerList().getPlayer(otherId);
        if (c.active && ModList.get().isLoaded("voicechat")) {
            Voice.leave(p);
            if (other != null) Voice.leave(other);
        }
        callState(p, "none", "", false);
        if (other != null) callState(other, "none", "", false);
    }

    private static void frame(ServerPlayer p, byte[] png) {
        Call c = CALLS.get(p.getUUID());
        if (c == null || !c.active || !c.video || !validPng(png)) return;
        ServerPlayer other = p.server.getPlayerList().getPlayer(c.other(p.getUUID()));
        if (other == null) return;
        CompoundTag t = new CompoundTag();
        t.putByteArray("png", png);
        Net.send(other, "frame", t);
    }

    private static void callState(ServerPlayer p, String state, String name, boolean video) {
        CompoundTag t = new CompoundTag();
        t.putString("state", state);
        t.putString("name", name);
        t.putBoolean("video", video);
        Net.send(p, "call", t);
    }

    private static void sendImage(ServerPlayer p, PhoneData d, CompoundTag u, String id) {
        boolean allowed = owns(u, "photos", id) || owns(u, "snaps", id) || id.equals(u.getString("wallpaperImage"));
        for (int i = 0; i < d.posts.size(); i++) allowed |= d.posts.getCompound(i).getString("image").equals(id);
        d.expireStories();
        for (int i = 0; i < d.stories.size(); i++) allowed |= d.stories.getCompound(i).getString("image").equals(id);
        if (!allowed || !d.images.contains(id)) return;
        CompoundTag t = new CompoundTag();
        t.putString("image", id);
        t.putByteArray("png", d.images.getByteArray(id));
        Net.send(p, "image", t);
    }

    private static boolean owns(CompoundTag u, String list, String image) {
        ListTag l = u.getList(list, Tag.TAG_COMPOUND);
        for (int i = 0; i < l.size(); i++) if (l.getCompound(i).getString("image").equals(image)) return true;
        return false;
    }

    private static void removeByImage(ListTag l, String image) {
        for (int i = l.size() - 1; i >= 0; i--) if (l.getCompound(i).getString("image").equals(image)) l.remove(i);
    }

    /** Only small PNGs, so nobody can crash other players with a huge picture. */
    private static boolean validPng(byte[] b) {
        if (b.length < 33 || b.length > 30_000 || b[0] != (byte) 0x89 || b[1] != 'P') return false;
        ByteBuffer header = ByteBuffer.wrap(b, 16, 8);
        int w = header.getInt(), h = header.getInt();
        return w > 0 && w <= 160 && h > 0 && h <= 160 && w * h <= 16_000;
    }

    private static String cut(String s) { return s.length() > 40 ? s.substring(0, 40) : s; }

    private static String hash(ServerPlayer p, String code) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest((p.getUUID() + code).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
