package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SeamlessTransitionPreparePayload(boolean isAscending) implements CustomPacketPayload {
    public static final Type<SeamlessTransitionPreparePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "seamless_transition_prepare")
    );

    public static final StreamCodec<ByteBuf, SeamlessTransitionPreparePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            SeamlessTransitionPreparePayload::isAscending,
            SeamlessTransitionPreparePayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}