package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.TrueTurtleMasterEffect;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ToggleTrueTurtleMasterPayload(boolean activate) implements CustomPacketPayload {
    public static final Type<ToggleTrueTurtleMasterPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "toggle_true_turtle_master"));

    public static final StreamCodec<ByteBuf, ToggleTrueTurtleMasterPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            ToggleTrueTurtleMasterPayload::activate,
            ToggleTrueTurtleMasterPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(ToggleTrueTurtleMasterPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }

            if (payload.activate) {
                if (player.hasEffect(ModEffects.TRUE_TURTLE_MASTER) && player.isShiftKeyDown()) {
                    if (!TrueTurtleMasterEffect.isStanceActive(player)) {
                        TrueTurtleMasterEffect.setStanceActive(player, true);

                        ServerLevel level = player.serverLevel();
                        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.9f, 0.75f);
                        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 0.7f, 1.35f);
                        level.sendParticles(ParticleTypes.NAUTILUS,
                                player.getX(), player.getY() + 1.0, player.getZ(),
                                18, 0.5, 0.6, 0.5, 0.08);
                    }
                }
            } else {
                TrueTurtleMasterEffect.setStanceActive(player, false);
            }
        });
    }
}