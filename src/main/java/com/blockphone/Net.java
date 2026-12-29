package com.blockphone;

import com.blockphone.client.ClientPhone;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class Net {
    /** Client to server. */
    public record Action(String kind, CompoundTag data) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BlockPhone.ID, "action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Action::kind, ByteBufCodecs.COMPOUND_TAG, Action::data, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    /** Server to client. */
    public record Update(String kind, CompoundTag data) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BlockPhone.ID, "update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Update::kind, ByteBufCodecs.COMPOUND_TAG, Update::data, Update::new);
        @Override public Type<Update> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToServer(Action.TYPE, Action.CODEC, (msg, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p) PhoneServer.handle(p, msg.kind(), msg.data());
        }));
        r.playToClient(Update.TYPE, Update.CODEC,
                (msg, ctx) -> ctx.enqueueWork(() -> ClientPhone.handle(msg.kind(), msg.data())));
    }

    static void send(ServerPlayer p, String kind, CompoundTag data) {
        PacketDistributor.sendToPlayer(p, new Update(kind, data));
    }
}
