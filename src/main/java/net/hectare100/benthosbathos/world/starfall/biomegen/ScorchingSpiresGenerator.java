package net.hectare100.benthosbathos.world.starfall.biomegen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * 灼熱の尖壌（scorching_spires）の専用地形生成メカニズム。
 * - 小さな六角形の玄武岩チューブ（繊維）を束ねた柱が、不規則な高さで途切れながら空へ伸び、
 *   表面には動的魔結晶の直線的なひび割れ、内部の深い部分には高純度な動的魔結晶が確率生成される
 * - 地形は複数の柱に吊るされた布がたわむように、柱を頂点として滑らかにへこみ続ける曲面
 * - 柱の根元の動的魔結晶と炎は、根元付近では全周を覆い、外側へ伸びるにつれて細く鋭いスパイク状に広がる
 * - 灰（燃え殻の残渣）は低い盆地付近に偏って1ブロック分厚く積もり、境界のギザギザ部分だけで完結する
 * - バイオーム境界では共通波（隣接バイオームの高さ）と滑らかに一体化し、灰も自然にフェードアウトする
 */
public class ScorchingSpiresGenerator implements StarfallBiomeGenerator {

    private static final ResourceKey<Biome> SCORCHING_SPIRES_KEY = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires")
    );

    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState BASALT_VERTICAL = Blocks.BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState POLISHED_BASALT_VERTICAL = Blocks.POLISHED_BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);

    // 低い場所に偏り、段差を隠すように1マス分厚く積もる灰パラメータ
    /** 盆地の低い場所で積もる灰の最大層数（16層 = 2ブロック分） */
    private static final int ASH_MAX_LAYERS = 16;
    /** 1マス段差を覆い隠すための基本の厚み（8層 = 1ブロック分） */
    private static final int ASH_BASE_OFFSET_LAYERS = 8;
    /** 灰が降り積もる高さの基準上限（低い盆地に偏らせる） */
    private static final double ASH_BASE_MAX_Y = -4.0;
    /** 境目のギザギザによる高さの揺れ幅 */
    private static final double ASH_EDGE_JAGGED_AMPLITUDE = 8.0;
    /** 1マスの段差をならすために周囲を参照する半径（2 = 5x5範囲） */
    private static final int ASH_STEP_SMOOTH_RADIUS = 2;

    // 柱周辺の装飾パラメータ（動的魔性炎）
    private static final double FIRE_CHANCE_NEAR_SPIRE = 0.28;
    private static final double FIRE_MIN_INTENSITY = 0.14;

    // 柱表面の動的魔結晶ひび割れ・内部の高純度結晶パラメータ
    private static final double SPIRE_CRACK_CELL_SIZE = 13.0;
    private static final double SPIRE_CRACK_WIDTH = 0.90;
    private static final double SPIRE_SURFACE_MIN_NORM_DIST = 0.68;
    private static final double SPIRE_DEEP_CORE_MAX_NORM_DIST = 0.48;
    private static final double SPIRE_DEEP_HIGH_PURITY_CHANCE = 0.32;

    // 六角繊維の束（玄武岩の柱）パラメータ
    private static final int SPIRE_CELL_SIZE = 120;
    private static final double SPIRE_CELL_CHANCE = 0.80;
    private static final double SPIRE_MIN_RADIUS = 7.5;
    private static final double SPIRE_MAX_RADIUS = 15.0;
    private static final int SPIRE_MIN_HEIGHT = 112;
    private static final int SPIRE_MAX_HEIGHT = 206;
    private static final double SPIRE_MAX_TILT = Math.tan(Math.toRadians(30.0));
    private static final double HEX_FIBER_SCALE = 2.6;

    // バイオーム境界の制御パラメータ
    private static final int BORDER_BLEND_RADIUS = 32;
    private static final double SPIRE_BORDER_EXTRA_MARGIN = 24.0;

    // 一体型の布たわみ曲面パラメータ
    private static final double PEAK_MAX_Y = 44.0;
    private static final double BASIN_MIN_Y = -14.0;
    private static final double SAG_DISTANCE_SCALE = 88.0;
    private static final double SAG_CURVE_EXP = 1.65;
    private static final double SMOOTH_MIN_K = 22.0;
    private static final double CLOTH_TILT_STRETCH_FRONT = 0.70;
    private static final double CLOTH_TILT_STRETCH_BACK = -0.20;

    // 根元の動的魔結晶・炎のスパイク状放射分布パラメータ
    private static final double CRYSTAL_RADIUS_MULTIPLIER = 5.2;
    private static final double CRYSTAL_FALLOFF_EXP = 1.35;
    private static final double CRYSTAL_SURFACE_CHANCE = 0.86;
    private static final double SPIKE_FULL_COVER_RADIUS_MULT = 1.75;
    private static final double SPIKE_MIN_RADIUS_MULT = 0.45;
    private static final double SPIKE_MAX_RADIUS_MULT = 1.90;
    private static final double SPIKE_TIP_SHARPNESS = 3.4;

    @Override
    public boolean allowMegaPillar(int wx, int wz, double pillarMask) {
        return false;
    }

    @Override
    public int getGroundTopY(int wx, int wz, double macro, double micro) {
        return (int) Math.round(computeWaveSurfaceY(wx, wz, null, null));
    }

    public int getGroundTopYWithBiome(
            int wx, int wz,
            BiomeSource biomeSource,
            Climate.Sampler sampler
    ) {
        return (int) Math.round(computeWaveSurfaceY(wx, wz, biomeSource, sampler));
    }

    /**
     * バイオーム境界で共通波（隣接バイオームの高さ）と滑らかに一体化する地上高度計算。
     */
    public int getGroundTopYBlended(
            int wx, int wz,
            double macro, double micro,
            BiomeSource biomeSource,
            Climate.Sampler sampler,
            StarfallBiomeGenerator fallbackNeighborGen
    ) {
        double spireY = computeWaveSurfaceY(wx, wz, biomeSource, sampler);
        double edgeFactor = computeInteriorFactor(wx, wz, BORDER_BLEND_RADIUS, biomeSource, sampler);

        if (edgeFactor >= 1.0) {
            return (int) Math.round(spireY);
        }

        double neighborY = (fallbackNeighborGen != null)
                ? fallbackNeighborGen.getGroundTopY(wx, wz, macro, micro)
                : 0.0;
        double t = smoothstep(edgeFactor);
        return (int) Math.round(neighborY * (1.0 - t) + spireY * t);
    }

    @Override
    public BlockState getOpenSkyBlock(
            int wx, int y, int wz,
            boolean previousWasAir,
            double macro, double micro,
            SimplexNoise caveNoise,
            BlockState air
    ) {
        return getHexFiberBundleBlock(wx, y, wz, air, null, null);
    }

    public BlockState getOpenSkyBlockWithBiome(
            int wx, int y, int wz,
            BiomeSource biomeSource,
            Climate.Sampler sampler,
            BlockState air
    ) {
        return getHexFiberBundleBlock(wx, y, wz, air, biomeSource, sampler);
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
        return getGroundBlockWithBiome(wx, y, wz, groundTopY, micro, air, null, null);
    }

    public BlockState getGroundBlockWithBiome(
            int wx, int y, int wz,
            int groundTopY,
            double micro,
            BlockState air,
            BiomeSource biomeSource,
            Climate.Sampler sampler
    ) {
        BlockState spire = getHexFiberBundleBlock(wx, y, wz, air, biomeSource, sampler);
        if (spire != air) {
            return spire;
        }

        if (y > groundTopY) {
            return air;
        }

        // 表層〜直下1ブロック：柱の根元の動的魔結晶のみ配置（溶岩・石炭は無し）
        if (y >= groundTopY - 1) {
            double intensity = getRootCrystalIntensity(wx, wz, biomeSource, sampler);
            if (intensity > 0.0) {
                double roll = (posHash(wx * 31 + y * 13, wz * 47 - y * 17) & 0xFFFF) / 65536.0;
                double pattern = intensity * CRYSTAL_SURFACE_CHANCE + micro * 0.14;
                BlockState dynamicCrystal = ModBlocks.DYNAMIC_MAGIC_CRYSTAL.get().defaultBlockState();
                if (y == groundTopY && roll < pattern) {
                    return dynamicCrystal;
                }
                if (y == groundTopY - 1 && roll < pattern * 0.45) {
                    return dynamicCrystal;
                }
            }
        }
        return BLACKSTONE;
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
        return (y < -48) ? ABYSS_BLOCK : BLACKSTONE;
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
        decorateColumnWithBiome(
                chunk, worldPos, oceanFloor, worldSurface,
                lx, lz, wx, wz, groundTopY, isSinkhole, micro, detailNoise,
                null, null
        );
    }

    /**
     * バイオーム境界を考慮した装飾配置。
     * StarfallChunkGenerator から呼び出すと、境界付近で灰も共通波に一体化して自然にフェードアウトする。
     */
    public void decorateColumnWithBiome(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            boolean isSinkhole,
            double micro,
            SimplexNoise detailNoise,
            BiomeSource biomeSource,
            Climate.Sampler sampler
    ) {
        int surfaceY = groundTopY + 1;
        if (surfaceY >= StarfallDimensions.MAX_Y - 1) {
            return;
        }

        worldPos.set(wx, surfaceY, wz);
        if (!chunk.getBlockState(worldPos).isAir()) {
            return;
        }

        worldPos.set(wx, groundTopY, wz);
        BlockState groundState = chunk.getBlockState(worldPos);
        if (groundState.isAir() || groundState.is(ModBlocks.EMBER_RESIDUE.get())) {
            return;
        }

        // 1. 柱の根元のスパイク状の筋に沿って動的魔性炎を集中配置
        double spireIntensity = getRootCrystalIntensity(wx, wz, biomeSource, sampler);
        if (spireIntensity > FIRE_MIN_INTENSITY) {
            double fireRoll = (posHash(wx * 59 + 17, wz * 83 - 29) & 0xFFFF) / 65536.0;
            if (fireRoll < FIRE_CHANCE_NEAR_SPIRE * spireIntensity) {
                worldPos.set(wx, surfaceY, wz);
                BlockState fireState = ModBlocks.DYNAMIC_MAGIC_FIRE.get().defaultBlockState();
                chunk.setBlockState(worldPos, fireState, false);
                oceanFloor.update(lx, surfaceY, lz, fireState);
                worldSurface.update(lx, surfaceY, lz, fireState);
                return;
            }
        }

        // 2. 低い場所に偏り、段差を隠すように1ブロック分厚く積もる灰を配置
        double borderFade = (biomeSource != null && sampler != null)
                ? smoothstep(computeInteriorFactor(wx, wz, BORDER_BLEND_RADIUS, biomeSource, sampler))
                : 1.0;
        if (borderFade <= 0.05) {
            return;
        }

        int totalLayers = computeSmoothedAshLayers(wx, wz, groundTopY, detailNoise, borderFade, biomeSource, sampler);
        if (totalLayers <= 0) {
            return;
        }

        int currentY = surfaceY;
        int remaining = Math.min(ASH_MAX_LAYERS, totalLayers);
        while (remaining > 0 && currentY < StarfallDimensions.MAX_Y - 1) {
            int layer = Math.min(8, remaining);
            BlockState residueState = ModBlocks.EMBER_RESIDUE.get().defaultBlockState()
                    .setValue(SnowLayerBlock.LAYERS, layer);
            worldPos.set(wx, currentY, wz);
            if (!chunk.getBlockState(worldPos).isAir()) {
                break;
            }
            chunk.setBlockState(worldPos, residueState, false);
            oceanFloor.update(lx, currentY, lz, residueState);
            worldSurface.update(lx, currentY, lz, residueState);
            remaining -= layer;
            currentY++;
        }
    }

    /**
     * 実際に生成された groundTopY を基準に、周囲の1マス段差を加重平均でならした灰の層数を返す。
     * ギザギザの境界外（baseLayers <= 0）は即座に 0 を返し、高い側への途切れ・飛び地の発生を防ぐ。
     */
    private static int computeSmoothedAshLayers(
            int wx, int wz, int groundTopY,
            SimplexNoise detailNoise, double borderFade,
            BiomeSource biomeSource, Climate.Sampler sampler
    ) {
        int baseLayers = computeJaggedGroundAlignedAshLayers(wx, wz, groundTopY, detailNoise, borderFade);
        if (baseLayers <= 0) {
            return 0;
        }

        double weightedTopSum = 0.0;
        double weightSum = 0.0;

        for (int ox = -ASH_STEP_SMOOTH_RADIUS; ox <= ASH_STEP_SMOOTH_RADIUS; ox++) {
            for (int oz = -ASH_STEP_SMOOTH_RADIUS; oz <= ASH_STEP_SMOOTH_RADIUS; oz++) {
                double distSq = ox * ox + oz * oz;
                if (distSq > ASH_STEP_SMOOTH_RADIUS * ASH_STEP_SMOOTH_RADIUS + 0.5) {
                    continue;
                }

                double weight = Math.exp(-distSq / (ASH_STEP_SMOOTH_RADIUS * 1.4));
                int nx = wx + ox;
                int nz = wz + oz;

                int rawNGroundTopY = (ox == 0 && oz == 0)
                        ? groundTopY
                        : (int) Math.round(computeWaveSurfaceY(nx, nz, biomeSource, sampler));

                int clampedNGroundTopY = Math.max(groundTopY - 2, Math.min(groundTopY + 2, rawNGroundTopY));

                int nLayers = computeJaggedGroundAlignedAshLayers(nx, nz, clampedNGroundTopY, detailNoise, borderFade);
                double nTopY = clampedNGroundTopY + (nLayers / 8.0);

                weightedTopSum += nTopY * weight;
                weightSum += weight;
            }
        }

        if (weightSum <= 0.0) {
            return baseLayers;
        }

        double smoothedTopY = weightedTopSum / weightSum;
        double deltaFromGround = smoothedTopY - groundTopY;

        int smoothedLayers = (int) Math.round(deltaFromGround * 8.0);
        return Math.max(0, Math.min(ASH_MAX_LAYERS, smoothedLayers));
    }

    /**
     * 低い盆地に偏らせつつ、境界のギザギザ部分だけで完結するように減衰・切断する。
     */
    private static int computeJaggedGroundAlignedAshLayers(
            int wx, int wz, int groundTopY, SimplexNoise detailNoise, double borderFade
    ) {
        double macroSpike = 1.0 - Math.abs(detailNoise.getValue(wx * 0.026 + 7.0, wz * 0.026 - 19.0)) * 2.0;
        double midSpike = 1.0 - Math.abs(detailNoise.getValue(wx * 0.055 - 23.0, wz * 0.055 + 31.0)) * 2.0;

        double jaggedShift = (macroSpike * 0.78 + midSpike * 0.22) * (ASH_EDGE_JAGGED_AMPLITUDE * 0.85);
        double maxAshY = ASH_BASE_MAX_Y + jaggedShift;
        if (groundTopY >= maxAshY) {
            return 0;
        }

        double range = Math.max(6.0, (ASH_BASE_MAX_Y - BASIN_MIN_Y) + 2.0);
        double depth = (maxAshY - groundTopY) / range;
        double clamped = Math.max(0.0, Math.min(1.0, depth));

        double edgeFade = smoothstep(Math.min(1.0, clamped / 0.35));
        double biased = Math.pow(clamped, 1.40);
        double thicknessNoise = 0.85 + 0.15 * (1.0 - Math.abs(midSpike));

        int variableMax = ASH_MAX_LAYERS - ASH_BASE_OFFSET_LAYERS;
        double baseThickness = ASH_BASE_OFFSET_LAYERS * edgeFade;
        double extraThickness = biased * thicknessNoise * variableMax;

        int rawLayers = (int) Math.round((baseThickness + extraThickness) * borderFade);
        return Math.max(0, Math.min(ASH_MAX_LAYERS, rawLayers));
    }

    private static boolean isSpireSurfaceCrack(int cellX, int cellZ, double dx, double dz, double h, double baseRadius) {
        double angle = Math.atan2(dz, dx);
        double arcU = angle * baseRadius;
        int seed = posHash(cellX * 53 + 11, cellZ * 97 + 29) & 0x3FF;
        double edgeDist = voronoiEdgeDistance(arcU + seed, h, SPIRE_CRACK_CELL_SIZE, 61 + (seed & 0x1F));
        return edgeDist < SPIRE_CRACK_WIDTH;
    }

    private static double voronoiEdgeDistance(double x, double y, double cellSize, int seedOffset) {
        double gx = x / cellSize;
        double gy = y / cellSize;
        int ix = (int) Math.floor(gx);
        int iy = (int) Math.floor(gy);

        double minDist1 = Double.MAX_VALUE;
        double minDist2 = Double.MAX_VALUE;

        for (int ox = -1; ox <= 1; ox++) {
            for (int oy = -1; oy <= 1; oy++) {
                int cx = ix + ox;
                int cy = iy + oy;
                int h = posHash(cx * 37 + seedOffset, cy * 73 - seedOffset);

                double px = (cx + 0.14 + 0.72 * ((h & 0xFFFF) / 65536.0)) * cellSize;
                double py = (cy + 0.14 + 0.72 * (((h >>> 16) & 0xFFFF) / 65536.0)) * cellSize;

                double dist = Math.hypot(x - px, y - py);
                if (dist < minDist1) {
                    minDist2 = minDist1;
                    minDist1 = dist;
                } else if (dist < minDist2) {
                    minDist2 = dist;
                }
            }
        }
        return minDist2 - minDist1;
    }

    private static double computeWaveSurfaceY(int wx, int wz, BiomeSource biomeSource, Climate.Sampler sampler) {
        int baseCellX = Math.floorDiv(wx, SPIRE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, SPIRE_CELL_SIZE);

        double expSum = 0.0;
        boolean foundAny = false;

        for (int cx = baseCellX - 2; cx <= baseCellX + 2; cx++) {
            for (int cz = baseCellZ - 2; cz <= baseCellZ + 2; cz++) {
                int cellHash = posHash(cx * 41 + 13, cz * 67 + 23);
                if (((cellHash & 0xFFFF) / 65536.0) >= SPIRE_CELL_CHANCE) {
                    continue;
                }

                int margin = 24;
                int span = SPIRE_CELL_SIZE - margin * 2;
                double baseCenterX = cx * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                double baseCenterZ = cz * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                int sizeHash = posHash(cx * 97 + 5, cz * 53 + 19);
                double sizeRoll = (sizeHash & 0xFFFF) / 65536.0;
                double baseRadius = SPIRE_MIN_RADIUS + sizeRoll * (SPIRE_MAX_RADIUS - SPIRE_MIN_RADIUS);

                if (!isSpireAllowed(baseCenterX, baseCenterZ, baseRadius, biomeSource, sampler)) {
                    continue;
                }

                int tiltHash = posHash(cx * 131 + 29, cz * 71 + 43);
                double tiltAngle = ((tiltHash & 0xFFFF) / 65536.0) * Math.PI * 2.0;
                double tiltRatio = ((tiltHash >>> 16) & 0xFFFF) / 65536.0;
                double tiltAmount = tiltRatio * SPIRE_MAX_TILT;
                double dirX = Math.cos(tiltAngle);
                double dirZ = Math.sin(tiltAngle);

                double heightScale = 0.78 + 0.22 * sizeRoll;
                double refUpliftY = (PEAK_MAX_Y - BASIN_MIN_Y) * heightScale * 0.35;
                double centerX = baseCenterX + dirX * tiltAmount * refUpliftY;
                double centerZ = baseCenterZ + dirZ * tiltAmount * refUpliftY;

                double dx = wx - centerX;
                double dz = wz - centerZ;

                double along = dx * dirX + dz * dirZ;
                double perp = -dx * dirZ + dz * dirX;

                double alongScale = (along >= 0.0)
                        ? (1.0 + CLOTH_TILT_STRETCH_FRONT * tiltRatio)
                        : (1.0 + CLOTH_TILT_STRETCH_BACK * tiltRatio);

                double effAlong = along / alongScale;
                double dist = Math.hypot(effAlong, perp);
                double surfaceDist = Math.max(0.0, dist - baseRadius * 0.65);

                expSum += Math.exp(-surfaceDist / SMOOTH_MIN_K);
                foundAny = true;
            }
        }

        if (!foundAny) {
            return BASIN_MIN_Y;
        }

        double smoothDist = Math.max(0.0, -SMOOTH_MIN_K * Math.log(expSum));
        double norm = smoothDist / SAG_DISTANCE_SCALE;
        double sagFactor = Math.tanh(Math.pow(norm, SAG_CURVE_EXP));

        return PEAK_MAX_Y - (PEAK_MAX_Y - BASIN_MIN_Y) * sagFactor;
    }

    private static double getRootCrystalIntensity(int wx, int wz, BiomeSource biomeSource, Climate.Sampler sampler) {
        int baseCellX = Math.floorDiv(wx, SPIRE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, SPIRE_CELL_SIZE);
        double combinedIntensity = 0.0;

        for (int cx = baseCellX - 2; cx <= baseCellX + 2; cx++) {
            for (int cz = baseCellZ - 2; cz <= baseCellZ + 2; cz++) {
                int cellHash = posHash(cx * 41 + 13, cz * 67 + 23);
                if (((cellHash & 0xFFFF) / 65536.0) >= SPIRE_CELL_CHANCE) {
                    continue;
                }

                int margin = 24;
                int span = SPIRE_CELL_SIZE - margin * 2;
                double baseCenterX = cx * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                double baseCenterZ = cz * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                int sizeHash = posHash(cx * 97 + 5, cz * 53 + 19);
                double sizeRoll = (sizeHash & 0xFFFF) / 65536.0;
                double baseRadius = SPIRE_MIN_RADIUS + sizeRoll * (SPIRE_MAX_RADIUS - SPIRE_MIN_RADIUS);

                if (!isSpireAllowed(baseCenterX, baseCenterZ, baseRadius, biomeSource, sampler)) {
                    continue;
                }

                int tiltHash = posHash(cx * 131 + 29, cz * 71 + 43);
                double tiltAngle = ((tiltHash & 0xFFFF) / 65536.0) * Math.PI * 2.0;
                double tiltRatio = ((tiltHash >>> 16) & 0xFFFF) / 65536.0;
                double tiltAmount = tiltRatio * SPIRE_MAX_TILT;

                double heightScale = 0.78 + 0.22 * sizeRoll;
                double refUpliftY = (PEAK_MAX_Y - BASIN_MIN_Y) * heightScale * 0.35;
                double centerX = baseCenterX + Math.cos(tiltAngle) * tiltAmount * refUpliftY;
                double centerZ = baseCenterZ + Math.sin(tiltAngle) * tiltAmount * refUpliftY;

                double dx = wx - centerX;
                double dz = wz - centerZ;
                double dist = Math.hypot(dx, dz);

                double fullCoverRadius = baseRadius * SPIKE_FULL_COVER_RADIUS_MULT;
                if (dist <= fullCoverRadius) {
                    return 1.0;
                }

                double maxPossibleRadius = baseRadius * CRYSTAL_RADIUS_MULTIPLIER * SPIKE_MAX_RADIUS_MULT;
                if (dist >= maxPossibleRadius) {
                    continue;
                }

                double radialT = Math.max(0.0, Math.min(1.0, (dist - fullCoverRadius) / (maxPossibleRadius - fullCoverRadius)));
                double dynamicSharpness = 0.8 + radialT * (SPIKE_TIP_SHARPNESS - 0.8);

                double angle = Math.atan2(dz, dx);
                double spikeMult = computeExplosionSpikeFactor(cx, cz, angle, dynamicSharpness);
                double effectiveRadius = baseRadius * CRYSTAL_RADIUS_MULTIPLIER * spikeMult;
                if (dist >= effectiveRadius) {
                    continue;
                }

                double spanRadius = Math.max(1.0, effectiveRadius - fullCoverRadius);
                double normalized = Math.max(0.0, (dist - fullCoverRadius) / spanRadius);
                double intensity = Math.pow(1.0 - Math.min(1.0, normalized), CRYSTAL_FALLOFF_EXP);

                combinedIntensity += intensity;
                if (combinedIntensity >= 1.0) {
                    return 1.0;
                }
            }
        }
        return combinedIntensity;
    }

    private static double computeExplosionSpikeFactor(int cellX, int cellZ, double angle, double sharpness) {
        int seed = posHash(cellX * 157 + 31, cellZ * 193 + 67);
        double phase1 = ((seed & 0xFFFF) / 65536.0) * Math.PI * 2.0;
        double phase2 = (((seed >>> 16) & 0xFFFF) / 65536.0) * Math.PI * 2.0;
        double phase3 = ((posHash(cellX * 79 + 7, cellZ * 83 + 13) & 0xFFFF) / 65536.0) * Math.PI * 2.0;

        double mainSpike = Math.pow(1.0 - Math.abs(Math.sin(angle * 3.5 + phase1)), sharpness);
        double subSpike = Math.pow(1.0 - Math.abs(Math.sin(angle * 6.5 + phase2)), sharpness * 1.15);
        double fineSpike = Math.pow(1.0 - Math.abs(Math.sin(angle * 11.0 + phase3)), sharpness * 1.3);

        double combined = Math.min(1.0, mainSpike * 0.90 + subSpike * 0.65 + fineSpike * 0.45);
        return SPIKE_MIN_RADIUS_MULT + combined * (SPIKE_MAX_RADIUS_MULT - SPIKE_MIN_RADIUS_MULT);
    }

    private static BlockState getHexFiberBundleBlock(
            int wx, int y, int wz,
            BlockState air,
            BiomeSource biomeSource,
            Climate.Sampler sampler
    ) {
        if (y >= StarfallDimensions.MAX_Y - 2) {
            return air;
        }

        int baseCellX = Math.floorDiv(wx, SPIRE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, SPIRE_CELL_SIZE);

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 41 + 13, cz * 67 + 23);
                if (((cellHash & 0xFFFF) / 65536.0) >= SPIRE_CELL_CHANCE) {
                    continue;
                }

                int margin = 24;
                int span = SPIRE_CELL_SIZE - margin * 2;
                double baseCenterX = cx * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                double baseCenterZ = cz * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                int sizeHash = posHash(cx * 97 + 5, cz * 53 + 19);
                double sizeRoll = (sizeHash & 0xFFFF) / 65536.0;
                double heightRoll = ((sizeHash >>> 16) & 0xFFFF) / 65536.0;

                double baseRadius = SPIRE_MIN_RADIUS + sizeRoll * (SPIRE_MAX_RADIUS - SPIRE_MIN_RADIUS);

                if (!isSpireAllowed(baseCenterX, baseCenterZ, baseRadius, biomeSource, sampler)) {
                    continue;
                }

                int totalHeight = SPIRE_MIN_HEIGHT + (int) (heightRoll * (SPIRE_MAX_HEIGHT - SPIRE_MIN_HEIGHT));
                int baseY = 0;

                double h = y - baseY;
                if (h < -14.0 || h > totalHeight) {
                    continue;
                }

                int tiltHash = posHash(cx * 131 + 29, cz * 71 + 43);
                double tiltAngle = ((tiltHash & 0xFFFF) / 65536.0) * Math.PI * 2.0;
                double tiltAmount = (((tiltHash >>> 16) & 0xFFFF) / 65536.0) * SPIRE_MAX_TILT;
                double tiltX = Math.cos(tiltAngle) * tiltAmount;
                double tiltZ = Math.sin(tiltAngle) * tiltAmount;

                double clampedH = Math.max(0.0, h);
                double dx = wx - (baseCenterX + tiltX * clampedH);
                double dz = wz - (baseCenterZ + tiltZ * clampedH);

                if (dx * dx + dz * dz > (baseRadius + HEX_FIBER_SCALE) * (baseRadius + HEX_FIBER_SCALE)) {
                    continue;
                }

                double faceAngle = ((posHash(cx * 19 + 7, cz * 23 + 11) & 0xFFFF) / 65536.0) * Math.PI;
                double cos = Math.cos(faceAngle);
                double sin = Math.sin(faceAngle);
                double rx = dx * cos - dz * sin;
                double rz = dx * sin + dz * cos;

                double fq = (Math.sqrt(3.0) / 3.0 * rx - 1.0 / 3.0 * rz) / HEX_FIBER_SCALE;
                double fr = (2.0 / 3.0 * rz) / HEX_FIBER_SCALE;
                double fs = -fq - fr;

                int q = (int) Math.round(fq);
                int r = (int) Math.round(fr);
                int s = (int) Math.round(fs);

                double qDiff = Math.abs(q - fq);
                double rDiff = Math.abs(r - fr);
                double sDiff = Math.abs(s - fs);

                if (qDiff > rDiff && qDiff > sDiff) {
                    q = -r - s;
                } else if (rDiff > sDiff) {
                    r = -q - s;
                }

                double hexCenterX = HEX_FIBER_SCALE * (Math.sqrt(3.0) * q + Math.sqrt(3.0) / 2.0 * r);
                double hexCenterZ = HEX_FIBER_SCALE * (1.5 * r);
                double fiberDist = Math.hypot(hexCenterX, hexCenterZ);

                if (fiberDist > baseRadius) {
                    continue;
                }

                int fiberHash = posHash(cx * 211 + q * 31, cz * 223 + r * 57);
                double normalizedDist = fiberDist / baseRadius;

                double skipRoll = (fiberHash & 0xFFFF) / 65536.0;
                if (normalizedDist > 0.74 && skipRoll < (normalizedDist - 0.74) * 1.6) {
                    continue;
                }

                double baseProfile = Math.pow(1.0 - normalizedDist, 0.35);
                double heightJitter = 0.58 + (((fiberHash >>> 8) & 0xFFFF) / 65536.0) * 0.62;
                int fiberTopHeight = (int) Math.min(totalHeight, totalHeight * baseProfile * heightJitter);

                if (h <= fiberTopHeight) {
                    double radialDistNorm = Math.hypot(dx, dz) / baseRadius;
                    if (radialDistNorm <= SPIRE_DEEP_CORE_MAX_NORM_DIST) {
                        int coreHash = posHash(wx * 17 + y * 31, wz * 29 - y * 13);
                        double coreRoll = (coreHash & 0xFFFF) / 65536.0;
                        double depthFactor = 1.0 - (radialDistNorm / SPIRE_DEEP_CORE_MAX_NORM_DIST);
                        if (coreRoll < SPIRE_DEEP_HIGH_PURITY_CHANCE * (0.45 + 0.55 * depthFactor)) {
                            return ModBlocks.HIGH_PURITY_DYNAMIC_MAGIC_CRYSTAL.get().defaultBlockState();
                        }
                    }

                    boolean isSurface = (normalizedDist >= SPIRE_SURFACE_MIN_NORM_DIST) || (h >= fiberTopHeight - 2);
                    if (isSurface && isSpireSurfaceCrack(cx, cz, dx, dz, h, baseRadius)) {
                        return ModBlocks.DYNAMIC_MAGIC_CRYSTAL.get().defaultBlockState();
                    }

                    return (h >= fiberTopHeight - 2) ? POLISHED_BASALT_VERTICAL : BASALT_VERTICAL;
                }
            }
        }
        return air;
    }

    private static boolean isSpireAllowed(
            double centerX, double centerZ, double baseRadius,
            BiomeSource biomeSource, Climate.Sampler sampler
    ) {
        if (biomeSource == null || sampler == null) {
            return true;
        }
        int cx = (int) Math.round(centerX);
        int cz = (int) Math.round(centerZ);
        if (!isScorchingSpires(cx, cz, biomeSource, sampler)) {
            return false;
        }

        double margin = baseRadius + SPIRE_BORDER_EXTRA_MARGIN;
        for (int i = 0; i < 8; i++) {
            double angle = i * (Math.PI / 4.0);
            int sx = (int) Math.round(centerX + Math.cos(angle) * margin);
            int sz = (int) Math.round(centerZ + Math.sin(angle) * margin);
            if (!isScorchingSpires(sx, sz, biomeSource, sampler)) {
                return false;
            }
        }
        return true;
    }

    private static double computeInteriorFactor(
            int wx, int wz, int radius,
            BiomeSource biomeSource, Climate.Sampler sampler
    ) {
        if (biomeSource == null || sampler == null) {
            return 1.0;
        }

        int matches = 0;
        int total = 16;
        for (int ring = 1; ring <= 2; ring++) {
            double r = radius * (ring * 0.5);
            for (int i = 0; i < 8; i++) {
                double angle = i * (Math.PI / 4.0);
                int sx = (int) Math.round(wx + Math.cos(angle) * r);
                int sz = (int) Math.round(wz + Math.sin(angle) * r);
                if (isScorchingSpires(sx, sz, biomeSource, sampler)) {
                    matches++;
                }
            }
        }
        return matches / (double) total;
    }

    private static boolean isScorchingSpires(int wx, int wz, BiomeSource biomeSource, Climate.Sampler sampler) {
        Holder<Biome> biome = biomeSource.getNoiseBiome(
                QuartPos.fromBlock(wx),
                QuartPos.fromBlock(0),
                QuartPos.fromBlock(wz),
                sampler
        );
        return biome.is(SCORCHING_SPIRES_KEY);
    }

    private static double smoothstep(double t) {
        double c = Math.max(0.0, Math.min(1.0, t));
        return c * c * (3.0 - 2.0 * c);
    }

    @Override
    public String getDebugName() {
        return "Scorching Spires";
    }

    private static int posHash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        return h ^ (h >> 16);
    }
}