package net.hectare100.benthosbathos.network;

import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class MagicBurningSync {

    private static final Set<Integer> CLIENT_BURNING_IDS = ConcurrentHashMap.newKeySet();

    private MagicBurningSync() {
    }

    public static boolean isClientBurning(int entityId) {
        return CLIENT_BURNING_IDS.contains(entityId);
    }

    public record Payload(int entityId, boolean active) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_burning_sync")
        );
        public static final StreamCodec<ByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Payload::entityId,
                ByteBufCodecs.BOOL, Payload::active,
                Payload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleClient(Payload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.active()) {
                CLIENT_BURNING_IDS.add(payload.entityId());
            } else {
                CLIENT_BURNING_IDS.remove(payload.entityId());
            }
        });
    }

    private static void syncToTracking(LivingEntity entity, boolean active) {
        if (!entity.level().isClientSide) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new Payload(entity.getId(), active));
        }
    }

    @EventBusSubscriber(modid = BenthosBathos.MODID)
    public static class ModBusEvents {
        @SubscribeEvent
        public static void registerPayloads(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToClient(
                    Payload.TYPE,
                    Payload.STREAM_CODEC,
                    MagicBurningSync::handleClient
            );
        }
    }

    @EventBusSubscriber(modid = BenthosBathos.MODID)
    public static class GameBusEvents {
        @SubscribeEvent
        public static void onEffectAdded(MobEffectEvent.Added event) {
            MobEffectInstance instance = event.getEffectInstance();
            if (instance != null && instance.getEffect().is(ModEffects.MAGIC_BURNING.getKey())) {
                syncToTracking(event.getEntity(), true);
            }
        }

        @SubscribeEvent
        public static void onEffectExpired(MobEffectEvent.Expired event) {
            MobEffectInstance instance = event.getEffectInstance();
            if (instance != null && instance.getEffect().is(ModEffects.MAGIC_BURNING.getKey())) {
                syncToTracking(event.getEntity(), false);
            }
        }

        @SubscribeEvent
        public static void onEffectRemove(MobEffectEvent.Remove event) {
            if (event.getEffect().is(ModEffects.MAGIC_BURNING.getKey())) {
                syncToTracking(event.getEntity(), false);
            }
        }

        @SubscribeEvent
        public static void onStartTracking(PlayerEvent.StartTracking event) {
            if (event.getTarget() instanceof LivingEntity living
                    && event.getEntity() instanceof ServerPlayer player
                    && living.hasEffect(ModEffects.MAGIC_BURNING)) {
                PacketDistributor.sendToPlayer(player, new Payload(living.getId(), true));
            }
        }

        @SubscribeEvent
        public static void onStopTracking(PlayerEvent.StopTracking event) {
            if (event.getEntity().level().isClientSide) {
                CLIENT_BURNING_IDS.remove(event.getTarget().getId());
            }
        }
    }

    @EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
    public static class ClientBusEvents {
        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            CLIENT_BURNING_IDS.clear();
        }
    }
}