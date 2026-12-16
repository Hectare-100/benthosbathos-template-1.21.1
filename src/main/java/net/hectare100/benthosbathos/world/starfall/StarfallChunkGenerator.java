package net.hectare100.benthosbathos.world.starfall;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.util.RandomSource;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class StarfallChunkGenerator extends ChunkGenerator {

    public static final MapCodec<StarfallChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
                    Codec.STRING.optionalFieldOf("zone", "center").forGetter(gen -> gen.zone)
            ).apply(instance, StarfallChunkGenerator::new)
    );

    // ブロックステートを静的キャッシュしてGC負荷をゼロにする
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState UPPER_STONE = Blocks.END_STONE.defaultBlockState();
    private static final BlockState SURFACE_BLOCK = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState SUBSURFACE_BLOCK = Blocks.TUFF.defaultBlockState();
    private static final BlockState PILLAR_BLOCK = Blocks.BASALT.defaultBlockState();
    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState STAR_LIGHT = Blocks.SEA_LANTERN.defaultBlockState();

    private final String zone;
    private final ResourceKey<Level> dimensionKey;
    private final SimplexNoise baseNoise;
    private final SimplexNoise detailNoise;
    private final SimplexNoise caveNoise;

    public StarfallChunkGenerator(BiomeSource biomeSource, String zone) {
        super(biomeSource);
        this.zone = zone;
        this.dimensionKey = switch (zone) {
            case "upper" -> StarfallDimensions.STARFALL_UPPER;
            case "lower" -> StarfallDimensions.STARFALL_LOWER;
            default -> StarfallDimensions.STARFALL;
        };
        // 固定シードベースの軽量シンプレックスノイズ（メモリ消費数KBのみ）
        this.baseNoise = new SimplexNoise(RandomSource.create(42019L));
        this.detailNoise = new SimplexNoise(RandomSource.create(91827L));
        this.caveNoise = new SimplexNoise(RandomSource.create(73513L));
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
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight();

        // チャンク内の2Dノイズ値（16x16 = 256要素）だけを事前計算して使い回す
        double[] macroField = new double[256];
        double[] microField = new double[256];
        for (int lx = 0; lx < 16; lx++) {
            double wx = chunkMinX + lx;
            for (int lz = 0; lz < 16; lz++) {
                double wz = chunkMinZ + lz;
                int idx = (lx << 4) | lz;
                macroField[idx] = baseNoise.getValue(wx * 0.006, wz * 0.006);
                microField[idx] = detailNoise.getValue(wx * 0.025, wz * 0.025);
            }
        }

        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            int wx = chunkMinX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = chunkMinZ + lz;
                int idx = (lx << 4) | lz;
                double macro = macroField[idx];
                double micro = microField[idx];

                // 複数層を貫く巨大貫通空洞（垂直シャフト）の判定
                boolean isVerticalShaft = Math.abs(macro) < 0.035 && micro > 0.25;

                boolean previousWasAir = true;

                for (int y = maxY - 1; y >= minY; y--) {
                    int layer = StarfallLayers.getLayerIndex(dimensionKey, y);
                    double density = computeLayerDensity(layer, wx, y, wz, macro, micro, isVerticalShaft);

                    // 隣接層との遷移領域（上下12ブロック）で密度を滑らかにブレンド
                    double blend = StarfallLayers.getBoundaryBlendFactor(dimensionKey, y);
                    if (blend > 0.0) {
                        int neighborLayer = (y >= StarfallLayers.getLayerCenterY(layer)) ? layer + 1 : layer - 1;
                        double neighborDensity = computeLayerDensity(neighborLayer, wx, y, wz, macro, micro, isVerticalShaft);
                        density = Mth.lerp(blend, density, neighborDensity);
                    }

                    if (density > 0.0) {
                        BlockState state = pickBlockForLayer(layer, previousWasAir, density);
                        mutablePos.set(lx, y, lz);
                        chunk.setBlockState(mutablePos, state, false);
                        oceanFloor.update(lx, y, lz, state);
                        worldSurface.update(lx, y, lz, state);
                        previousWasAir = false;
                    } else {
                        previousWasAir = true;
                    }
                }
            }
        }

        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * 各層（-7 ～ +7）の地形プロファイルに応じた3D密度を計算する
     */
    private double computeLayerDensity(
            int layer, int wx, int y, int wz,
            double macro, double micro, boolean isVerticalShaft
    ) {
        if (isVerticalShaft) {
            return -1.0;
        }

        int layerMinY = StarfallLayers.getLayerMinY(layer);
        // 層内での相対高度（0.0 = 層の下端 ～ 1.0 = 層の上端）
        double relY = (double) (y - layerMinY) / StarfallLayers.LAYER_HEIGHT;

        return switch (layer) {
            // +7: 上端終端領域（希薄な星屑の結晶島）
            case 7 -> {
                double distFromMid = Math.abs(relY - 0.5);
                yield (macro * 0.6 + micro * 0.4) - (distFromMid * 1.8) - 0.15;
            }
            // +6, +5: 浮遊構造体型（大小の浮遊岩盤）
            case 6, 5 -> {
                double n3d = caveNoise.getValue(wx * 0.018, y * 0.035, wz * 0.018);
                double shell = 1.0 - Math.abs(relY - 0.52) * 2.4;
                yield n3d + shell * 0.55 - 0.22;
            }
            // +4, +3: 曲面台地型（うねる棚状の大地）
            case 4, 3 -> {
                double waveHeight = 0.35 + (macro * 0.25) + (micro * 0.12);
                yield (waveHeight - relY) * 2.2;
            }
            // +2, +1: 立体地形連結型（上下に絡み合うアーチ・空洞群）
            case 2, 1 -> {
                double n3d = caveNoise.getValue(wx * 0.022, y * 0.028, wz * 0.022);
                double floorBias = (0.25 - relY) * 0.8;
                yield n3d + floorBias + macro * 0.25;
            }
            // 0層（基準層）: 連続地表型（ポータル到達時の安定した大地・山岳・谷）
            case 0 -> {
                double terrainHeight = 0.42 + (macro * 0.22) + (micro * 0.08);
                yield (terrainHeight - relY) * 2.5;
            }
            // -1, -2: 曲面台地 ＋ 立体連結型（重層的な洞窟台地）
            case -1, -2 -> {
                double n3d = caveNoise.getValue(wx * 0.02, y * 0.03, wz * 0.02);
                double terrace = Math.sin(relY * Math.PI * 2.0) * 0.25;
                yield n3d + terrace + macro * 0.3;
            }
            // -3, -4: 柱状断崖型（巨大な石柱と深い縦穴空洞）
            case -3, -4 -> {
                double pillar = Math.abs(detailNoise.getValue(wx * 0.04, wz * 0.04));
                double floor = (0.18 - relY) * 2.0;
                yield Math.max(floor, (0.22 - pillar) * 2.5 + macro * 0.2);
            }
            // -5, -6: 深淵断崖・浮遊岩塊型
            case -5, -6 -> {
                double n3d = caveNoise.getValue(wx * 0.016, y * 0.024, wz * 0.016);
                yield n3d - 0.15 + macro * 0.25;
            }
            // -7: 下端終端領域（奈落の底の岩盤とわずかな足場）
            default -> {
                if (relY < 0.08) return 1.0; // 最下部の岩盤床
                double spire = detailNoise.getValue(wx * 0.05, wz * 0.05);
                yield (spire - relY * 1.4) - 0.1;
            }
        };
    }

    /**
     * 層と地表判定に応じた軽量ブロック選択
     */
    private BlockState pickBlockForLayer(int layer, boolean isTopSurface, double density) {
        if (layer >= 5) {
            if (isTopSurface && density < 0.08) return STAR_LIGHT;
            return UPPER_STONE;
        }
        if (layer == 0) {
            if (isTopSurface) return SURFACE_BLOCK;
            if (density < 0.25) return SUBSURFACE_BLOCK;
            return STONE;
        }
        if (layer <= -5) {
            return ABYSS_BLOCK;
        }
        if (layer <= -3) {
            return PILLAR_BLOCK;
        }
        return isTopSurface ? SUBSURFACE_BLOCK : STONE;
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {
        // fillFromNoise 内で地表ブロックまで確定しているため追加のサーフェス処理は不要（高速化）
    }

    @Override
    public void applyCarvers(
            WorldGenRegion level, long seed, RandomState random, BiomeManager biomeManager,
            StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step
    ) {
        // バニラの洞窟カーバーを無効化してメモリ・生成時間を節約
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getGenDepth() {
        return StarfallLayers.TOTAL_HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return StarfallDimensions.DEFAULT_SPAWN_Y;
    }

    @Override
    public int getMinY() {
        return StarfallLayers.MIN_Y;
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
        int layer = StarfallLayers.getLayerIndex(dimensionKey, pos.getY());
        info.add("Starfall Zone: " + zone + " | Layer: " + layer);
    }
}