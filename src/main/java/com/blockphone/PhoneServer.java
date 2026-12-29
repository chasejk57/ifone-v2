package com.blockphone;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.neoforged.fml.ModList;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class PhoneServer {
    private static final class Call {
        UUID caller, callee;           // players
        UUID callerPhone, calleePhone; // the phones they are using
        boolean video, active;
        UUID other(UUID me) { return me.equals(caller) ? callee : caller; }
    }

    private static final class Match {
        String game; UUID a, b; Board board; boolean accepted;
    }
    private static final Map<String, Match> MATCHES = new LinkedHashMap<>();
    private static final Map<UUID, Call> CALLS = new HashMap<>();
    private static final Set<UUID> UNLOCKED = new HashSet<>();
    /** player -> the phone they have open */
    private static final Map<UUID, UUID> ACTIVE = new HashMap<>();
    private static int ticks;

    /** A laptop someone is sitting at. It counts as one of their devices while they stay close. */
    private record Seat(UUID device, BlockPos pos, String dim) { }
    private static final Map<UUID, Seat> SEATS = new HashMap<>();

    static void openLaptop(ServerPlayer p, BlockPos pos) {
        PhoneData d = PhoneData.get(p.server);
        String dim = p.level().dimension().location().toString();
        UUID id = UUID.nameUUIDFromBytes(("laptop|" + dim + "|" + pos.asLong())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        SEATS.values().removeIf(seat -> seat.device().equals(id)); // one person at a time
        CompoundTag u = d.user(id);
        if (u.getString("name").isEmpty()) {
            Set<String> names = new HashSet<>();
            for (String key : d.users.getAllKeys()) names.add(d.users.getCompound(key).getString("name"));
            String base = p.getGameProfile().getName() + " Laptop", name = base;
            for (int n = 2; names.contains(name); n++) name = base + " " + n;
            u.putString("name", name);
            d.setDirty();
        }
        if (!u.getBoolean("setup")) {
            u.putBoolean("setup", true);
            u.putString("apps", u.getString("apps") + "chess,checkers,connect4,tictactoe,snake,2048,");
            d.setDirty();
        }
        SEATS.put(p.getUUID(), new Seat(id, pos.immutable(), dim));
        ACTIVE.put(p.getUUID(), id);
        UNLOCKED.remove(p.getUUID());
        ONLINE.remove(p.getUUID());
        sendState(p, true);
        deliver(p);
    }

    private static boolean seated(ServerPlayer p, UUID device) {
        Seat seat = SEATS.get(p.getUUID());
        return seat != null && seat.device().equals(device)
                && seat.dim().equals(p.level().dimension().location().toString())
                && p.blockPosition().closerThan(seat.pos(), 8)
                && p.level().getBlockState(seat.pos()).is(BlockPhone.LAPTOP.get());
    }

    // ---- bluetooth and hotspot

    /** Actions that use the paired phone's account when done from a laptop. */
    private static final Set<String> ACCOUNT = Set.of("message", "newChat", "post", "like", "snap", "viewSnap",
            "story", "viewStory", "chat", "openChat");

    /** Whether someone carrying this phone is within range of the player. */
    private static boolean near(ServerPlayer p, UUID phone, double range) {
        ServerPlayer h = holder(p.server, phone);
        return h != null && h.level() == p.level() && h.distanceTo(p) <= range;
    }

    /** The phone this laptop is connected to right now, or null. */
    private static UUID linked(ServerPlayer p, PhoneData d, UUID laptop) {
        CompoundTag u = d.user(laptop);
        String link = u.getString("link");
        if (link.isEmpty() || u.getBoolean("btOff") || d.user(UUID.fromString(link)).getBoolean("btOff")) return null;
        UUID phone = UUID.fromString(link);
        return near(p, phone, 16) ? phone : null;
    }

    /** Whose messages and social apps a device shows. */
    private static UUID account(ServerPlayer p, PhoneData d, UUID device) {
        if (!seated(p, device)) return device;
        UUID phone = linked(p, d, device);
        return phone == null ? device : phone;
    }

    /** Copies new photos from the paired phone. A photo deleted on the laptop does not come back. */
    private static void syncPhotos(PhoneData d, UUID laptop, UUID phone) {
        CompoundTag u = d.user(laptop);
        ListTag from = PhoneData.list(d.user(phone), "photos"), to = PhoneData.list(u, "photos");
        String before = u.getString("synced");
        StringBuilder now = new StringBuilder();
        boolean added = false;
        for (int i = from.size() - 1; i >= 0; i--) { // oldest first, so the newest ends up on top
            String id = from.getCompound(i).getString("image");
            now.append(id).append(',');
            if (before.contains(id) || owns(u, "photos", id)) continue;
            to.add(0, from.getCompound(i).copy());
            added = true;
        }
        while (to.size() > 24) to.remove(to.size() - 1);
        if (added || !before.equals(now.toString())) {
            u.putString("synced", now.toString());
            d.setDirty();
        }
    }

    private static void bluetoothState(ServerPlayer p, PhoneData d, UUID me, CompoundTag s) {
        CompoundTag u = d.user(me);
        s.putBoolean("btOff", u.getBoolean("btOff"));
        s.putBoolean("hotspot", u.getBoolean("hotspot"));
        s.putBoolean("hotLocked", !u.getString("hotspotPass").isEmpty());
        String link = u.getString("link");
        s.putString("linkName", link.isEmpty() ? "" : phoneName(d, UUID.fromString(link)));
        s.putBoolean("linked", seated(p, me) && linked(p, d, me) != null);
        ListTag mine = new ListTag();
        for (ItemStack stack : phones(p)) {
            UUID id = stack.get(BlockPhone.PHONE_ID.get());
            if (id == null) continue;
            CompoundTag t = new CompoundTag();
            t.putUUID("id", id);
            t.putString("name", phoneName(d, id));
            t.putBoolean("hasPass", d.user(id).contains("pass"));
            mine.add(t);
        }
        s.put("devices", mine);
        ListTag laptops = new ListTag();
        for (String key : d.users.getAllKeys()) {
            if (!d.users.getCompound(key).getString("link").equals(me.toString())) continue;
            CompoundTag t = new CompoundTag();
            t.putUUID("id", UUID.fromString(key));
            t.putString("name", d.users.getCompound(key).getString("name"));
            laptops.add(t);
        }
        s.put("laptops", laptops);
    }

    private static void pair(ServerPlayer p, CompoundTag laptop, UUID phone, String code) {
        if (phones(p).stream().noneMatch(s -> phone.equals(s.get(BlockPhone.PHONE_ID.get())))) return;
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(phone);
        if (u.contains("pass")) {
            long now = System.currentTimeMillis();
            if (now < WAIT.getOrDefault(phone, 0L)) { alert(p, "Bluetooth", "Wait 30 seconds"); return; }
            if (!hash(phone, code).equals(u.getString("pass"))) {
                if (FAILS.merge(phone, 1, Integer::sum) >= 5) {
                    WAIT.put(phone, now + 30_000);
                    FAILS.remove(phone);
                }
                alert(p, "Bluetooth", "Wrong phone passcode");
                return;
            }
        }
        laptop.putString("link", phone.toString());
        laptop.remove("synced");
        laptop.remove("btOff");
        u.remove("btOff");
        alert(p, "Bluetooth", "Paired with " + phoneName(d, phone));
    }

    /** Phones sharing their internet within reach, other than this device itself. */
    private static List<UUID> hotspots(ServerPlayer p, PhoneData d, CompoundTag u) {
        List<UUID> out = new ArrayList<>();
        for (String key : d.users.getAllKeys()) {
            CompoundTag o = d.users.getCompound(key);
            if (o == u || !o.getBoolean("hotspot") || !mobile(p.server, o)) continue;
            UUID id = UUID.fromString(key);
            if (near(p, id, 10)) out.add(id);
        }
        return out;
    }

    private static boolean joinedHotspot(PhoneData d, CompoundTag u, UUID phone) {
        String pass = d.user(phone).getString("hotspotPass");
        return pass.isEmpty() || u.getString("link").equals(phone.toString()) // a paired laptop needs no password
                || u.getCompound("joined").getString("hot|" + phone).equals(pass);
    }

    /** Every phone and open laptop that can be invited to a game right now. */
    private static ListTag gamers(MinecraftServer server, PhoneData d, UUID me) {
        ListTag out = new ListTag();
        for (ServerPlayer o : server.getPlayerList().getPlayers()) {
            List<UUID> devices = new ArrayList<>();
            for (ItemStack stack : phones(o)) {
                UUID id = stack.get(BlockPhone.PHONE_ID.get());
                if (id != null) devices.add(id);
            }
            Seat seat = SEATS.get(o.getUUID());
            if (seat != null && seated(o, seat.device())) devices.add(seat.device());
            for (UUID id : devices) {
                if (id.equals(me) || !wifi(o, id)) continue;
                CompoundTag t = new CompoundTag();
                t.putUUID("id", id);
                t.putString("name", phoneName(d, id));
                out.add(t);
            }
        }
        return out;
    }
    private static final Map<UUID, Boolean> ONLINE = new HashMap<>();
    private static final Set<String> NEEDS_WIFI = Set.of("message", "newChat", "invite", "accept", "move", "call",
            "post", "like", "snap", "viewSnap", "story", "viewStory", "chat", "install", "buy");

    private static CompoundTag router(PhoneData d, ServerPlayer p, BlockPos pos) {
        String dim = p.level().dimension().location().toString();
        for (int i = 0; i < d.routers.size(); i++) {
            CompoundTag r = d.routers.getCompound(i);
            if (r.getLong("pos") == pos.asLong() && r.getString("dim").equals(dim)) return r;
        }
        return null;
    }

    /** The router's block is in range of the player and its plan is paid. */
    private static boolean inRange(ServerPlayer p, CompoundTag r) {
        BlockPos pos = BlockPos.of(r.getLong("pos"));
        return r.getLong("until") > p.server.overworld().getGameTime()
                && r.getString("dim").equals(p.level().dimension().location().toString())
                && p.blockPosition().closerThan(pos, 48) && p.level().getBlockState(pos).is(BlockPhone.ROUTER.get());
    }

    private static String key(CompoundTag r) { return r.getString("dim") + "|" + r.getLong("pos"); }

    private static boolean joined(CompoundTag u, CompoundTag r) {
        String pass = r.getString("pass");
        return pass.isEmpty() || u.getCompound("joined").getString(key(r)).equals(pass);
    }

    private static void remember(CompoundTag u, CompoundTag r, String pass) {
        CompoundTag j = u.getCompound("joined");
        j.putString(key(r), pass);
        u.put("joined", j);
    }

    private static boolean mobile(MinecraftServer server, CompoundTag u) {
        return u.getBoolean("data") && active(server, u);
    }

    /** Whether this phone, carried by this player, is online. */
    private static boolean wifi(ServerPlayer p, UUID phone) {
        if (phone == null) return false;
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(phone);
        if (mobile(p.server, u)) return true;
        if (u.getBoolean("wifiOff")) return false;
        for (int i = 0; i < d.routers.size(); i++) {
            CompoundTag r = d.routers.getCompound(i);
            if (inRange(p, r) && joined(u, r)) return true;
        }
        for (UUID hot : hotspots(p, d, u)) if (joinedHotspot(d, u, hot)) return true;
        return false;
    }

    private static ListTag networks(ServerPlayer p, PhoneData d, CompoundTag u) {
        ListTag out = new ListTag();
        for (int i = 0; i < d.routers.size() && out.size() < 6; i++) {
            CompoundTag r = d.routers.getCompound(i);
            if (!inRange(p, r)) continue;
            CompoundTag t = new CompoundTag();
            t.putString("key", key(r));
            t.putString("name", r.getString("name").isEmpty() ? "Wi-Fi" : r.getString("name"));
            t.putBoolean("locked", !r.getString("pass").isEmpty());
            t.putBoolean("joined", joined(u, r));
            out.add(t);
        }
        for (UUID hot : hotspots(p, d, u)) {
            CompoundTag t = new CompoundTag();
            t.putString("key", "hot|" + hot);
            t.putString("name", phoneName(d, hot) + "'s Hotspot");
            t.putBoolean("locked", !d.user(hot).getString("hotspotPass").isEmpty());
            t.putBoolean("joined", joinedHotspot(d, u, hot));
            out.add(t);
        }
        return out;
    }

    private static CompoundTag routerByKey(PhoneData d, String key) {
        for (int i = 0; i < d.routers.size(); i++)
            if (key(d.routers.getCompound(i)).equals(key)) return d.routers.getCompound(i);
        return null;
    }

    private static boolean take(ServerPlayer p, net.minecraft.world.item.Item item, int cost) {
        var inv = p.getInventory();
        int have = 0;
        for (int i = 0; i < inv.getContainerSize(); i++)
            if (inv.getItem(i).is(item)) have += inv.getItem(i).getCount();
        if (have < cost) return false;
        for (int i = 0; i < inv.getContainerSize() && cost > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(item)) continue;
            int n = Math.min(cost, s.getCount());
            s.shrink(n);
            cost -= n;
        }
        return true;
    }

    private record Drop(FallingBlockEntity entity, int deal) { }
    private static final List<Drop> DROPS = new ArrayList<>();

    private static void buy(ServerPlayer p, int deal) {
        if (deal < 0 || deal >= Shop.DEALS.length) return;
        int price = Shop.DEALS[deal].price();
        if (!take(p, Items.IRON_INGOT, price)) { alert(p, "DropShop", "You need " + price + " iron ingots"); return; }
        var level = p.serverLevel();
        BlockPos start = p.blockPosition().relative(p.getDirection(), 2);
        if (!level.getBlockState(start).isAir() || !level.getBlockState(start.above()).isAir()) start = p.blockPosition();
        start = start.above();
        for (int i = 0; i < 30 && start.getY() < level.getMaxBuildHeight() - 1 && level.getBlockState(start.above()).isAir(); i++)
            start = start.above();
        FallingBlockEntity crate = FallingBlockEntity.fall(level, start,
                BlockPhone.CRATE.get().defaultBlockState().setValue(CrateBlock.DEAL, deal));
        crate.dropItem = false;
        DROPS.add(new Drop(crate, deal));
        alert(p, "DropShop", "Look up! Your crate is coming");
    }

    /** A crate that could not land as a block just spills its items. */
    private static void checkDrops() {
        DROPS.removeIf(drop -> {
            FallingBlockEntity e = drop.entity();
            if (!e.isRemoved()) return false;
            if (!e.level().getBlockState(e.blockPosition()).is(BlockPhone.CRATE.get()))
                net.minecraft.world.level.block.Block.popResource(e.level(), e.blockPosition(), CrateBlock.contents(drop.deal()));
            return true;
        });
    }

    /** A router block the player is standing next to, or null. */
    private static BlockPos nearRouter(ServerPlayer p) {
        BlockPos at = p.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-6, -4, -6), at.offset(6, 4, 6)))
            if (p.level().getBlockState(pos).is(BlockPhone.ROUTER.get())) return pos.immutable();
        return null;
    }

    private static void payWifi(ServerPlayer p, PhoneData d, boolean year) {
        BlockPos pos = nearRouter(p);
        if (pos == null) { alert(p, "Wi-Fi", "Stand next to your router"); return; }
        int cost = year ? 20 : 3;
        if (!take(p, Items.IRON_INGOT, cost)) { alert(p, "Wi-Fi", "You need " + cost + " iron ingots"); return; }
        CompoundTag r = router(d, p, pos);
        if (r == null) {
            r = new CompoundTag();
            r.putString("dim", p.level().dimension().location().toString());
            r.putLong("pos", pos.asLong());
            d.routers.add(r);
        }
        if (r.getString("owner").isEmpty()) {
            r.putString("owner", p.getUUID().toString());
            r.putString("name", p.getGameProfile().getName() + "'s Wi-Fi");
        }
        long from = Math.max(r.getLong("until"), p.server.overworld().getGameTime()); // extends a running plan
        r.putLong("until", from + (year ? 365 : 30) * 24000L);
    }
    private static final Map<UUID, Integer> FAILS = new HashMap<>();
    private static final Map<UUID, Long> WAIT = new HashMap<>();

    static void reset() { DROPS.clear(); ONLINE.clear(); MATCHES.clear(); CALLS.clear(); UNLOCKED.clear(); ACTIVE.clear(); SEATS.clear(); FAILS.clear(); WAIT.clear(); }

    static void logout(Player p) {
        if (p instanceof ServerPlayer sp) hangUp(sp);
        UNLOCKED.remove(p.getUUID());
        ACTIVE.remove(p.getUUID());
        SEATS.remove(p.getUUID());
    }

    // ---- which phone is which

    /** Phones the player is carrying, hands first. */
    private static List<ItemStack> phones(ServerPlayer p) {
        List<ItemStack> found = new ArrayList<>();
        List<ItemStack> all = new ArrayList<>(List.of(p.getMainHandItem(), p.getOffhandItem()));
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) all.add(p.getInventory().getItem(i));
        all.add(p.containerMenu.getCarried());
        for (ItemStack s : all)
            if (s.is(BlockPhone.PHONE.get()) && found.stream().noneMatch(o -> o == s)) found.add(s);
        return found;
    }

    private static boolean carries(ServerPlayer p, UUID phone) {
        return phone != null && (seated(p, phone)
                || phones(p).stream().anyMatch(s -> phone.equals(s.get(BlockPhone.PHONE_ID.get()))));
    }

    /** Whoever is carrying this phone right now, or null. */
    private static ServerPlayer holder(MinecraftServer server, UUID phone) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (carries(p, phone)) return p;
        return null;
    }

    private static String phoneName(PhoneData d, UUID phone) {
        return d.user(phone).getString("name");
    }

    /** Gives a brand new phone its id and name. */
    private static UUID setUp(ServerPlayer p, ItemStack stack) {
        UUID id = stack.get(BlockPhone.PHONE_ID.get());
        if (id != null) return id;
        PhoneData d = PhoneData.get(p.server);
        String owner = p.getUUID().toString();
        // the first phone a player sets up takes over data saved before phones were separate
        boolean inherit = d.users.contains(owner) && !d.users.getCompound(owner).getBoolean("claimed");
        id = inherit ? p.getUUID() : UUID.randomUUID();
        Set<String> names = new HashSet<>();
        for (String key : d.users.getAllKeys())
            if (!key.equals(id.toString())) names.add(d.users.getCompound(key).getString("name"));
        String base = p.getGameProfile().getName(), name = base;
        for (int n = 2; names.contains(name); n++) name = base + " " + n;
        CompoundTag u = d.user(id);
        u.putString("name", name);
        u.putBoolean("claimed", true);
        d.setDirty();
        stack.set(BlockPhone.PHONE_ID.get(), id);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name + "'s Phone"));
        return id;
    }

    static void open(ServerPlayer p, ItemStack stack) {
        ACTIVE.put(p.getUUID(), setUp(p, stack));
        UNLOCKED.remove(p.getUUID());
        sendState(p, true);
        deliver(p);
    }

    private static final long PLAN = 30 * 24000L; // 30 in-game days

    private static boolean active(MinecraftServer server, CompoundTag u) {
        return u.getLong("paidUntil") > server.overworld().getGameTime();
    }

    /** Shows notifications that arrived while nobody was carrying the phone. */
    private static void deliver(ServerPlayer p) {
        UUID me = ACTIVE.get(p.getUUID());
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(me);
        ListTag notes = PhoneData.list(u, "notes");
        boolean online = wifi(p, me);
        for (int i = notes.size() - 1; i >= 0; i--) {
            CompoundTag stored = notes.getCompound(i);
            if (!stored.getBoolean("unsent") || (!online && !stored.getString("title").equals("Plan expired"))) continue;
            stored.remove("unsent");
            CompoundTag n = stored.copy();
            n.putString("phone", me.toString());
            if (u.contains("pass")) n.putString("body", "Unlock to view");
            Net.send(p, "notify", n);
            d.setDirty();
        }
    }

    private static void pay(ServerPlayer p, CompoundTag u, String carrier, boolean data) {
        if (!List.of("telus", "bell", "rogers").contains(carrier)) return;
        if (active(p.server, u) && carrier.equals(u.getString("carrier")) && u.getBoolean("data") == data) return;
        if (!take(p, data ? Items.DIAMOND : Items.IRON_INGOT, 1)) {
            alert(p, "Plan", data ? "You need 1 diamond" : "You need 1 iron ingot");
            return;
        }
        u.putString("carrier", carrier);
        u.putBoolean("data", data);
        u.putLong("paidUntil", p.server.overworld().getGameTime() + PLAN);
        u.remove("warned");
    }

    /** The phone with this number, or null. */
    private static UUID byNumber(PhoneData d, String number) {
        if (number.isEmpty()) return null;
        for (String key : d.users.getAllKeys())
            if (d.users.getCompound(key).getString("number").equals(number)) return UUID.fromString(key);
        return null;
    }

    /** Hang up or close the screen when a phone leaves someone's pockets. */
    static void tick(MinecraftServer server) {
        if (++ticks % 10 != 0) return;
        checkDrops();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            for (ItemStack stack : phones(p)) {
                UUID id = stack.get(BlockPhone.PHONE_ID.get());
                if (id == null) continue;
                PhoneData d = PhoneData.get(server);
                CompoundTag u = d.user(id);
                if (!u.contains("carrier") || u.getBoolean("warned") || active(server, u)) continue;
                u.putBoolean("warned", true);
                d.setDirty();
                notify(server, id, "Plan expired", "Renew in your carrier app");
            }
            Call c = CALLS.get(p.getUUID());
            if (c != null) {
                UUID mine = p.getUUID().equals(c.caller) ? c.callerPhone : c.calleePhone;
                if (!carries(p, mine) || !wifi(p, mine)) hangUp(p);
            }
            UUID open = ACTIVE.get(p.getUUID());
            if (open != null && carries(p, open)) {
                boolean online = wifi(p, open);
                if (!Boolean.valueOf(online).equals(ONLINE.put(p.getUUID(), online))) {
                    sendState(p, false);
                    if (online) deliver(p);
                }
            }
            if (open != null && !carries(p, open)) {
                ACTIVE.remove(p.getUUID());
                UNLOCKED.remove(p.getUUID());
                Net.send(p, "close", new CompoundTag());
            }
        }
    }

    private static boolean locked(ServerPlayer p, PhoneData d) {
        return d.user(ACTIVE.get(p.getUUID())).contains("pass") && !UNLOCKED.contains(p.getUUID());
    }

    private static void sendState(ServerPlayer p, boolean open) {
        UUID me = ACTIVE.get(p.getUUID());
        if (me == null) return;
        PhoneData d = PhoneData.get(p.server);
        CompoundTag u = d.user(me);
        CompoundTag s = new CompoundTag();
        boolean locked = locked(p, d);
        UUID acct = account(p, d, me);
        CompoundTag a = d.user(acct);
        s.putString("name", phoneName(d, me));
        s.putString("id", me.toString());
        s.putBoolean("laptop", seated(p, me));
        s.putString("number", a.getString("number"));
        s.putBoolean("wifi", wifi(p, me));
        s.putBoolean("data", mobile(p.server, u));
        s.putBoolean("wifiOff", u.getBoolean("wifiOff"));
        s.put("networks", networks(p, d, u));
        BlockPos near = nearRouter(p);
        CompoundTag r = near == null ? null : router(d, p, near);
        long wifiLeft = r == null ? 0 : r.getLong("until") - p.server.overworld().getGameTime();
        s.putInt("router", near == null ? -1 : (int) ((Math.max(0, wifiLeft) + 23999) / 24000));
        s.putString("carrier", u.getString("carrier"));
        long left = u.getLong("paidUntil") - p.server.overworld().getGameTime();
        s.putInt("days", left > 0 ? (int) ((left + 23999) / 24000) : 0);
        s.putBoolean("open", open);
        s.putBoolean("locked", locked);
        s.putBoolean("hasPass", u.contains("pass"));
        s.putInt("passLen", u.contains("passLen") ? u.getInt("passLen") : 4);
        s.putBoolean("dark", u.getBoolean("dark"));
        s.putString("wallpaperImage", u.getString("wallpaperImage"));
        s.putInt("wallpaper", u.getInt("wallpaper"));
        if (!locked) {
            s.putString("apps", u.getString("apps"));
            if (!acct.equals(me)) syncPhotos(d, me, acct);
            s.put("photos", PhoneData.list(u, "photos").copy());
            s.put("snaps", PhoneData.list(a, "snaps").copy());
            bluetoothState(p, d, me, s);
            ListTag feed = d.posts.copy();
            for (int i = 0; i < feed.size(); i++) {
                CompoundTag post = feed.getCompound(i);
                post.putBoolean("liked", post.getCompound("likes").contains(acct.toString()));
                post.putInt("likeCount", post.getCompound("likes").size());
                post.remove("likes");
            }
            s.put("posts", feed);
            ListTag online = new ListTag();
            for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
                if (o == p) continue;
                for (ItemStack stack : phones(o)) {
                    UUID other = stack.get(BlockPhone.PHONE_ID.get());
                    if (other == null) continue;
                    CompoundTag c = new CompoundTag();
                    c.putUUID("id", other);
                    c.putString("name", phoneName(d, other));
                    c.putString("number", d.user(other).getString("number"));
                    online.add(c);
                }
            }
            s.put("online", online);
            s.put("gamers", gamers(p.server, d, me));
            s.put("friends", friends(p.server, d, acct));
            extras(d, me, acct, s);
            d.expireStories();
            ListTag stories = d.stories.copy();
            for (int i = 0; i < stories.size(); i++) {
                CompoundTag story = stories.getCompound(i);
                story.putBoolean("mine", story.getUUID("author").equals(acct));
                story.putInt("views", story.getCompound("viewers").size());
                story.putBoolean("seen", story.getCompound("viewers").contains(acct.toString()));
                story.remove("viewers");
            }
            s.put("stories", stories);
        }
        Net.send(p, "state", s);
    }

    /** Saved on the phone, and shown to whoever is carrying it. */
    private static void notify(MinecraftServer server, UUID phone, String title, String body) {
        PhoneData d = PhoneData.get(server);
        CompoundTag u = d.user(phone);
        CompoundTag n = new CompoundTag();
        n.putString("title", title);
        n.putString("body", body);
        ListTag notes = PhoneData.list(u, "notes");
        notes.add(0, n.copy());
        while (notes.size() > 12) notes.remove(notes.size() - 1);
        d.setDirty();
        ServerPlayer p = holder(server, phone);
        // message alerts are titled with the sender's name, so skip only the phone-only kinds
        if (!List.of("Games", "Phone", "FaceCall", "Plan expired").contains(title)) {
            boolean shown = false;
            for (var entry : SEATS.entrySet()) {
                ServerPlayer q = server.getPlayerList().getPlayer(entry.getKey());
                UUID laptop = entry.getValue().device();
                if (q == null || !laptop.equals(ACTIVE.get(q.getUUID())) || !seated(q, laptop)
                        || !phone.equals(linked(q, d, laptop)) || !wifi(q, laptop)) continue;
                CompoundTag copy = n.copy();
                copy.putString("phone", laptop.toString());
                if (d.user(laptop).contains("pass") && !UNLOCKED.contains(q.getUUID())) copy.putString("body", "Unlock to view");
                Net.send(q, "notify", copy);
                shown |= q == p;
            }
            if (shown) return;
        }
        if (p == null || (!title.equals("Plan expired") && !wifi(p, phone))) {
            notes.getCompound(0).putBoolean("unsent", true); // shown once the phone is online
            return;
        }
        n.putString("phone", phone.toString());
        boolean unlocked = phone.equals(ACTIVE.get(p.getUUID())) && UNLOCKED.contains(p.getUUID());
        if (u.contains("pass") && !unlocked) n.putString("body", "Unlock to view");
        if (phones(p).size() > 1) n.putString("title", title + " - " + u.getString("name"));
        Net.send(p, "notify", n);
    }

    /** A message for the player that is not saved on any phone. */
    private static void alert(ServerPlayer p, String title, String body) {
        CompoundTag n = new CompoundTag();
        n.putString("title", title);
        n.putString("body", body);
        Net.send(p, "notify", n);
    }

    static void handle(ServerPlayer p, String kind, CompoundTag in) {
        if (kind.equals("hangup")) { hangUp(p); return; }
        switch (kind) {
            case "open" -> {
                List<ItemStack> carried = phones(p);
                if (carried.isEmpty()) return;
                // if one of the phones is ringing, open that one
                Call c = CALLS.get(p.getUUID());
                ItemStack pick = carried.get(0);
                if (c != null) {
                    UUID inCall = p.getUUID().equals(c.caller) ? c.callerPhone : c.calleePhone;
                    for (ItemStack stack : carried)
                        if (inCall.equals(stack.get(BlockPhone.PHONE_ID.get()))) pick = stack;
                }
                open(p, pick);
                return;
            }
            case "answer" -> { answer(p); return; }
            case "frame" -> { frame(p, in.getByteArray("png")); return; }
        }
        UUID device = ACTIVE.get(p.getUUID());
        if (!carries(p, device)) return;
        MinecraftServer server = p.server;
        PhoneData d = PhoneData.get(server);
        UUID me = ACCOUNT.contains(kind) ? account(p, d, device) : device;
        CompoundTag u = d.user(me);
        String name = phoneName(d, me);
        if (NEEDS_WIFI.contains(kind) && !wifi(p, device)
                && !(kind.equals("install") && List.of("telus", "bell", "rogers").contains(in.getString("app")))) {
            alert(p, "No Wi-Fi", "Get near a working router");
            return;
        }
        if (kind.equals("unlock")) { unlock(p, device, u, in.getString("code")); return; }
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
                    u.putString("pass", hash(me, code));
                    u.putInt("passLen", code.length());
                    UNLOCKED.add(p.getUUID());
                }
            }
            case "dark" -> u.putBoolean("dark", in.getBoolean("on"));
            case "wallpaper" -> { u.putInt("wallpaper", Math.floorMod(in.getInt("index"), 6)); u.remove("wallpaperImage"); }
            case "wallpaperPhoto" -> { if (owns(u, "photos", in.getString("image"))) u.putString("wallpaperImage", in.getString("image")); }
            case "install" -> {
                String app = in.getString("app");
                if (List.of("snake", "2048", "tictactoe", "blink", "gram", "chess", "checkers", "connect4", "telus", "bell", "rogers", "shop").contains(app) && !u.getString("apps").contains(app))
                    u.putString("apps", u.getString("apps") + app + ",");
                // a paired phone also gets the social app, so friends can reach the shared account
                UUID owner = account(p, d, me);
                CompoundTag shared = d.user(owner);
                if (!owner.equals(me) && (app.equals("blink") || app.equals("gram")) && !shared.getString("apps").contains(app))
                    shared.putString("apps", shared.getString("apps") + app + ",");
            }
            case "uninstall" -> u.putString("apps", u.getString("apps").replace(in.getString("app") + ",", ""));
            case "wifi" -> payWifi(p, d, in.getBoolean("year"));
            case "pay" -> pay(p, u, in.getString("carrier"), in.getBoolean("data"));
            case "buy" -> { if (u.getString("apps").contains("shop")) buy(p, in.getInt("deal")); }
            case "wifiOn" -> u.putBoolean("wifiOff", !in.getBoolean("on"));
            case "join" -> {
                if (in.getString("key").startsWith("hot|")) {
                    for (UUID hot : hotspots(p, d, u)) {
                        if (!in.getString("key").equals("hot|" + hot)) continue;
                        String pass = d.user(hot).getString("hotspotPass");
                        if (!pass.equals(in.getString("pass"))) { alert(p, "Hotspot", "Wrong password"); return; }
                        CompoundTag known = u.getCompound("joined");
                        known.putString("hot|" + hot, pass);
                        u.put("joined", known);
                    }
                    d.setDirty();
                    sendState(p, false);
                    return;
                }
                CompoundTag r = routerByKey(d, in.getString("key"));
                if (r == null || !inRange(p, r)) return;
                if (!r.getString("pass").equals(in.getString("pass"))) { alert(p, "Wi-Fi", "Wrong password"); return; }
                remember(u, r, r.getString("pass"));
            }
            case "forget" -> u.getCompound("joined").remove(in.getString("key"));
            case "bt" -> u.putBoolean("btOff", !in.getBoolean("on"));
            case "pair" -> { if (seated(p, me)) pair(p, u, in.getUUID("phone"), in.getString("code")); }
            case "unpair" -> {
                // from the laptop itself, or from the phone it is paired with
                CompoundTag laptop = in.hasUUID("laptop") ? d.user(in.getUUID("laptop")) : u;
                if (laptop == u || laptop.getString("link").equals(me.toString())) {
                    laptop.remove("link");
                    laptop.remove("synced");
                }
            }
            case "hotspot" -> u.putBoolean("hotspot", in.getBoolean("on"));
            case "hotspotPass" -> {
                String pass = in.getString("text");
                if (pass.length() <= 16) u.putString("hotspotPass", pass);
            }
            case "wifiPass" -> {
                BlockPos pos = nearRouter(p);
                CompoundTag r = pos == null ? null : router(d, p, pos);
                if (r == null || !r.getString("owner").equals(p.getUUID().toString())) {
                    alert(p, "Wi-Fi", "Only the router's owner can do that");
                    return;
                }
                String pass = in.getString("text");
                if (pass.length() > 16) return;
                r.putString("pass", pass);
                remember(u, r, pass);
                alert(p, "Wi-Fi", pass.isEmpty() ? "Password removed" : "Password saved");
            }
            case "number" -> {
                String number = in.getString("number");
                if (!active(server, u) || !u.getString("number").isEmpty() || !number.matches("\\d{10}")) return;
                if (byNumber(d, number) != null) { alert(p, "Plan", "Number already taken"); return; }
                u.putString("number", number);
            }
            case "rename" -> {
                String wanted = in.getString("name").strip();
                if (wanted.isEmpty() || wanted.length() > 16) return;
                for (String key : d.users.getAllKeys())
                    if (!key.equals(me.toString()) && d.users.getCompound(key).getString("name").equalsIgnoreCase(wanted)) {
                        alert(p, "Settings", "Name already taken");
                        return;
                    }
                u.putString("name", wanted);
                for (ItemStack stack : phones(p))
                    if (me.equals(stack.get(BlockPhone.PHONE_ID.get())))
                        stack.set(DataComponents.CUSTOM_NAME, Component.literal(wanted + "'s Phone"));
            }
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
                if (!owns(d.user(device), "photos", in.getString("image"))) return;
                CompoundTag post = new CompoundTag();
                post.putString("id", UUID.randomUUID().toString());
                post.putUUID("author", me);
                post.putString("name", name);
                post.putString("image", in.getString("image"));
                post.putString("caption", cut(in.getString("caption")));
                post.put("likes", new CompoundTag());
                d.posts.add(0, post);
                while (d.posts.size() > 25) d.posts.remove(d.posts.size() - 1);
                for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                    if (o == p) continue;
                    for (ItemStack stack : phones(o)) {
                        UUID other = stack.get(BlockPhone.PHONE_ID.get());
                        if (other != null && d.user(other).getString("apps").contains("gram")) notify(server, other, "Blockgram", name + " posted a photo");
                    }
                }
            }
            case "like" -> {
                for (int i = 0; i < d.posts.size(); i++) {
                    CompoundTag post = d.posts.getCompound(i);
                    if (!post.getString("id").equals(in.getString("id"))) continue;
                    CompoundTag likes = post.getCompound("likes");
                    String key = me.toString();
                    if (likes.contains(key)) likes.remove(key);
                    else {
                        likes.putBoolean(key, true);
                        UUID author = post.getUUID("author");
                        if (!author.equals(me)) notify(server, author, "Blockgram", name + " liked your photo");
                    }
                }
            }
            case "snap" -> {
                if (!owns(d.user(device), "photos", in.getString("image"))) return;
                UUID to = in.getUUID("to");
                if (to.equals(me) || !d.user(to).getString("apps").contains("blink")) return;
                CompoundTag snap = new CompoundTag();
                snap.putString("image", in.getString("image"));
                snap.putString("from", name);
                snap.putUUID("fromId", me);
                snap.putString("caption", cut(in.getString("caption")));
                snap.putInt("filter", in.getInt("filter"));
                snap.putInt("seconds", Math.max(3, Math.min(10, in.getInt("seconds"))));
                ListTag inbox = PhoneData.list(d.user(to), "snaps");
                inbox.add(snap);
                while (inbox.size() > 10) inbox.remove(0);
                streak(d.pair(me, to), me);
                notify(server, to, "Blink", name + " sent you a snap");
                notify(server, me, "Blink", "Snap sent");
            }
            // Sends the picture one last time, then removes it: snaps can be viewed once.
            case "viewSnap" -> {
                ListTag inbox = PhoneData.list(u, "snaps");
                for (int i = 0; i < inbox.size(); i++) {
                    CompoundTag snap = inbox.getCompound(i);
                    if (!snap.getString("image").equals(in.getString("image"))) continue;
                    sendImage(p, d, u, in.getString("image"));
                    UUID from = snap.getUUID("fromId");
                    inbox.remove(i);
                    notify(server, from, "Blink", name + " opened your snap");
                    break;
                }
            }
            case "story" -> {
                if (!owns(d.user(device), "photos", in.getString("image"))) return;
                CompoundTag story = new CompoundTag();
                story.putString("id", UUID.randomUUID().toString());
                story.putUUID("author", me);
                story.putString("name", name);
                story.putString("image", in.getString("image"));
                story.putString("caption", cut(in.getString("caption")));
                story.putInt("filter", in.getInt("filter"));
                story.putInt("seconds", Math.max(3, Math.min(10, in.getInt("seconds"))));
                story.putLong("time", System.currentTimeMillis());
                story.put("viewers", new CompoundTag());
                d.stories.add(0, story);
                while (d.stories.size() > 20) d.stories.remove(d.stories.size() - 1);
                notify(server, me, "Blink", "Added to your story");
            }
            case "viewStory" -> {
                for (int i = 0; i < d.stories.size(); i++) {
                    CompoundTag story = d.stories.getCompound(i);
                    if (!story.getString("id").equals(in.getString("id")) || story.getUUID("author").equals(me)) continue;
                    story.getCompound("viewers").putBoolean(me.toString(), true);
                }
            }
            case "chat" -> {
                UUID to = in.getUUID("to");
                String text = cut(in.getString("text")).strip();
                if (text.isEmpty() || to.equals(me) || !d.user(to).getString("apps").contains("blink")) return;
                CompoundTag msg = new CompoundTag();
                msg.putString("from", name);
                msg.putUUID("fromId", me);
                msg.putString("text", text);
                ListTag msgs = PhoneData.list(d.pair(me, to), "msgs");
                msgs.add(msg);
                while (msgs.size() > 12) msgs.remove(0);
                CompoundTag unread = d.user(to).getCompound("unread");
                unread.putInt(me.toString(), unread.getInt(me.toString()) + 1);
                d.user(to).put("unread", unread);
                notify(server, to, "Blink", name + ": " + text);
            }
            case "newChat" -> newChat(p, d, u, me, in);
            case "message" -> message(p, d, u, me, in);
            case "invite" -> {
                UUID to = in.getUUID("to");
                String game = in.getString("game");
                if (to.equals(me) || !List.of("chess", "checkers", "connect4", "tictactoe").contains(game)
                        || !d.users.contains(to.toString())) return;
                for (Match m : MATCHES.values())
                    if (m.game.equals(game) && ((m.a.equals(me) && m.b.equals(to)) || (m.a.equals(to) && m.b.equals(me)))) return;
                Match m = new Match();
                m.game = game; m.a = me; m.b = to; m.board = new Board(game);
                MATCHES.put(UUID.randomUUID().toString(), m);
                notify(server, to, "Games", name + " invited you to " + game);
            }
            case "accept", "move", "resign" -> {
                Match m = MATCHES.get(in.getString("match"));
                if (m == null || (!m.a.equals(me) && !m.b.equals(me))) return;
                UUID other = m.a.equals(me) ? m.b : m.a;
                if (kind.equals("resign")) {
                    MATCHES.remove(in.getString("match"));
                    notify(server, other, "Games", name + " left the game");
                } else if (kind.equals("accept")) {
                    if (!m.b.equals(me)) return;
                    m.accepted = true;
                    notify(server, other, "Games", name + " accepted your invite");
                } else {
                    int move = in.getInt("move");
                    if (!m.accepted || m.board.turn != (m.a.equals(me) ? 0 : 1) || m.board.winner() >= 0
                            || !m.board.moves().contains(move)) return;
                    m.board.apply(move);
                    notify(server, other, "Games", name + " moved in " + m.game);
                }
            }
            case "openChat" -> u.getCompound("unread").remove(in.getUUID("to").toString());
            case "call" -> {
                if (!active(server, u) || u.getString("number").isEmpty()) {
                    alert(p, "Phone", "Get a plan and number first");
                    return;
                }
                UUID to = byNumber(d, in.getString("number"));
                if (to == null || !active(server, d.user(to))) alert(p, "Phone", "Number not in service");
                else if (holder(server, to) == null || !wifi(holder(server, to), to)) alert(p, "Phone", "They have no Wi-Fi");
                else call(p, me, to, in.getBoolean("video"));
            }
            default -> { return; }
        }
        d.setDirty();
        sendState(p, false);
    }

    private static void extras(PhoneData d, UUID me, UUID acct, CompoundTag s) {
        ListTag people = new ListTag();
        for (String key : d.users.getAllKeys()) {
            CompoundTag o = d.users.getCompound(key);
            if (key.equals(acct.toString()) || o.getString("name").isEmpty()) continue;
            CompoundTag t = new CompoundTag();
            t.putUUID("id", UUID.fromString(key));
            t.putString("name", o.getString("name"));
            t.putString("number", o.getString("number"));
            people.add(t);
        }
        s.put("people", people);
        ListTag chats = new ListTag();
        for (int i = 0; i < d.chats.size(); i++) {
            CompoundTag chat = d.chats.getCompound(i);
            CompoundTag members = chat.getCompound("members");
            if (!members.contains(acct.toString())) continue;
            CompoundTag t = new CompoundTag();
            List<String> names = new ArrayList<>();
            for (String key : members.getAllKeys()) {
                if (key.equals(acct.toString())) continue;
                names.add(d.users.getCompound(key).getString("name"));
                if (members.size() == 2) t.putString("number", d.users.getCompound(key).getString("number"));
            }
            t.putString("id", chat.getString("id"));
            t.putString("title", String.join(", ", names));
            t.putBoolean("group", members.size() > 2);
            ListTag msgs = PhoneData.list(chat, "msgs").copy();
            for (int k = 0; k < msgs.size(); k++)
                msgs.getCompound(k).putBoolean("mine", msgs.getCompound(k).getUUID("fromId").equals(acct));
            t.put("msgs", msgs);
            chats.add(t);
        }
        s.put("chats", chats);
        ListTag matches = new ListTag();
        MATCHES.forEach((id, m) -> {
            if (!m.a.equals(me) && !m.b.equals(me)) return;
            CompoundTag t = new CompoundTag();
            t.putString("match", id);
            t.putString("game", m.game);
            t.putString("board", m.board.save());
            t.putInt("side", m.a.equals(me) ? 0 : 1);
            t.putBoolean("accepted", m.accepted);
            t.putString("name", d.user(m.a.equals(me) ? m.b : m.a).getString("name"));
            matches.add(t);
        });
        s.put("matches", matches);
    }

    private static boolean service(ServerPlayer p, CompoundTag u) {
        if (active(p.server, u) && !u.getString("number").isEmpty()) return true;
        alert(p, "Messages", "Get a plan and number first");
        return false;
    }

    private static void newChat(ServerPlayer p, PhoneData d, CompoundTag u, UUID me, CompoundTag in) {
        if (!service(p, u)) return;
        CompoundTag members = new CompoundTag();
        members.putBoolean(me.toString(), true);
        for (String key : in.getCompound("members").getAllKeys())
            if (members.size() < 8 && d.users.contains(key) && !d.users.getCompound(key).getString("number").isEmpty())
                members.putBoolean(key, true);
        if (members.size() < 2) return;
        String id = null;
        for (int i = 0; i < d.chats.size(); i++)
            if (d.chats.getCompound(i).getCompound("members").getAllKeys().equals(members.getAllKeys()))
                id = d.chats.getCompound(i).getString("id");
        if (id == null) {
            if (d.chats.size() >= 200) d.chats.remove(0);
            CompoundTag chat = new CompoundTag();
            id = UUID.randomUUID().toString();
            chat.putString("id", id);
            chat.put("members", members);
            d.chats.add(chat);
        }
        CompoundTag t = new CompoundTag();
        t.putString("chat", id);
        Net.send(p, "openChat", t);
    }

    private static void message(ServerPlayer p, PhoneData d, CompoundTag u, UUID me, CompoundTag in) {
        String text = in.getString("text").strip();
        if (text.isEmpty() || !service(p, u)) return;
        for (int i = 0; i < d.chats.size(); i++) {
            CompoundTag chat = d.chats.getCompound(i);
            CompoundTag members = chat.getCompound("members");
            if (!chat.getString("id").equals(in.getString("chat")) || !members.contains(me.toString())) continue;
            CompoundTag msg = new CompoundTag();
            msg.putUUID("fromId", me);
            msg.putString("from", u.getString("name"));
            msg.putString("text", text.length() > 80 ? text.substring(0, 80) : text);
            ListTag msgs = PhoneData.list(chat, "msgs");
            msgs.add(msg);
            while (msgs.size() > 30) msgs.remove(0);
            for (String key : members.getAllKeys())
                if (!key.equals(me.toString())) notify(p.server, UUID.fromString(key), u.getString("name"), cut(text));
        }
    }

    private static ListTag friends(MinecraftServer server, PhoneData d, UUID me) {
        ListTag out = new ListTag();
        CompoundTag unread = d.user(me).getCompound("unread");
        for (String key : d.users.getAllKeys()) {
            String name = d.users.getCompound(key).getString("name");
            if (key.equals(me.toString()) || name.isEmpty() || !d.users.getCompound(key).getString("apps").contains("blink")) continue;
            UUID id = UUID.fromString(key);
            CompoundTag pair = d.pair(me, id);
            CompoundTag f = new CompoundTag();
            f.putUUID("id", id);
            f.putString("name", name);
            f.putBoolean("online", holder(server, id) != null);
            f.putInt("unread", unread.getInt(key));
            f.putInt("streak", pair.getLong("streakDay") >= today() - 1 ? pair.getInt("streak") : 0);
            ListTag msgs = PhoneData.list(pair, "msgs").copy();
            for (int i = 0; i < msgs.size(); i++) {
                CompoundTag m = msgs.getCompound(i);
                m.putBoolean("mine", m.hasUUID("fromId") && m.getUUID("fromId").equals(me));
            }
            f.put("msgs", msgs);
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

    private static void unlock(ServerPlayer p, UUID me, CompoundTag u, String code) {
        long now = System.currentTimeMillis();
        // wrong tries count against the phone, so passing it around does not reset them
        if (now < WAIT.getOrDefault(me, 0L)) { alert(p, "Passcode", "Wait 30 seconds"); return; }
        if (hash(me, code).equals(u.getString("pass"))) {
            UNLOCKED.add(p.getUUID());
            FAILS.remove(me);
        } else if (FAILS.merge(me, 1, Integer::sum) >= 5) {
            WAIT.put(me, now + 30_000);
            FAILS.remove(me);
        }
        sendState(p, false);
    }

    private static void call(ServerPlayer p, UUID me, UUID target, boolean video) {
        ServerPlayer to = holder(p.server, target);
        if (to == null || to == p) { alert(p, "Phone", "Unavailable"); return; }
        if (CALLS.containsKey(p.getUUID()) || CALLS.containsKey(to.getUUID())) { alert(p, "Phone", "Line busy"); return; }
        PhoneData d = PhoneData.get(p.server);
        Call c = new Call();
        c.caller = p.getUUID();
        c.callee = to.getUUID();
        c.callerPhone = me;
        c.calleePhone = target;
        c.video = video;
        CALLS.put(c.caller, c);
        CALLS.put(c.callee, c);
        callState(p, "calling", phoneName(d, target), video);
        callState(to, "ringing", phoneName(d, me), video);
        notify(p.server, target, video ? "FaceCall" : "Phone", phoneName(d, me) + " is calling");
    }

    private static void answer(ServerPlayer p) {
        Call c = CALLS.get(p.getUUID());
        if (c == null || c.active || !c.callee.equals(p.getUUID()) || !carries(p, c.calleePhone)) return;
        ServerPlayer caller = p.server.getPlayerList().getPlayer(c.caller);
        if (caller == null) { hangUp(p); return; }
        c.active = true;
        boolean audio = ModList.get().isLoaded("voicechat") && Voice.join(caller, p);
        if (!audio) {
            alert(p, "Phone", "No voice: check Simple Voice Chat");
            alert(caller, "Phone", "No voice: check Simple Voice Chat");
        }
        PhoneData d = PhoneData.get(p.server);
        callState(p, "active", phoneName(d, c.callerPhone), c.video);
        callState(caller, "active", phoneName(d, c.calleePhone), c.video);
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
        if (c == null || !c.active || !c.video || png.length < 4 || png.length > 12_000 || png[0] != (byte) 0xFF || png[1] != (byte) 0xD8) return;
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

    private static String hash(UUID phone, String code) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest((phone + code).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
