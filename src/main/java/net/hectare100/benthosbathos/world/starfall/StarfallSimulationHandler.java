package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public final class StarfallSimulationHandler {

    /** Y軸方向のエンティティシミュレーション半径（8セクション = 128ブロック） */
    private static final double VERTICAL_SIM_RADIUS_BLOCKS = 128.0;

    private StarfallSimulationHandler() {
    }

    @SubscribeEvent
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (entity instanceof Player || !(entity.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!StarfallDimensions.isStarfall(serverLevel)) {
            return;
        }

        double entityY = entity.getY();
        for (ServerPlayer player : serverLevel.players()) {
            if (Math.abs(entityY - player.getY()) <= VERTICAL_SIM_RADIUS_BLOCKS) {
                return;
            }
        }

        // 周囲のどのプレイヤーからも上下128ブロック以上離れていればティック処理を休止
        event.setCanceled(true);
    }
}