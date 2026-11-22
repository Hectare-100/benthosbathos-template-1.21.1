package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.AbyssalBlessingClientEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record SyncLandAirPayload(int landAir, boolean hasBlessing) implements CustomPacketPayload {
    public static final Type<SyncLandAirPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "sync_land_air"));

    public static final StreamCodec<ByteBuf, SyncLandAirPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            SyncLandAirPayload::landAir,
            ByteBufCodecs.BOOL,
            SyncLandAirPayload::hasBlessing,
            SyncLandAirPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(SyncLandAirPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            AbyssalBlessingClientEvents.updateClientLandAir(payload.landAir, payload.hasBlessing);
        });
    }
}