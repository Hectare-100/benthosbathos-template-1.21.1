package net.hectare100.benthosbathos.worldgen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class BlackSeaExpansionHelper {

    public static final double MACRO_CELL_SIZE = 3200.0;
    public static final double CIRCLE_RADIUS = 1100.0;
    private static final double MAX_EFFECTIVE_RADIUS = CIRCLE_RADIUS + 115.0;
    private static final double SPAWN_PROBABILITY = 0.35;

    private static volatile long currentWorldSeed = 0L;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        currentWorldSeed = event.getServer().getWorldData().worldGenOptions().seed();
        BlackSeaAbyssFeature.clearCachesForNewWorld(currentWorldSeed);
        BenthosBathos.LOGGER.info("[BenthosBathos-Debug] World seed captured: {}", currentWorldSeed);
    }

    public static long getCurrentWorldSeed() {
        return currentWorldSeed;
    }

    public static Holder<Biome> resolveExpandedBiome(
            int quartX, int quartY, int quartZ,
            Holder<Biome> blackSeaHolder,
            Holder<Biome> original
    ) {
        long seed = currentWorldSeed;

        double blockX = quartX << 2;
        double blockZ = quartZ << 2;

        int cellX = Mth.floor(blockX / MACRO_CELL_SIZE);
        int cellZ = Mth.floor(blockZ / MACRO_CELL_SIZE);

        if (!hasBlackSeaCircle(cellX, cellZ, seed)) {
            return original;
        }

        double centerX = getCircleCenterX(cellX, cellZ, seed);
        double centerZ = getCircleCenterZ(cellX, cellZ, seed);

        double dx = blockX - centerX;
        double dz = blockZ - centerZ;

        // 境界ボックス外ならノイズ計算と平方根をスキップ
        if (Math.abs(dx) > MAX_EFFECTIVE_RADIUS || Math.abs(dz) > MAX_EFFECTIVE_RADIUS) {
            return original;
        }

        double effectiveRadius = getEffectiveRadiusAt(blockX, blockZ, seed);
        if (dx * dx + dz * dz <= effectiveRadius * effectiveRadius) {
            return blackSeaHolder;
        }

        return original;
    }

    public static double getEffectiveRadiusAt(double blockX, double blockZ, long seed) {
        double n1 = valueNoise2D(blockX * 0.0022, blockZ * 0.0022, seed + 7043L) * 80.0;
        double n2 = valueNoise2D(blockX * 0.0065, blockZ * 0.0065, seed + 7057L) * 30.0;
        return CIRCLE_RADIUS + n1 + n2;
    }

    public static boolean hasBlackSeaCircle(int cellX, int cellZ, long seed) {
        if (cellX == 0 && cellZ == 0) {
            return true;
        }
        return hash01(cellX, cellZ, seed + 7001L) < SPAWN_PROBABILITY;
    }

    public static double getCircleCenterX(int cellX, int cellZ, long seed) {
        double offset = (hash01(cellX, cellZ, seed + 7013L) - 0.5) * 650.0;
        return (cellX + 0.5) * MACRO_CELL_SIZE + offset;
    }

    public static double getCircleCenterZ(int cellX, int cellZ, long seed) {
        double offset = (hash01(cellX, cellZ, seed + 7027L) - 0.5) * 650.0;
        return (cellZ + 0.5) * MACRO_CELL_SIZE + offset;
    }

    private static double valueNoise2D(double x, double z, long seed) {
        int x0 = Mth.floor(x);
        int z0 = Mth.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);

        double n00 = hash01(x0, z0, seed) * 2.0 - 1.0;
        double n10 = hash01(x0 + 1, z0, seed) * 2.0 - 1.0;
        double n01 = hash01(x0, z0 + 1, seed) * 2.0 - 1.0;
        double n11 = hash01(x0 + 1, z0 + 1, seed) * 2.0 - 1.0;

        return Mth.lerp(v, Mth.lerp(u, n00, n10), Mth.lerp(u, n01, n11));
    }

    private static double hash01(int x, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return (((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x100000000L);
    }
}