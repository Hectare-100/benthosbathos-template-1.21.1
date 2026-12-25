package net.hectare100.benthosbathos.world.starfall.biomegen;

import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.world.starfall.StarfallChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * 蒼き丘陵（azure_hills）の専用地形生成メカニズム。
 * - 専用ノイズで大きなうねりと高低差のある丘陵を形成（他バイオームには影響しない）
 * - 低くなった窪地に有機堆積物が溜まり、高所には静的魔性堆積物（雪状）が積もる
 * - 静的魔結晶（アメジスト状）は雪状生成を上書きせず、空いている地表にのみ配置する
 */
public class AzureHillsGenerator implements StarfallBiomeGenerator {

    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();

    // 蒼き丘陵専用の地形ノイズ（StarfallChunkGenerator 共通の macro / micro とは独立）
    private final SimplexNoise hillMacroNoise = new SimplexNoise(RandomSource.create(12841L));
    private final SimplexNoise hillMicroNoise = new SimplexNoise(RandomSource.create(55219L));

    // 丘陵のうねり・高低差パラメータ（共通波 BASE_WAVE_CENTER_Y = 4.0 と馴染みやすい高さに調整）
    private static final double HILL_BASE_Y = 8.0;
    private static final double HILL_MACRO_FREQ = 0.0024;
    private static final double HILL_MICRO_FREQ = 0.011;
    private static final double HILL_MACRO_AMP = 24.0;
    private static final double HILL_MICRO_AMP = 6.0;

    // 有機堆積物が窪地に溜まる高度しきい値
    /** この高さ以下は窪地として有機堆積物が表層を覆う */
    private static final int SEDIMENT_BASIN_MAX_Y = 6;
    /** 窪地から斜面へ切り替わるぼかし幅（ノイズで縁を自然に崩す） */
    private static final double SEDIMENT_TRANSITION_SPAN = 4.0;

    // 静的魔性堆積物（雪状）の生成パラメータ
    /** この高さ付近から高所として雪が積もり始める */
    private static final double SNOW_START_Y = 12.0;
    /** この高さ以上で雪の出現・厚みが最大化 */
    private static final double SNOW_FULL_Y = 34.0;
    /** 高純度結晶の周囲を雪が解けたように空ける半径 */
    private static final double SNOW_MELT_INNER_RADIUS = 12.5;
    private static final double SNOW_MELT_OUTER_RADIUS = 17.5;

    // 特殊地形（同心円状の波紋構造）
    private static final int RIPPLE_CELL_SIZE = 32;
    private static final double RIPPLE_CELL_CHANCE = 0.15;
    private static final double RIPPLE_MAX_RADIUS = 9.5;

    private static BlockState organicSediment() {
        return ModBlocks.ORGANIC_SEDIMENT.get().defaultBlockState();
    }

    private static BlockState crystalResidue() {
        return ModBlocks.STATIC_MAGIC_CRYSTAL_RESIDUE.get().defaultBlockState();
    }

    private static BlockState crystalStone() {
        return ModBlocks.STATIC_MAGIC_CRYSTAL_STONE.get().defaultBlockState();
    }

    private static BlockState staticCrystalUp() {
        return ModBlocks.STATIC_MAGIC_CRYSTAL.get().defaultBlockState()
                .setValue(AmethystClusterBlock.FACING, Direction.UP);
    }

    private static BlockState highPurityCrystal() {
        return ModBlocks.HIGH_PURITY_STATIC_MAGIC_CRYSTAL.get().defaultBlockState();
    }

    private static BlockState staticMagicSediment(int layers) {
        return ModBlocks.STATIC_MAGIC_SEDIMENT.get().defaultBlockState()
                .setValue(SnowLayerBlock.LAYERS, Math.max(1, Math.min(8, layers)));
    }

    @Override
    public boolean allowMegaPillar(int wx, int wz, double pillarMask) {
        return false;
    }

    @Override
    public int getGroundTopY(int wx, int wz, double macro, double micro) {
        double hMacro = hillMacroNoise.getValue(wx * HILL_MACRO_FREQ, wz * HILL_MACRO_FREQ);
        double hMicro = hillMicroNoise.getValue(wx * HILL_MICRO_FREQ, wz * HILL_MICRO_FREQ);
        double rawY = HILL_BASE_Y + hMacro * HILL_MACRO_AMP + hMicro * HILL_MICRO_AMP;

        // 地上層（-16 〜 +47）に安全に収める
        int minSafeY = StarfallChunkGenerator.GROUND_MIN_Y + 2;
        int maxSafeY = StarfallChunkGenerator.OPEN_SKY_MIN_Y - 6;
        return (int) Math.max(minSafeY, Math.min(maxSafeY, Math.round(rawY)));
    }

