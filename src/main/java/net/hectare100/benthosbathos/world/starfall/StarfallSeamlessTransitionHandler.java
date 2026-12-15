package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.network.SeamlessTransitionPreparePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class StarfallSeamlessTransitionHandler {

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.level().isClientSide) return;

        ResourceKey<Level> currentDim = player.level().dimension();
        double y = player.getY();

        preloadAdjacentLayerIfNearBoundary(player, currentDim, y);

        StarfallDimensions.TransitionTarget target = StarfallDimensions.checkTransition(currentDim, y);
        if (target == null) return;

        ServerLevel targetLevel = player.server.getLevel(target.targetDim());
        if (targetLevel == null) return;

        PacketDistributor.sendToPlayer(player, new SeamlessTransitionPreparePayload(target.isAscending()));

        Vec3 currentPos = player.position();
        Vec3 currentVel = player.getDeltaMovement();
        Vec3 destPos = new Vec3(currentPos.x, target.targetY(), currentPos.z);

        DimensionTransition transition = new DimensionTransition(
                targetLevel,
                destPos,
                currentVel,
                player.getYRot(),
                player.getXRot(),
                false,
                DimensionTransition.DO_NOTHING
        );

        player.changeDimension(transition);
    }

    private static void preloadAdjacentLayerIfNearBoundary(ServerPlayer player, ResourceKey<Level> currentDim, double y) {
        ResourceKey<Level> adjacentDim = null;
        if (currentDim.equals(StarfallDimensions.STARFALL_0) && y >= StarfallDimensions.TRIGGER_0_TO_P1_Y - 24.0) {
            adjacentDim = StarfallDimensions.STARFALL_P1;
        } else if (currentDim.equals(StarfallDimensions.STARFALL_P1) && y <= StarfallDimensions.TRIGGER_P1_TO_0_Y + 24.0) {
            adjacentDim = StarfallDimensions.STARFALL_0;
        }

        if (adjacentDim != null) {
            ServerLevel adjLevel = player.server.getLevel(adjacentDim);
            if (adjLevel != null) {
                ChunkPos center = new ChunkPos(player.blockPosition());
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        adjLevel.getChunkSource().addRegionTicket(
                                TicketType.PORTAL,
                                new ChunkPos(center.x + dx, center.z + dz),
                                2,
                                BlockPos.containing(player.getX(), 0, player.getZ())
                        );
                    }
                }
            }
        }
    }
}