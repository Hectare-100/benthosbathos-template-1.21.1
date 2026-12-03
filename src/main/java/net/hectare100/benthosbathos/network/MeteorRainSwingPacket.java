package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.event.MeteorRainHandler;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record MeteorRainSwingPacket() implements CustomPacketPayload {
    public static final Type<MeteorRainSwingPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "meteor_rain_swing"));

    public static final StreamCodec<ByteBuf, MeteorRainSwingPacket> STREAM_CODEC =
            StreamCodec.unit(new MeteorRainSwingPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MeteorRainSwingPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                MeteorRainHandler.onEmptySwing(serverPlayer);
            }
        });
    }
}