package com.blockphone;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Everything saved with the world. */
public class PhoneData extends SavedData {
    CompoundTag users = new CompoundTag();   // uuid -> settings, apps, photos, snaps
    CompoundTag images = new CompoundTag();  // id -> png bytes
    ListTag posts = new ListTag();           // newest first
    CompoundTag pairs = new CompoundTag();   // "uuidA|uuidB" -> chat and streak
    ListTag stories = new ListTag();         // last 24 real hours
    ListTag chats = new ListTag();           // Messages app
    ListTag routers = new ListTag();         // Wi-Fi plans

    static PhoneData get(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(PhoneData::new, PhoneData::load), BlockPhone.ID);
    }

    private static PhoneData load(CompoundTag tag, HolderLookup.Provider lookup) {
        PhoneData d = new PhoneData();
        d.users = tag.getCompound("users");
        d.images = tag.getCompound("images");
        d.posts = tag.getList("posts", Tag.TAG_COMPOUND);
        d.pairs = tag.getCompound("pairs");
        d.stories = tag.getList("stories", Tag.TAG_COMPOUND);
        d.chats = tag.getList("chats", Tag.TAG_COMPOUND);
        d.routers = tag.getList("routers", Tag.TAG_COMPOUND);
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        prune();
        tag.put("users", users);
        tag.put("images", images);
        tag.put("posts", posts);
        tag.put("pairs", pairs);
        tag.put("stories", stories);
        tag.put("chats", chats);
        tag.put("routers", routers);
        return tag;
    }

    CompoundTag user(UUID id) {
        String key = id.toString();
        if (!users.contains(key)) users.put(key, new CompoundTag());
        return users.getCompound(key);
    }

    CompoundTag pair(UUID a, UUID b) {
        String x = a.toString(), y = b.toString();
        String key = x.compareTo(y) < 0 ? x + "|" + y : y + "|" + x;
        if (!pairs.contains(key)) pairs.put(key, new CompoundTag());
        return pairs.getCompound(key);
    }

    void expireStories() {
        long cutoff = System.currentTimeMillis() - 86_400_000L;
        for (int i = stories.size() - 1; i >= 0; i--)
            if (stories.getCompound(i).getLong("time") < cutoff) stories.remove(i);
    }

    static ListTag list(CompoundTag owner, String name) {
        if (!owner.contains(name)) owner.put(name, new ListTag());
        return owner.getList(name, Tag.TAG_COMPOUND);
    }

    /** Drop pictures that nothing points to any more. */
    private void prune() {
        expireStories();
        Set<String> used = new HashSet<>();
        for (int i = 0; i < stories.size(); i++) used.add(stories.getCompound(i).getString("image"));
        for (int i = 0; i < posts.size(); i++) used.add(posts.getCompound(i).getString("image"));
        for (String key : users.getAllKeys()) {
            CompoundTag u = users.getCompound(key);
            used.add(u.getString("wallpaperImage"));
            for (String name : new String[]{"photos", "snaps"}) {
                ListTag l = u.getList(name, Tag.TAG_COMPOUND);
                for (int i = 0; i < l.size(); i++) used.add(l.getCompound(i).getString("image"));
            }
        }
        for (String id : Set.copyOf(images.getAllKeys())) if (!used.contains(id)) images.remove(id);
    }
}
