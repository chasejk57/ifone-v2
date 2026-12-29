package com.blockphone;

import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Only touched when Simple Voice Chat is installed. A call is a private voice group. */
final class Voice {
    static VoicechatServerApi api;
    private static final Map<UUID, Group> PREVIOUS = new HashMap<>();

    static boolean join(ServerPlayer a, ServerPlayer b) {
        if (api == null) return false;
        VoicechatConnection ca = api.getConnectionOf(a.getUUID());
        VoicechatConnection cb = api.getConnectionOf(b.getUUID());
        if (ca == null || cb == null) return false;
        Group call = api.groupBuilder()
                .setName("Phone call")
                .setPassword(UUID.randomUUID().toString().substring(0, 16))
                .setType(Group.Type.ISOLATED)
                .setPersistent(false)
                .build();
        PREVIOUS.put(a.getUUID(), ca.getGroup());
        PREVIOUS.put(b.getUUID(), cb.getGroup());
        ca.setGroup(call);
        cb.setGroup(call);
        return true;
    }

    static void leave(ServerPlayer p) {
        Group old = PREVIOUS.remove(p.getUUID());
        if (api == null) return;
        VoicechatConnection c = api.getConnectionOf(p.getUUID());
        if (c != null) c.setGroup(old);
    }
}