    @Override
    public BlockState getOpenSkyBlock(
            int wx, int y, int wz,
            boolean previousWasAir,
            double macro, double micro,
            SimplexNoise caveNoise,
            BlockState air
    ) {
        return air;
    }

    @Override
    public BlockState getGroundBlock(
            int wx, int y, int wz,
            int groundTopY,
            boolean isSinkhole,
            boolean previousWasAir,
            double macro, double micro,
            BlockState air
    ) {
        if (y > groundTopY) {
            return air;
        }

        // 低くなった窪地にだけ有機堆積物が溜まる（縁は micro で自然にぼかす）
        double basinThreshold = SEDIMENT_BASIN_MAX_Y + micro * SEDIMENT_TRANSITION_SPAN;
        if (groundTopY <= basinThreshold) {
            int thickness = (groundTopY <= basinThreshold - 5.0) ? 3
                    : (groundTopY <= basinThreshold - 2.0 ? 2 : 1);
            if (y >= groundTopY - (thickness - 1)) {
                return organicSediment();
            }
        }

        // 斜面・丘の上および基本岩石：静的魔結晶の残渣
        return crystalResidue();
    }

    @Override
    public BlockState getUndergroundBlock(
            int wx, int y, int wz,
            boolean isSinkhole,
            double macro, double micro,
            SimplexNoise caveNoise,
            SimplexNoise detailNoise,
            BlockState air
    ) {
        double n3d = caveNoise.getValue(wx * 0.022, y * 0.030, wz * 0.022);
        boolean isFloorSlope = (y < -52 && macro + micro * 0.5 > -0.2);

        if (n3d > 0.14 || isFloorSlope) {
            return (y < -48) ? ABYSS_BLOCK : crystalResidue();
        }
        return air;
    }

    @Override
    public void decorateColumn(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            boolean isSinkhole,
            double micro,
            SimplexNoise detailNoise
    ) {
        if (groundTopY >= StarfallChunkGenerator.OPEN_SKY_MIN_Y - 1) {
            return;
        }

        // 1. 同心円状の波紋構造（コア：高純度結晶）
        int rippleType = getRippleStructureType(wx, wz);
        if (rippleType == 3) {
            replaceGroundColumn(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, highPurityCrystal(), crystalStone());
            return;
        } else if (rippleType == 2) {
            BlockState stone = crystalStone();
            replaceGroundColumn(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, stone, stone);
            return;
        } else if (rippleType == 1) {
            BlockState residue = crystalResidue();
            replaceGroundColumn(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, residue, residue);
            return;
        }

        // 2. 静的魔性堆積物（高所ほど積もりやすく、高純度結晶の周囲は融解して空く）
        boolean hasSediment = tryPlaceStaticMagicSediment(
                chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, detailNoise
        );

        // 3. 静的魔結晶（アメジスト状）は雪状生成を上書きせず、空いている地表にのみ配置
        if (!hasSediment) {
            int hash = posHash(wx, wz);
            double roll = (hash & 0xFFFF) / 65536.0;
            if (roll < 0.025) {
                // 直下（地表）が有機堆積物なら生成をスキップ
                worldPos.set(wx, groundTopY, wz);
                BlockState groundState = chunk.getBlockState(worldPos);
                if (!groundState.is(ModBlocks.ORGANIC_SEDIMENT.get())) {
                    int crystalY = groundTopY + 1;
                    worldPos.set(wx, crystalY, wz);
                    if (chunk.getBlockState(worldPos).isAir()) {
                        BlockState crystal = staticCrystalUp();
                        chunk.setBlockState(worldPos, crystal, false);
                        oceanFloor.update(lx, crystalY, lz, crystal);
                        worldSurface.update(lx, crystalY, lz, crystal);
                    }
                }
            }
        }
    }

