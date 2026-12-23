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
 * - 天井と大地をつなぐ柱状構造・貫通孔は生成しない
 * - 地下の空洞はなく、一括で静的魔結晶の残渣で埋める
 * - ごく低確率で高純度の静的魔結晶をコアにした「同心円状の波紋構造」が有機堆積物を退けて生成される
 * - 高所ほど斑状に静的魔性堆積物（雪層状）が、ベース地形の高低差を基準に滑らかな表面で積もる
 * - 静的魔結晶（アメジスト状）は有機堆積物・静的魔性堆積物の上には生成されない
 */
public class AzureHillsGenerator implements StarfallBiomeGenerator {

    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();

    // StarfallChunkGenerator と同じシード（周囲のベース地表高度をチャンク境界を跨いで平滑化するため）
    private final SimplexNoise baseNoise = new SimplexNoise(RandomSource.create(42019L));

    // 特殊地形（同心円状の波紋構造）の調整用定数
    /** 1セルの広さ（ブロック単位）。32なら32×32に最大1回判定 */
    private static final int RIPPLE_CELL_SIZE = 32;
    /** セルごとの生成確率（0.015 = 約266チャンクに1個程度） */
    private static final double RIPPLE_CELL_CHANCE = 0.015;
    /** 波紋の最大半径 */
    private static final double RIPPLE_MAX_RADIUS = 10.0;

    // 静的魔性堆積物（雪層状）の調整用定数
    /** 高純度結晶のコアから完全に堆積物を溶かす半径 */
    private static final double MELT_INNER_RADIUS = 12.5;
    /** 徐々に薄くしながら通常堆積へ戻す外周半径 */
    private static final double MELT_OUTER_RADIUS = 17.5;
    /** これ以上なら積もり始めるしきい値（上げるほど斑が小さくなる） */
    private static final double SEDIMENT_THRESHOLD = 0.28;
    /** 平滑化したベース地形の上にさらに上乗せする最大厚み（ブロック単位） */
    private static final double SEDIMENT_MAX_EXTRA_HEIGHT = 0.50;
    /** groundTopY + 1 側に載せる最大層数（1〜7） */
    private static final int SEDIMENT_MAX_TOP_LAYERS = 5;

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
        return (int) Math.round(4.0 + macro * 12.0 + micro * 3.0);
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
        // 最表層〜直下1ブロック：有機堆積物
        if (y >= groundTopY - 1) {
            return organicSediment();
        }
        // 基本岩石：静的魔結晶の残渣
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
        // 空洞を作らず一括で埋める（最下部のみ黒曜石）
        return (y < -48) ? ABYSS_BLOCK : crystalResidue();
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

        // 1. 同心円状の波紋構造（チャンク境界を跨いでも欠けないセル判定方式）
        int rippleType = getRippleStructureType(wx, wz);
        if (rippleType == 3) {
            // コア：高純度の静的魔結晶
            replaceGroundColumn(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, highPurityCrystal(), crystalStone());
            return;
        } else if (rippleType == 2 || rippleType == 1) {
            // 波紋の輪：静的魔結晶石 / 静的魔結晶の残渣
            BlockState ringBlock = (rippleType == 2) ? crystalStone() : crystalResidue();
            replaceGroundColumn(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY, ringBlock, ringBlock);

            // アメジスト状の静的魔結晶は露出している結晶石・残渣の上でのみ低確率で生成
            tryPlaceStaticCrystal(chunk, worldPos, oceanFloor, worldSurface, lx, lz, wx, wz, groundTopY);
            return;
        }

        // 2. 通常エリア（地表が有機堆積物）：高純度結晶の周辺は融解させて静的魔性堆積物を滑らかに積もらせる
        double distToCore = getDistanceToNearestRippleCore(wx, wz);
        if (distToCore <= MELT_INNER_RADIUS) {
            return;
        }

        double meltBias = 0.0;
        if (distToCore < MELT_OUTER_RADIUS) {
            double t = (distToCore - MELT_INNER_RADIUS) / (MELT_OUTER_RADIUS - MELT_INNER_RADIUS);
            meltBias = (1.0 - t) * -0.60;
        }

        // groundTopY はおおよそ -11 ～ +19 のため、高さ補正を -0.25 ～ +0.45 程度に正規化
        double heightBias = Math.max(-0.25, Math.min(0.45, (groundTopY - 2.0) / 30.0));
        double patchNoise = detailNoise.getValue(wx * 0.030 + 31.0, wz * 0.030 - 19.0);
        double edgeNoise = detailNoise.getValue(wx * 0.075 - 11.0, wz * 0.075 + 23.0) * 0.14;
        double sedimentValue = patchNoise + edgeNoise + heightBias + meltBias;

        if (sedimentValue <= SEDIMENT_THRESHOLD) {
            return;
        }

        // 周囲のベース地形（有機堆積物）の高低差を平滑化して基準上面Yを算出
        double smoothedGroundTopY = getSmoothedGroundTopY(wx, wz, detailNoise);
        double extraHeight = Math.min(SEDIMENT_MAX_EXTRA_HEIGHT, (sedimentValue - SEDIMENT_THRESHOLD) * 0.65);

        // ブロック groundTopY の上面は (groundTopY + 1.0) なので、平滑化した上面高度を 1/8 ブロック単位に量子化
        double targetSurfaceTop = smoothedGroundTopY + 1.0 + extraHeight;
        int targetEighths = (int) Math.round(targetSurfaceTop * 8.0);

        int baseBlockBottomEighths = groundTopY * 8;
        int baseBlockTopEighths = (groundTopY + 1) * 8;

