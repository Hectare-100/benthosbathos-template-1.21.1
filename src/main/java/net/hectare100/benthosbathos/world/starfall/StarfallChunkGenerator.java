package net.hectare100.benthosbathos.world.starfall;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.world.starfall.biomegen.AzureHillsGenerator;
import net.hectare100.benthosbathos.world.starfall.biomegen.ScorchingSpiresGenerator;
import net.hectare100.benthosbathos.world.starfall.biomegen.StarfallBiomeGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 星卸し（Starfall）ディメンション用チャンクジェネレーター。
 * - 全バイオーム境界は共通の基準波（baseWaveY）へ滑らかに収束する
 * - 8x8グリッド上で計算した境界係数をバイリニア補間することで、4x4バイオームグリッドのギザギザを除去
 */
public class StarfallChunkGenerator extends ChunkGenerator {

    public static final MapCodec<StarfallChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, StarfallChunkGenerator::new)
    );

    // 各バイオームジェネレーターから参照される基準Y座標
    public static final int CEILING_MIN_Y = 144;
    public static final int OPEN_SKY_MIN_Y = 48;
    public static final int GROUND_MIN_Y = -16;

    // バイオーム境界で使う共通の波（全バイオームが境界でこの高さへ収束する）
    private static final double BASE_WAVE_CENTER_Y = 4.0;
    private static final double BASE_WAVE_MACRO_AMP = 10.0;
    private static final double BASE_WAVE_MICRO_AMP = 4.0;

    // バイリニア補間用のグリッド間隔（16の約数にすることでチャンク境界と完全に一致させる）
    private static final int BLEND_GRID_STEP = 8;
    /** 境界からこの半径以内は完全に共通波（t = 0.0）とする安全帯 */
    private static final int BORDER_CLEAR_RADIUS = 16;
    /** 安全帯の外側で固有地形へ立ち上げる遷移リングの半径 */
    private static final int[] BORDER_RAMP_RADII = {28, 40, 52};

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();

    private final SimplexNoise baseNoise;
    private final SimplexNoise detailNoise;
    private final SimplexNoise caveNoise;

    // バイオーム別生成メカニズム（追加時はここへ1行足す）
    private final StarfallBiomeGenerator defaultGenerator = new AzureHillsGenerator();
    private final Map<ResourceKey<Biome>, StarfallBiomeGenerator> biomeGenerators = Map.of(
            biomeKey("azure_hills"), defaultGenerator,
            biomeKey("scorching_spires"), new ScorchingSpiresGenerator()
    );

    public StarfallChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.baseNoise = new SimplexNoise(RandomSource.create(42019L));
        this.detailNoise = new SimplexNoise(RandomSource.create(91827L));
        this.caveNoise = new SimplexNoise(RandomSource.create(73513L));
    }

    private static ResourceKey<Biome> biomeKey(String path) {
        return ResourceKey.create(
                Registries.BIOME,
                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, path)
        );
    }

    private StarfallBiomeGenerator resolveBiomeGenerator(Holder<Biome> biome) {
        if (biome == null) {
            return defaultGenerator;
        }
        return biome.unwrapKey()
                .map(biomeGenerators::get)
                .orElse(defaultGenerator);
    }

    private StarfallBiomeGenerator resolveBiomeGenerator(int wx, int wz, RandomState randomState) {
        if (randomState != null) {
            Holder<Biome> biome = this.biomeSource.getNoiseBiome(
                    QuartPos.fromBlock(wx),
                    QuartPos.fromBlock(0),
                    QuartPos.fromBlock(wz),
                    randomState.sampler()
            );
            return resolveBiomeGenerator(biome);
        }
        return defaultGenerator;
    }

    /**
     * 全バイオーム共通の基準高度（滑らかな波）。
     */
    private static double computeBaseWaveY(double macro, double micro) {
        return BASE_WAVE_CENTER_Y + macro * BASE_WAVE_MACRO_AMP + micro * BASE_WAVE_MICRO_AMP;
    }

    /**
     * 8x8グリッド交点における「バイオーム内部度（0.0 = 境界〜安全帯, 1.0 = 十分内側）」を返す。
     */
    private double computeCornerInteriorFactor(int gx, int gz, Climate.Sampler sampler) {
        if (sampler == null) {
            return 1.0;
        }
        Holder<Biome> centerBiome = this.biomeSource.getNoiseBiome(
                QuartPos.fromBlock(gx),
                QuartPos.fromBlock(0),
                QuartPos.fromBlock(gz),
                sampler
        );

        // 1. 安全帯（中心 + 半径8・16の8方向）に1点でも別バイオームがあれば完全に共通波（0.0）
        int[] clearRadii = {8, BORDER_CLEAR_RADIUS};
        for (int r : clearRadii) {
            for (int i = 0; i < 8; i++) {
                double angle = i * (Math.PI / 4.0);
                int sx = (int) Math.round(gx + Math.cos(angle) * r);
                int sz = (int) Math.round(gz + Math.sin(angle) * r);
                Holder<Biome> sample = this.biomeSource.getNoiseBiome(
                        QuartPos.fromBlock(sx),
                        QuartPos.fromBlock(0),
                        QuartPos.fromBlock(sz),
                        sampler
                );
                if (!sample.equals(centerBiome)) {
                    return 0.0;
                }
            }
        }

        // 2. 遷移帯（半径28・40・52の各8方向）の一致率を滑らかに立ち上げる
        int matches = 0;
        int total = BORDER_RAMP_RADII.length * 8;
        for (int r : BORDER_RAMP_RADII) {
            for (int i = 0; i < 8; i++) {
                double angle = i * (Math.PI / 4.0);
                int sx = (int) Math.round(gx + Math.cos(angle) * r);
                int sz = (int) Math.round(gz + Math.sin(angle) * r);
                Holder<Biome> sample = this.biomeSource.getNoiseBiome(
                        QuartPos.fromBlock(sx),
                        QuartPos.fromBlock(0),
                        QuartPos.fromBlock(sz),
                        sampler
                );
                if (sample.equals(centerBiome)) {
                    matches++;
                }
            }
        }
        return smoothstep(matches / (double) total);
    }

    private static double bilerp(double c00, double c10, double c01, double c11, double fx, double fz) {
        double x0 = c00 + (c10 - c00) * fx;
        double x1 = c01 + (c11 - c01) * fx;
        return x0 + (x1 - x0) * fz;
    }

    private static double smoothstep(double t) {
        double c = Math.max(0.0, Math.min(1.0, t));
        return c * c * (3.0 - 2.0 * c);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender,
            RandomState randomState,
            StructureManager structureManager,
            ChunkAccess chunk
    ) {
        int chunkMinX = chunk.getPos().getMinBlockX();
        int chunkMinZ = chunk.getPos().getMinBlockZ();
        int minY = Math.max(chunk.getMinBuildHeight(), StarfallDimensions.MIN_Y);
        int maxY = Math.min(chunk.getMaxBuildHeight() - 1, StarfallDimensions.MAX_Y);
        Climate.Sampler sampler = (randomState != null) ? randomState.sampler() : null;

        // チャンク内の 8x8 グリッド交点（3x3 = 9点）で境界係数を事前計算
        int gridNodes = (16 / BLEND_GRID_STEP) + 1;
        double[][] cornerFactors = new double[gridNodes][gridNodes];
        for (int gx = 0; gx < gridNodes; gx++) {
            for (int gz = 0; gz < gridNodes; gz++) {
                cornerFactors[gx][gz] = computeCornerInteriorFactor(
                        chunkMinX + gx * BLEND_GRID_STEP,
                        chunkMinZ + gz * BLEND_GRID_STEP,
                        sampler
                );
            }
        }

        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            int wx = chunkMinX + lx;
            int cellX = lx / BLEND_GRID_STEP;
            double fx = (lx % BLEND_GRID_STEP) / (double) BLEND_GRID_STEP;

            for (int lz = 0; lz < 16; lz++) {
                int wz = chunkMinZ + lz;
                int cellZ = lz / BLEND_GRID_STEP;
                double fz = (lz % BLEND_GRID_STEP) / (double) BLEND_GRID_STEP;

                // バイリニア補間された連続的なブレンド係数（0.0〜1.0）
                double blendT = bilerp(
                        cornerFactors[cellX][cellZ],
                        cornerFactors[cellX + 1][cellZ],
                        cornerFactors[cellX][cellZ + 1],
                        cornerFactors[cellX + 1][cellZ + 1],
                        fx, fz
                );

                Holder<Biome> currentBiome = (sampler != null)
                        ? this.biomeSource.getNoiseBiome(
                        QuartPos.fromBlock(wx),
                        QuartPos.fromBlock(0),
                        QuartPos.fromBlock(wz),
                        sampler
                )
                        : null;

                StarfallBiomeGenerator biomeGen = resolveBiomeGenerator(currentBiome);

                double macro = baseNoise.getValue(wx * 0.005, wz * 0.005);
                double micro = detailNoise.getValue(wx * 0.022, wz * 0.022);

                int groundTopY;
                if (blendT <= 0.0) {
                    // 安全帯の中は計算コストを省きつつ 100% 共通波にする
                    groundTopY = (int) Math.round(computeBaseWaveY(macro, micro));
                } else {
                    int rawBiomeTopY;
                    if (biomeGen instanceof ScorchingSpiresGenerator spiresGen && sampler != null) {
                        rawBiomeTopY = spiresGen.getGroundTopYWithBiome(wx, wz, this.biomeSource, sampler);
                    } else {
                        rawBiomeTopY = biomeGen.getGroundTopY(wx, wz, macro, micro);
                    }

                    if (blendT >= 1.0) {
                        groundTopY = rawBiomeTopY;
                    } else {
                        double baseWaveY = computeBaseWaveY(macro, micro);
                        groundTopY = (int) Math.round(baseWaveY + (rawBiomeTopY - baseWaveY) * blendT);
                    }
                }

                boolean previousWasAir = true;

                for (int y = maxY; y >= minY; y--) {
                    BlockState state;

                    if (y <= StarfallDimensions.MIN_Y + 1) {
                        state = BEDROCK;
                    } else if (y >= OPEN_SKY_MIN_Y) {
                        if (biomeGen instanceof ScorchingSpiresGenerator spiresGen && sampler != null) {
                            state = spiresGen.getOpenSkyBlockWithBiome(
                                    wx, y, wz, this.biomeSource, sampler, AIR
                            );
                        } else {
                            state = biomeGen.getOpenSkyBlock(wx, y, wz, previousWasAir, macro, micro, caveNoise, AIR);
                        }
                    } else if (y >= GROUND_MIN_Y) {
                        if (biomeGen instanceof ScorchingSpiresGenerator spiresGen && sampler != null) {
                            state = spiresGen.getGroundBlockWithBiome(
                                    wx, y, wz, groundTopY, micro, AIR, this.biomeSource, sampler
                            );
                        } else {
                            state = biomeGen.getGroundBlock(wx, y, wz, groundTopY, false, previousWasAir, macro, micro, AIR);
                        }
                    } else {
                        state = biomeGen.getUndergroundBlock(wx, y, wz, false, macro, micro, caveNoise, detailNoise, AIR);
                    }

                    if (state != AIR) {
                        worldPos.set(wx, y, wz);
                        chunk.setBlockState(worldPos, state, false);
                        oceanFloor.update(lx, y, lz, state);
                        worldSurface.update(lx, y, lz, state);
                        previousWasAir = false;
                    } else {
                        previousWasAir = true;
                    }
                }

                // 列単位の装飾（結晶クラスタや静的魔性堆積物・燃え殻の残渣など）
                if (biomeGen instanceof ScorchingSpiresGenerator spiresGen && sampler != null) {
                    spiresGen.decorateColumnWithBiome(
                            chunk, worldPos, oceanFloor, worldSurface,
                            lx, lz, wx, wz, groundTopY, false, micro, detailNoise,
                            this.biomeSource, sampler
                    );
                } else {
                    biomeGen.decorateColumn(
                            chunk, worldPos, oceanFloor, worldSurface,
                            lx, lz, wx, wz, groundTopY, false, micro, detailNoise
                    );
                }
            }
        }

        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void applyCarvers(
            WorldGenRegion level, long seed, RandomState random, BiomeManager biomeManager,
            StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step
    ) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getGenDepth() {
        return StarfallDimensions.HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return StarfallDimensions.DEFAULT_SPAWN_Y;
    }

    @Override
    public int getMinY() {
        return StarfallDimensions.MIN_Y;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor height, RandomState random) {
        return StarfallDimensions.DEFAULT_SPAWN_Y;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        BlockState[] states = new BlockState[height.getHeight()];
        for (int i = 0; i < states.length; i++) {
            states[i] = AIR;
        }
        return new NoiseColumn(height.getMinBuildHeight(), states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        int y = pos.getY();
        String zone = (y >= CEILING_MIN_Y) ? "Ceiling"
                : (y >= OPEN_SKY_MIN_Y) ? "Open Sky"
                : (y >= GROUND_MIN_Y) ? "Ground"
                : "Underground";
        StarfallBiomeGenerator gen = resolveBiomeGenerator(pos.getX(), pos.getZ(), random);
        info.add(String.format("Starfall Zone: %s | Gen: %s (Y: %d)", zone, gen.getDebugName(), y));
    }
}