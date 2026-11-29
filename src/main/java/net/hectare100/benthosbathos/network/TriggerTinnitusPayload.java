package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.TinnitusClientHandler;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record TriggerTinnitusPayload(int durationTicks, float intensity) implements CustomPacketPayload {
    public static final Type<TriggerTinnitusPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "trigger_tinnitus"));

    public static final StreamCodec<ByteBuf, TriggerTinnitusPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            TriggerTinnitusPayload::durationTicks,
            ByteBufCodecs.FLOAT,
            TriggerTinnitusPayload::intensity,
            TriggerTinnitusPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(TriggerTinnitusPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            TinnitusClientHandler.trigger(payload.durationTicks(), payload.intensity());
        });
    }
}