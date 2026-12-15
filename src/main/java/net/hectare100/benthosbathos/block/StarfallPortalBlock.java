package net.hectare100.benthosbathos.block;

import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

public class StarfallPortalBlock extends Block implements EntityBlock {
    public static final ResourceKey<Level> STARFALL_DIM = StarfallDimensions.STARFALL_0;

    public static final VoxelShape HORIZONTAL_PORTAL_SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 15.0, 16.0);

    public StarfallPortalBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .noCollission()
                .strength(-1.0F, 3600000.0F)
                .sound(SoundType.AMETHYST)
                .lightLevel(state -> 12)
                .noLootTable());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return HORIZONTAL_PORTAL_SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StarfallPortalBlockEntity(pos, state);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!(level instanceof ServerLevel currentLevel)) return;
        if (StarfallDimensions.isStarfallDimension(currentLevel.dimension())) return;
        if (!(entity instanceof ServerPlayer player)) return;
        if (player.getPortalCooldown() > 0) return;
        if (player.getPersistentData().getBoolean("BenthosAbyssFalling")) return;

        // 窓面（MOUTH_Y = 0.90）を通過した瞬間に開始
        if (player.getY() > pos.getY() + 0.88) return;

        beginInPlaceAbyssFall(currentLevel, pos, player);
    }

    public static void beginInPlaceAbyssFall(ServerLevel level, BlockPos entryPos, ServerPlayer player) {
        // 連結しているポータル全体の境界（minX, minZ, maxX, maxZ）を算出
        int y = entryPos.getY();
        int minX = entryPos.getX();
        int minZ = entryPos.getZ();
        int maxX = entryPos.getX();
        int maxZ = entryPos.getZ();

        Set<Long> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(entryPos);
        visited.add(entryPos.asLong());

        while (!queue.isEmpty()) {
            BlockPos curr = queue.poll();
            if (curr.getX() < minX) minX = curr.getX();
            if (curr.getZ() < minZ) minZ = curr.getZ();
            if (curr.getX() > maxX) maxX = curr.getX();
            if (curr.getZ() > maxZ) maxZ = curr.getZ();

            for (BlockPos next : new BlockPos[]{curr.north(), curr.south(), curr.west(), curr.east()}) {
                if (Math.abs(next.getX() - entryPos.getX()) > 16 || Math.abs(next.getZ() - entryPos.getZ()) > 16) {
                    continue;
                }
                if (!visited.contains(next.asLong()) && level.getBlockState(next).is(ModBlocks.STARFALL_PORTAL.get())) {
                    visited.add(next.asLong());
                    queue.add(next);
                }
            }
        }

        player.setPortalCooldown();
        player.getPersistentData().putBoolean("BenthosAbyssFalling", true);
        player.fallDistance = 0.0F;

        // 他プレイヤーから見えなくし、重力を切ってその場に浮遊拘束する
        player.setInvisible(true);
        player.setNoGravity(true);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;

        AbyssalFallAnchorEntity anchor = new AbyssalFallAnchorEntity(ModEntities.ABYSSAL_FALL_ANCHOR.get(), level);
        anchor.setPos(player.getX(), y + 0.25, player.getZ());
        anchor.setTrackedPlayerId(player.getId());
        anchor.setPortalBounds(minX, y, minZ, maxX, maxZ);
        level.addFreshEntity(anchor);

        level.playSound(null, entryPos, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.85F, 0.52F);
    }

    public static BlockPos buildArrivalSanctuary(ServerLevel targetLevel, BlockPos roughPos) {
        BlockPos center = new BlockPos(roughPos.getX(), 64, roughPos.getZ());

        for (BlockPos check : BlockPos.betweenClosed(center.offset(-16, -6, -16), center.offset(16, 6, 16))) {
            if (targetLevel.getBlockState(check).is(ModBlocks.SEETHING_OBSIDIAN.get())) {
                return check.above();
            }
        }

        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cryingObsidian = Blocks.CRYING_OBSIDIAN.defaultBlockState();
        BlockState abyssalStone = ModBlocks.ABYSSAL_STONE.get().defaultBlockState();
        BlockState seethingObsidian = ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState();
        RandomSource random = targetLevel.getRandom();

        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                double edgeJitter = (random.nextDouble() - 0.5) * 1.3;
                if (dist <= 7.2 + edgeJitter) {
                    int depth = (dist < 3.5) ? 4 : (dist < 5.5 ? 3 : 2);
                    for (int dy = -depth; dy <= -1; dy++) {
                        BlockState floorState;
                        if (dy == -1 && dist <= 2.3) {
                            floorState = seethingObsidian;
                        } else if (dy == -1) {
                            floorState = (random.nextFloat() < 0.35F) ? cryingObsidian : obsidian;
                        } else {
                            floorState = (random.nextFloat() < 0.70F) ? abyssalStone : obsidian;
                        }
                        targetLevel.setBlock(center.offset(dx, dy, dz), floorState, Block.UPDATE_ALL);
                    }
                    for (int dy = 0; dy <= 10; dy++) {
                        targetLevel.removeBlock(center.offset(dx, dy, dz), false);
                    }
                }
            }
        }

        int[][] pillars = {{-5, -5}, {5, -5}, {-5, 5}, {5, 5}};
        for (int[] p : pillars) {
            int px = p[0];
            int pz = p[1];
            int height = 6 + random.nextInt(3);
            for (int dy = 0; dy < height; dy++) {
                BlockState pillarBlock = (dy == height - 1)
                        ? seethingObsidian
                        : (random.nextFloat() < 0.35F ? cryingObsidian : obsidian);
                targetLevel.setBlock(center.offset(px, dy, pz), pillarBlock, Block.UPDATE_ALL);
            }
            int inwardX = px > 0 ? -1 : 1;
            int inwardZ = pz > 0 ? -1 : 1;
            targetLevel.setBlock(center.offset(px + inwardX, height - 1, pz), obsidian, Block.UPDATE_ALL);
            targetLevel.setBlock(center.offset(px, height - 1, pz + inwardZ), obsidian, Block.UPDATE_ALL);
        }

        return center;
    }
}