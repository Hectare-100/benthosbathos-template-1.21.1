package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.List;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class AbyssalFallEvents {

    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        List<AbyssalFallAnchorEntity> trackers = player.serverLevel().getEntitiesOfClass(
                AbyssalFallAnchorEntity.class,
                player.getBoundingBox().inflate(16.0),
                a -> a.getTrackedPlayerId() == player.getId()
        );
        if (!trackers.isEmpty()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 隔離空域の縦穴（Y >= 240）で切断して再ログインした場合は地上へ安全復帰
        if (player.getY() >= 240.0) {
            BlockPos pos = player.blockPosition();
            int safeY = player.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
            player.fallDistance = 0.0F;
            player.teleportTo(pos.getX() + 0.5, Math.max(safeY + 1, 65), pos.getZ() + 0.5);
        }
    }
}