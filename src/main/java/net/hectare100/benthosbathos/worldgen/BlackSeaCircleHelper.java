package net.hectare100.benthosbathos.worldgen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import javax.annotation.Nullable;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class BlackSeaCircleHelper {

    // 約3km四方（3072×3072ブロック）ごとに低確率判定
    public static final int CELL_SIZE = 3072;
    // 一度発生した際の巨大黒海の基準半径（直径 約1,840ブロック）
    public static final double BASIN_BASE_RADIUS = 920.0;
    // 低確率（28%）で巨大黒海が成立
    private static final double SPAWN_PROBABILITY = 0.28;
    // 海・海岸を侵食しないための大陸性下限（これ以上なら陸地側として強力に侵食）
    private static final double INLAND_EROSION_MIN_C = -0.15;

    private static volatile long activeWorldSeed = 0L;
    private static volatile boolean hasServerSeed = false;
    private static volatile long lastLoggedSeed = Long.MIN_VALUE;

    public record SinkholeOrigin(
            int centerX,
            int centerZ,
            double sinkholeRadius,
            long seed,
            boolean confirmedInBlackSea
    ) {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        long seed = event.getServer().getWorldData().worldGenOptions().seed();
        activeWorldSeed = seed;
        hasServerSeed = true;
        syncWorldSeed(seed);
    }

    public static void syncWorldSeed(long worldSeed) {
        activeWorldSeed = worldSeed;
        hasServerSeed = true;
        if (lastLoggedSeed != worldSeed) {
            lastLoggedSeed = worldSeed;
            BenthosBathos.LOGGER.info("[BenthosBathos] Synced world seed for Black Sea & Sinkholes: {}", worldSeed);
        }
    }

    /**
     * MultiNoiseBiomeSourceMixin から呼び出され、低確率かつ強力な浸食率で巨大黒海バイオームを形成する。
     */
    public static Holder<Biome> resolveBiome(int quartX, int quartY, int quartZ,
                                             Climate.Sampler sampler,
                                             Holder<Biome> blackSea,
                                             Holder<Biome> original) {
        if (blackSea == null || original == null) {
            return original;
        }

        int blockX = quartX << 2;
        int blockZ = quartZ << 2;

        // 海・海岸バイオームには侵入せず、陸地側（平地・森林・山岳・雪原など）だけを強力に侵食する
        double continentalness = sampleContinentalness(sampler, blockX, blockZ);
        if (continentalness < INLAND_EROSION_MIN_C) {
            return original;
        }

        long seed = hasServerSeed ? activeWorldSeed : deriveFallbackSeed(sampler);
        double signedDist = getSignedDistanceFromEdge(blockX + 0.5, blockZ + 0.5, seed, sampler);

        if (signedDist >= 0.0) {
            return blackSea;
        }
        return original;
    }

    /**
     * バイオーム外縁からの符号付き距離を返す（内側が正、外側が負）。
     * 強力な浸食スパイクとフラクタルノイズにより、周辺バイオームへ最大 +260m 突き刺さる。
     */
    public static double getSignedDistanceFromEdge(double wx, double wz, long worldSeed, @Nullable Climate.Sampler sampler) {
        int baseCellX = Math.floorDiv((int) Math.floor(wx), CELL_SIZE);
        int baseCellZ = Math.floorDiv((int) Math.floor(wz), CELL_SIZE);

        double maxSignedDist = -10000.0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CellBasinPlan plan = computeCellBasinPlan(baseCellX + dx, baseCellZ + dz, worldSeed, sampler);
                if (!plan.active) {
                    continue;
                }

                double relX = wx - plan.centerX;
                double relZ = wz - plan.centerZ;
                double dist = Math.hypot(relX, relZ);
                double angle = Math.atan2(relZ, relX);

                double effectiveRadius = computeErosiveBoundaryRadius(wx, wz, angle, plan.cellSeed);
                double signedDist = effectiveRadius - dist;
                if (signedDist > maxSignedDist) {
                    maxSignedDist = signedDist;
                }
            }
        }

        return maxSignedDist;
    }

    private static double computeErosiveBoundaryRadius(double wx, double wz, double angle, long cellSeed) {
        double p1 = (cellSeed & 0xFFFF) * 0.0013;
        double p2 = ((cellSeed >> 16) & 0xFFFF) * 0.0021;
        double p3 = ((cellSeed >> 32) & 0xFFFF) * 0.0037;

        double arm1 = Math.pow(sharpTriangleWave(angle * 5.0 + p1), 2.4) * 145.0;
        double arm2 = Math.pow(sharpTriangleWave(angle * 11.0 - p2), 3.0) * 85.0;
        double arm3 = Math.pow(sharpTriangleWave(angle * 23.0 + p3), 3.6) * 45.0;

        double n1 = valueNoise2D(wx * 0.0035, wz * 0.0035, cellSeed + 101L) * 75.0;
        double n2 = valueNoise2D(wx * 0.0110, wz * 0.0110, cellSeed + 211L) * 32.0;

        return BASIN_BASE_RADIUS - 35.0 + arm1 + arm2 + arm3 + n1 + n2;
    }

    public static SinkholeOrigin findSinkholeInCell(int cellX, int cellZ, long worldSeed,
                                                    BiomeSource biomeSource, Climate.Sampler sampler) {
        CellBasinPlan plan = computeCellBasinPlan(cellX, cellZ, worldSeed, sampler);
        return new SinkholeOrigin(
                plan.centerX,
                plan.centerZ,
                plan.sinkholeRadius,
                plan.cellSeed,
                plan.active
        );
    }

    @Nullable
    public static SinkholeOrigin findNearestSinkhole(int wx, int wz, long worldSeed,
                                                     BiomeSource biomeSource, Climate.Sampler sampler) {
        int centerCellX = Math.floorDiv(wx, CELL_SIZE);
        int centerCellZ = Math.floorDiv(wz, CELL_SIZE);

        SinkholeOrigin nearest = null;
        double minDistSq = Double.MAX_VALUE;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                SinkholeOrigin candidate = findSinkholeInCell(
                        centerCellX + dx, centerCellZ + dz, worldSeed, biomeSource, sampler
                );
                if (!candidate.confirmedInBlackSea()) {
                    continue;
                }
                double distX = wx - candidate.centerX();
                double distZ = wz - candidate.centerZ();
                double distSq = distX * distX + distZ * distZ;
                if (distSq < minDistSq) {
                    minDistSq = distSq;
                    nearest = candidate;
                }
            }
        }

        return nearest;
    }

    public static boolean isBlackSeaAt(BiomeSource biomeSource, Climate.Sampler sampler, int wx, int wz) {
        Holder<Biome> biome = biomeSource.getNoiseBiome(wx >> 2, 16, wz >> 2, sampler);
        return biome.is(ModBiomes.BLACK_SEA);
    }

    // =========================================================================
    // 内部ヘルパー
    // =========================================================================

    private record CellBasinPlan(
            int centerX,
            int centerZ,
            double sinkholeRadius,
            long cellSeed,
            boolean active
    ) {}

    private static CellBasinPlan computeCellBasinPlan(int cellX, int cellZ, long worldSeed, @Nullable Climate.Sampler sampler) {
        long cellSeed = worldSeed ^ ((long) cellX * 341873128712L) ^ ((long) cellZ * 132897987541L);
        double sinkholeRadius = 28.0 + (hash01(cellSeed + 19L) * 2.0 - 1.0) * 3.5;

        int centerX = cellX * CELL_SIZE + (CELL_SIZE / 2) + (int) ((hash01(cellSeed + 7L) - 0.5) * 420.0);
        int centerZ = cellZ * CELL_SIZE + (CELL_SIZE / 2) + (int) ((hash01(cellSeed + 13L) - 0.5) * 420.0);

        boolean spawnRoll = hash01(cellSeed + 3L) < SPAWN_PROBABILITY;
        if (!spawnRoll) {
            return new CellBasinPlan(centerX, centerZ, sinkholeRadius, cellSeed, false);
        }

        boolean validAnchor = (sampler == null) || (sampleContinentalness(sampler, centerX, centerZ) >= -0.05);
        return new CellBasinPlan(centerX, centerZ, sinkholeRadius, cellSeed, validAnchor);
    }

    private static double sampleContinentalness(Climate.Sampler sampler, int wx, int wz) {
        return sampler.continentalness().compute(new DensityFunction.SinglePointContext(wx, 64, wz));
    }

    private static long deriveFallbackSeed(Climate.Sampler sampler) {
        double t = sampler.temperature().compute(new DensityFunction.SinglePointContext(0, 64, 0));
        double c = sampler.continentalness().compute(new DensityFunction.SinglePointContext(1024, 64, -1024));
        return Double.doubleToLongBits(t * 1000003.0 + c * 9176.0);
    }

    private static double sharpTriangleWave(double x) {
        double norm = x / (Math.PI * 2.0);
        double frac = norm - Math.floor(norm);
        return 1.0 - Math.abs(frac * 2.0 - 1.0);
    }

    private static double valueNoise2D(double x, double z, long seed) {
        int x0 = Mth.floor(x);
        int z0 = Mth.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);

        double n00 = hash01(seed ^ (x0 * 374761393L) ^ (z0 * 668265263L)) * 2.0 - 1.0;
        double n10 = hash01(seed ^ ((x0 + 1) * 374761393L) ^ (z0 * 668265263L)) * 2.0 - 1.0;
        double n01 = hash01(seed ^ (x0 * 374761393L) ^ ((z0 + 1) * 668265263L)) * 2.0 - 1.0;
        double n11 = hash01(seed ^ ((x0 + 1) * 374761393L) ^ ((z0 + 1) * 668265263L)) * 2.0 - 1.0;

        return Mth.lerp(v, Mth.lerp(u, n00, n10), Mth.lerp(u, n01, n11));
    }

    private static double hash01(long seed) {
        long h = seed * 6364136223846793005L + 1442695040888963407L;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return ((h >>> 11) & 0x1FFFFFFFFFFFFFL) / (double) (1L << 53);
    }
}