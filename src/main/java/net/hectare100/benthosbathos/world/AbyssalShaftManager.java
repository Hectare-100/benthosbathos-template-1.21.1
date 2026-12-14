package net.hectare100.benthosbathos.world;

import net.hectare100.benthosbathos.entity.GateRitualEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class AbyssalShaftManager {
    public static final int SHAFT_OFFSET_X    = 512;
    public static final int SHAFT_OFFSET_Z    = 512;
    public static final int SHAFT_MIN_Y       = 244;
    public static final int SHAFT_MAX_Y       = 317;
    public static final int SHAFT_ENTRY_Y     = 312;
    public static final int LOOP_HEIGHT       = 48;
    public static final double LOOP_BOTTOM_Y  = 258.0;

    public static BlockPos getShaftCenter(BlockPos portalCenter) {
        return new BlockPos(
                portalCenter.getX() + SHAFT_OFFSET_X,
                SHAFT_ENTRY_Y,
                portalCenter.getZ() + SHAFT_OFFSET_Z
        );
    }

    public static BlockState getShaftWallBlock(BlockPos portalCenter, int relX, int worldY, int relZ) {
        int periodicY = Math.floorMod(worldY - SHAFT_MIN_Y, LOOP_HEIGHT);
        long seed = portalCenter.asLong()
                ^ (relX * 341873128712L)
                ^ (periodicY * 132897987541L)
                ^ (relZ * 42317861L);
        int roll = (int) Math.floorMod(seed >>> 16, 100);

        if (roll < 42) {
            return Blocks.BLACK_CONCRETE.defaultBlockState();
        } else if (roll < 74) {
            return Blocks.OBSIDIAN.defaultBlockState();
        } else if (roll < 92) {
            return Blocks.CRYING_OBSIDIAN.defaultBlockState();
        } else {
            return Blocks.PURPLE_CONCRETE.defaultBlockState();
        }
    }

    /**
     * 地上のポータル開口部と完全一致するブロック格子形状で仮想縦穴を構築する
     */
    public static void buildShaft(ServerLevel level, BlockPos portalCenter) {
        BlockPos shaftCenter = getShaftCenter(portalCenter);
        ChunkPos centerChunk = new ChunkPos(shaftCenter);
        level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT, centerChunk, 2, shaftCenter.getX());

        int maxR = (int) Math.ceil(GateRitualEntity.PORTAL_MAX_RADIUS) + 3;

        for (int dx = -maxR; dx <= maxR; dx++) {
            for (int dz = -maxR; dz <= maxR; dz++) {
                boolean isHoleInterior = GateRitualEntity.isInsidePortalVoxel(portalCenter, dx, dz);
                boolean isAdjacentToHole = !isHoleInterior && (
                        GateRitualEntity.isInsidePortalVoxel(portalCenter, dx - 1, dz) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx + 1, dz) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx, dz - 1) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx, dz + 1) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx - 1, dz - 1) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx + 1, dz - 1) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx - 1, dz + 1) ||
                                GateRitualEntity.isInsidePortalVoxel(portalCenter, dx + 1, dz + 1)
                );

                if (!isHoleInterior && !isAdjacentToHole) {
                    continue;
                }

                BlockPos ceilingPos = new BlockPos(shaftCenter.getX() + dx, SHAFT_MAX_Y, shaftCenter.getZ() + dz);
                level.setBlock(ceilingPos, Blocks.BLACK_CONCRETE.defaultBlockState(), Block.UPDATE_CLIENTS);

                for (int y = SHAFT_MIN_Y; y < SHAFT_MAX_Y; y++) {
                    BlockPos targetPos = new BlockPos(shaftCenter.getX() + dx, y, shaftCenter.getZ() + dz);
                    if (isHoleInterior && y > SHAFT_MIN_Y + 2) {
                        if (!level.getBlockState(targetPos).isAir()) {
                            level.setBlock(targetPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                    } else {
                        BlockState wallState = getShaftWallBlock(portalCenter, dx, y, dz);
                        level.setBlock(targetPos, wallState, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    public static void cleanupShaft(ServerLevel level, BlockPos portalCenter) {
        BlockPos shaftCenter = getShaftCenter(portalCenter);
        int maxR = (int) Math.ceil(GateRitualEntity.PORTAL_MAX_RADIUS) + 3;
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int dx = -maxR; dx <= maxR; dx++) {
            for (int dz = -maxR; dz <= maxR; dz++) {
                for (int y = SHAFT_MIN_Y; y <= SHAFT_MAX_Y; y++) {
                    BlockPos targetPos = new BlockPos(shaftCenter.getX() + dx, y, shaftCenter.getZ() + dz);
                    if (!level.getBlockState(targetPos).isAir()) {
                        level.setBlock(targetPos, air, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}