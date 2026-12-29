package com.chessmod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server tells the client "you are in a game" so it can lock first person. */
public record LockPayload(boolean locked) implements CustomPacketPayload {
    public static final Type<LockPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("chessmod", "lock"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LockPayload> CODEC =
            CustomPacketPayload.codec(LockPayload::write, LockPayload::new);

    private LockPayload(RegistryFriendlyByteBuf buf) {
        this(buf.readBoolean());
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(locked);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
