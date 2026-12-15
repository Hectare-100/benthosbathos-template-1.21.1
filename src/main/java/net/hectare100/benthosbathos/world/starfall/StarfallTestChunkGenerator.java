package net.hectare100.benthosbathos.world.starfall;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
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
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.PerlinSimplexNoise;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class StarfallTestChunkGenerator extends ChunkGenerator {
    public static final MapCodec<StarfallTestChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
                    Codec.INT.fieldOf("layer_index").forGetter(gen -> gen.layerIndex)
            ).apply(instance, StarfallTestChunkGenerator::new)
    );

    private final int layerIndex; // 0 = starfall_0, 1 = starfall_p1
    private final PerlinSimplexNoise baseNoise;
    private final PerlinSimplexNoise detailNoise;

    public StarfallTestChunkGenerator(BiomeSource biomeSource, int layerIndex) {
        super(biomeSource);
        this.layerIndex = layerIndex;
        this.baseNoise = new PerlinSimplexNoise(new WorldgenRandom(new LegacyRandomSource(482910L)), List.of(-6, -5, -4, -3, -2, -1, 0));
        this.detailNoise = new PerlinSimplexNoise(new WorldgenRandom(new LegacyRandomSource(918273L)), List.of(-3, -2, -1, 0));
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * 0層基準の連続Y座標 (globalY) を用いた3D密度計算（3D波動＋境界連続山脈）
     */
    private double computeDensity(int worldX, int globalY, int worldZ) {
        double macro = baseNoise.getValue(worldX * 0.008, worldZ * 0.008, false);
        double ridge = 1.0 - Math.abs(detailNoise.getValue(worldX * 0.02, worldZ * 0.02, false));

        // 0層の基本大地(Y=68付近) + 境界(Y=288..320)を突き抜けて+1層へ繋がる大山脈
        double peakHeight = 68.0 + macro * 42.0 + Math.pow(ridge, 3.0) * 268.0;

        // 三次元の波（3D Wave）によるうねりとオーバーハング
        double wave3D = Math.sin(worldX * 0.045 + globalY * 0.06) * Math.cos(worldZ * 0.045 - globalY * 0.05) * 9.0;
        double detail3D = detailNoise.getValue(worldX * 0.03 + globalY * 0.02, worldZ * 0.03, false) * 11.0;

        return (peakHeight + wave3D + detail3D) - globalY;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState randomState, StructureManager structureManager, ChunkAccess chunk) {
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight();
        int chunkX = chunk.getPos().getMinBlockX();
        int chunkZ = chunk.getPos().getMinBlockZ();
        int yOffset = (layerIndex == 1) ? (int) StarfallDimensions.OFFSET_0_TO_P1 : 0;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            int wx = chunkX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = chunkZ + lz;
                for (int ly = maxY - 1; ly >= minY; ly--) {
                    int globalY = ly + yOffset;
                    double density = computeDensity(wx, globalY, wz);

                    BlockState state = Blocks.AIR.defaultBlockState();
                    if (density > 0.0) {
                        double aboveDensity = computeDensity(wx, globalY + 1, wz);
                        if (aboveDensity <= 0.0) {
                            state = (globalY > 240) ? Blocks.CALCITE.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                        } else if (density < 4.0) {
                            state = Blocks.DIRT.defaultBlockState();
                        } else {
                            state = Blocks.STONE.defaultBlockState();
                        }
                    } else if (globalY <= 62 && layerIndex == 0) {
                        state = Blocks.WATER.defaultBlockState();
                    }

                    if (!state.isAir()) {
                        pos.set(lx, ly, lz);
                        chunk.setBlockState(pos, state, false);
                        oceanFloor.update(lx, ly, lz, state);
                        surface.update(lx, ly, lz, state);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomeManager, StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {}

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}

    @Override
    public int getGenDepth() {
        return layerIndex == 1 ? 448 : 384;
    }

    @Override
    public int getSeaLevel() {
        return layerIndex == 0 ? 62 : -64;
    }

    @Override
    public int getMinY() {
        return -64;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return 70;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        int height = getGenDepth();
        BlockState[] states = new BlockState[height];
        for (int i = 0; i < height; i++) {
            states[i] = Blocks.AIR.defaultBlockState();
        }
        return new NoiseColumn(getMinY(), states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        int yOffset = (layerIndex == 1) ? (int) StarfallDimensions.OFFSET_0_TO_P1 : 0;
        info.add("Starfall Layer: " + layerIndex + " | GlobalY: " + (pos.getY() + yOffset));
    }
}