    /**
     * 高所を中心に静的魔性堆積物（雪状）を斑に積もらせる。
     * @return 堆積物を配置した場合 true
     */
    private static boolean tryPlaceStaticMagicSediment(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            SimplexNoise detailNoise
    ) {
        double heightFactor = clamp01((groundTopY - SNOW_START_Y) / (SNOW_FULL_Y - SNOW_START_Y));
        if (heightFactor <= 0.0) {
            return false;
        }

        double coreDist = getDistanceToNearestRippleCore(wx, wz);
        double meltPenalty = 0.0;
        if (coreDist <= SNOW_MELT_INNER_RADIUS) {
            return false;
        } else if (coreDist < SNOW_MELT_OUTER_RADIUS) {
            double t = (coreDist - SNOW_MELT_INNER_RADIUS) / (SNOW_MELT_OUTER_RADIUS - SNOW_MELT_INNER_RADIUS);
            meltPenalty = (1.0 - t) * 0.65;
        }

        double patchNoise = detailNoise.getValue(wx * 0.030 + 31.0, wz * 0.030 - 19.0);
        double fineNoise = detailNoise.getValue(wx * 0.075 - 11.0, wz * 0.075 + 23.0);
        double snowScore = patchNoise * 0.72 + fineNoise * 0.28 + (heightFactor - 0.5) * 0.85 - meltPenalty;

        if (snowScore <= 0.12) {
            return false;
        }

        BlockState baseSnow = staticMagicSediment(8);
        worldPos.set(wx, groundTopY, wz);
        chunk.setBlockState(worldPos, baseSnow, false);
        oceanFloor.update(lx, groundTopY, lz, baseSnow);
        worldSurface.update(lx, groundTopY, lz, baseSnow);

        int extraLayers = (int) Math.floor((snowScore - 0.12) * 5.0);
        if (extraLayers >= 1) {
            int sedY = groundTopY + 1;
            worldPos.set(wx, sedY, wz);
            if (chunk.getBlockState(worldPos).isAir()) {
                BlockState topSnow = staticMagicSediment(Math.min(5, extraLayers));
                chunk.setBlockState(worldPos, topSnow, false);
                oceanFloor.update(lx, sedY, lz, topSnow);
                worldSurface.update(lx, sedY, lz, topSnow);
            }
        }
        return true;
    }

    private static void replaceGroundColumn(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            BlockState topState,
            BlockState underState
    ) {
        worldPos.set(wx, groundTopY, wz);
        chunk.setBlockState(worldPos, topState, false);
        oceanFloor.update(lx, groundTopY, lz, topState);
        worldSurface.update(lx, groundTopY, lz, topState);

        int underY = groundTopY - 1;
        if (underY >= StarfallChunkGenerator.GROUND_MIN_Y) {
            worldPos.set(wx, underY, wz);
            chunk.setBlockState(worldPos, underState, false);
        }
    }

    private static int getRippleStructureType(int wx, int wz) {
        int baseCellX = Math.floorDiv(wx, RIPPLE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, RIPPLE_CELL_SIZE);

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 31 + 17, cz * 57 + 29);
                if (((cellHash & 0xFFFF) / 65536.0) >= RIPPLE_CELL_CHANCE) {
                    continue;
                }

                int margin = 4;
                int span = RIPPLE_CELL_SIZE - margin * 2;
                int coreX = cx * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                int coreZ = cz * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                int dx = wx - coreX;
                int dz = wz - coreZ;
                if (dx == 0 && dz == 0) {
                    return 3;
                }

                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > RIPPLE_MAX_RADIUS) {
                    continue;
                }

                boolean inRing1 = dist >= 2.0 && dist <= 3.1;
                boolean inRing2 = dist >= 5.0 && dist <= 6.1;
                boolean inRing3 = dist >= 8.2 && dist <= 9.4;

                if (inRing1 || inRing2 || inRing3) {
                    double mix = (posHash(wx * 13 + 7, wz * 17 + 11) & 0xFFFF) / 65536.0;
                    double stoneRatio = inRing1 ? 0.70 : (inRing2 ? 0.50 : 0.30);
                    return (mix < stoneRatio) ? 2 : 1;
                }
            }
        }
        return 0;
    }

    private static double getDistanceToNearestRippleCore(int wx, int wz) {
        int baseCellX = Math.floorDiv(wx, RIPPLE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, RIPPLE_CELL_SIZE);
        double minDist = Double.POSITIVE_INFINITY;

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 31 + 17, cz * 57 + 29);
                if (((cellHash & 0xFFFF) / 65536.0) >= RIPPLE_CELL_CHANCE) {
                    continue;
                }

                int margin = 4;
                int span = RIPPLE_CELL_SIZE - margin * 2;
                int coreX = cx * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                int coreZ = cz * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                double dist = Math.hypot(wx - coreX, wz - coreZ);
                if (dist < minDist) {
                    minDist = dist;
                }
            }
        }
        return minDist;
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    @Override
    public String getDebugName() {
        return "Azure Hills";
    }

    private static int posHash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        return h ^ (h >> 16);
    }
}