package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public class WaterPocketCleanupFeature extends Feature<NoneFeatureConfiguration> {

    private static final int SEA_TOP_Y = 74;
    private static final int SEA_BOTTOM_Y = -52;

    public WaterPocketCleanupFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        ChunkAccess chunk = level.getChunk(origin);

        int startX = origin.getX();
        int startZ = origin.getZ();

        BlockState water = Blocks.WATER.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos adj = new BlockPos.MutableBlockPos();
        boolean replacedAny = false;

        for (int lx = 0; lx < 16; lx++) {
            int wx = startX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = startZ + lz;

                for (int y = SEA_TOP_Y; y >= SEA_BOTTOM_Y; y--) {
                    pos.set(wx, y, wz);
                    BlockState state = chunk.getBlockState(pos);
                    if (!state.isAir()) {
                        continue;
                    }

                    // 上下左右の隣接ブロックに水が1つでもあれば、水中の孤立気泡とみなして水に置換
                    if (isWater(level, chunk, adj.set(wx, y + 1, wz))
                            || isWater(level, chunk, adj.set(wx, y - 1, wz))
                            || isWater(level, chunk, adj.set(wx + 1, y, wz))
                            || isWater(level, chunk, adj.set(wx - 1, y, wz))
                            || isWater(level, chunk, adj.set(wx, y, wz + 1))
                            || isWater(level, chunk, adj.set(wx, y, wz - 1))) {
                        chunk.setBlockState(pos, water, false);
                        replacedAny = true;
                    }
                }
            }
        }

        return replacedAny;
    }

    private static boolean isWater(WorldGenLevel level, ChunkAccess currentChunk, BlockPos pos) {
        int x = pos.getX();
        int z = pos.getZ();
        if ((x >> 4) == currentChunk.getPos().x && (z >> 4) == currentChunk.getPos().z) {
            return currentChunk.getBlockState(pos).is(Blocks.WATER);
        }
        return level.getBlockState(pos).is(Blocks.WATER);
    }
}