package net.hectare100.benthosbathos.block;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class StarfallPortalBlock extends Block implements EntityBlock {
    public static final ResourceKey<Level> STARFALL_DIM = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall")
    );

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
        // 外からの見た目調整が完了するまで一時停止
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