        // 最低1層は確保しつつ、上層が厚くなりすぎないようクランプ
        int minEighths = baseBlockBottomEighths + 1;
        int maxEighths = baseBlockTopEighths + SEDIMENT_MAX_TOP_LAYERS;
        targetEighths = Math.max(minEighths, Math.min(maxEighths, targetEighths));

        // groundTopY を静的魔性堆積物で置き換えて段差側面を滑らかにする
        int baseLayers = Math.min(8, targetEighths - baseBlockBottomEighths);
        BlockState baseSediment = staticMagicSediment(baseLayers);
        worldPos.set(wx, groundTopY, wz);
        chunk.setBlockState(worldPos, baseSediment, false);
        oceanFloor.update(lx, groundTopY, lz, baseSediment);
        worldSurface.update(lx, groundTopY, lz, baseSediment);

        // ベース上面（8層）を超える分だけ groundTopY + 1 に載せる
        int topLayers = targetEighths - baseBlockTopEighths;
        if (topLayers > 0) {
            int sedY = groundTopY + 1;
            worldPos.set(wx, sedY, wz);
            if (chunk.getBlockState(worldPos).isAir()) {
                BlockState topSediment = staticMagicSediment(topLayers);
                chunk.setBlockState(worldPos, topSediment, false);
                oceanFloor.update(lx, sedY, lz, topSediment);
                worldSurface.update(lx, sedY, lz, topSediment);
            }
        }
    }

    /**
     * 周囲 5×5 範囲のベース地表高度（groundTopY）を加重平均して滑らかな基準高度を返す。
     */
    private double getSmoothedGroundTopY(int wx, int wz, SimplexNoise detailNoise) {
        double sum = 0.0;
        double weightSum = 0.0;

        for (int ox = -2; ox <= 2; ox++) {
            for (int oz = -2; oz <= 2; oz++) {
                // 中心に近いほど重みが高いガウス風カーネル
                double w = 1.0 / (1.0 + ox * ox + oz * oz);
                int sx = wx + ox;
                int sz = wz + oz;
                double macro = baseNoise.getValue(sx * 0.005, sz * 0.005);
                double micro = detailNoise.getValue(sx * 0.022, sz * 0.022);
                int sampleTopY = getGroundTopY(sx, sz, macro, micro);

                sum += sampleTopY * w;
                weightSum += w;
            }
        }
        return sum / weightSum;
    }

    /**
     * 直下が有機堆積物・静的魔性堆積物でないことを確認したうえで、低確率で静的魔結晶（アメジスト状）を配置する。
     */
    private static void tryPlaceStaticCrystal(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY
    ) {
        worldPos.set(wx, groundTopY, wz);
        BlockState below = chunk.getBlockState(worldPos);
        if (below.is(ModBlocks.ORGANIC_SEDIMENT.get()) || below.is(ModBlocks.STATIC_MAGIC_SEDIMENT.get())) {
            return;
        }

        int hash = posHash(wx, wz);
        double roll = (hash & 0xFFFF) / 65536.0;
        if (roll < 0.06) {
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

    /**
     * 座標 (wx, wz) に最も近い波紋構造のコア（高純度結晶）までの距離を返す。
     * 周囲3×3セルにコアが存在しない場合は Double.POSITIVE_INFINITY。
     */
    private static double getDistanceToNearestRippleCore(int wx, int wz) {
        int baseCellX = Math.floorDiv(wx, RIPPLE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, RIPPLE_CELL_SIZE);
        double minDist = Double.POSITIVE_INFINITY;

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 31 + 17, cz * 57 + 29);
                double chanceRoll = (cellHash & 0xFFFF) / 65536.0;
                if (chanceRoll >= RIPPLE_CELL_CHANCE) {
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

    /**
     * 座標 (wx, wz) が「同心円状の波紋構造」に含まれるか判定する。
     * @return 3 = コア（高純度結晶）, 2 = 結晶石, 1 = 結晶の残渣, 0 = なし
     */
    private static int getRippleStructureType(int wx, int wz) {
        int baseCellX = Math.floorDiv(wx, RIPPLE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, RIPPLE_CELL_SIZE);

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 31 + 17, cz * 57 + 29);
                double chanceRoll = (cellHash & 0xFFFF) / 65536.0;
                if (chanceRoll >= RIPPLE_CELL_CHANCE) {
                    continue;
                }

                int margin = 4;
                int span = RIPPLE_CELL_SIZE - margin * 2;
                int coreX = cx * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                int coreZ = cz * RIPPLE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                int dx = wx - coreX;
                int dz = wz - coreZ;
                if (dx == 0 && dz == 0) {
                    return 3; // 中心コア（1ブロック）
                }

                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > RIPPLE_MAX_RADIUS) {
                    continue;
                }

                // 3重の同心円リング（半径 2.0〜3.1, 5.0〜6.1, 8.2〜9.4）
                boolean inRing1 = dist >= 2.0 && dist <= 3.1;
                boolean inRing2 = dist >= 5.0 && dist <= 6.1;
                boolean inRing3 = dist >= 8.2 && dist <= 9.4;

                if (inRing1 || inRing2 || inRing3) {
                    double mix = (posHash(wx * 13 + 7, wz * 17 + 11) & 0xFFFF) / 65536.0;
                    // 内側の輪ほど結晶石が多く、外側ほど残渣が多く混ざる
                    double stoneRatio = inRing1 ? 0.70 : (inRing2 ? 0.50 : 0.30);
                    return (mix < stoneRatio) ? 2 : 1;
                }
            }
        }
        return 0;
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