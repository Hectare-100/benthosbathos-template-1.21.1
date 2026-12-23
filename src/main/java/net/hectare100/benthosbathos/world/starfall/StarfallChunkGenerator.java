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
import java.util.concurrent.CompletableFuture;

/**
 * 星卸し（Starfall）単一ディメンション・開放型（height = 256 / Y = -64 ～ +191）
 * - 天井層        : +144 ～ +191 (別バイオーム・別構造として独立形成)
 * - 吹き抜け帯    : +48  ～ +143 (バイオームジェネレーターに委譲)
 * - 地上層        : -16  ～ +47  (バイオームジェネレーターに委譲)
 * - 地下層        : -64  ～ -17  (バイオームジェネレーターに委譲)
 */
public class StarfallChunkGenerator extends ChunkGenerator {

    public static final MapCodec<StarfallChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, StarfallChunkGenerator::new)
    );

    public static final int CEILING_MIN_Y = 144;
    public static final int OPEN_SKY_MIN_Y = 48;
    public static final int GROUND_MIN_Y = -16;

    private static final ResourceKey<Biome> SCORCHING_SPIRES_KEY = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires")
    );

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState STONE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState CEILING_STONE = Blocks.END_STONE.defaultBlockState();
    private static final BlockState PILLAR_BLOCK = Blocks.BASALT.defaultBlockState();
    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState STAR_LIGHT = Blocks.SEA_LANTERN.defaultBlockState();

    private final SimplexNoise baseNoise;
    private final SimplexNoise detailNoise;
    private final SimplexNoise caveNoise;

    // バイオーム別生成メカニズム
    private final StarfallBiomeGenerator azureHillsGenerator = new AzureHillsGenerator();
    private final StarfallBiomeGenerator scorchingSpiresGenerator = new ScorchingSpiresGenerator();

    public StarfallChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.baseNoise = new SimplexNoise(RandomSource.create(42019L));
        this.detailNoise = new SimplexNoise(RandomSource.create(91827L));
        this.caveNoise = new SimplexNoise(RandomSource.create(73513L));
    }

    /**
     * 座標 (wx, wz) のバイオームに応じた固有の生成メカニズムを返す。
     */
    private StarfallBiomeGenerator resolveBiomeGenerator(int wx, int wz, RandomState randomState) {
        if (randomState != null) {
            Holder<Biome> biome = this.biomeSource.getNoiseBiome(
                    QuartPos.fromBlock(wx),
                    QuartPos.fromBlock(0),
                    QuartPos.fromBlock(wz),
                    randomState.sampler()
            );
            if (biome.is(SCORCHING_SPIRES_KEY)) {
                return scorchingSpiresGenerator;
            }
        }
        return azureHillsGenerator;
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

        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            int wx = chunkMinX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = chunkMinZ + lz;

                StarfallBiomeGenerator biomeGen = resolveBiomeGenerator(wx, wz, randomState);

                double macro = baseNoise.getValue(wx * 0.005, wz * 0.005);
                double micro = detailNoise.getValue(wx * 0.022, wz * 0.022);

                // 巨柱（バイオームが許可している場合のみ生成）
                double pillarMask = baseNoise.getValue(wx * 0.011 + 100.0, wz * 0.011 - 100.0);
                boolean isMegaPillar = pillarMask > 0.72 && biomeGen.allowMegaPillar(wx, wz, pillarMask);

                // 地上⇄地下を貫く縦穴（シンクホール）
                boolean isSinkhole = false;

                // 地上・天井の基準高度
                int groundTopY = biomeGen.getGroundTopY(wx, wz, macro, micro);
                int ceilingBottomY = (int) Math.round(162.0 + macro * 14.0 + micro * 8.0);
                boolean isCeilingGap = (macro < -0.58 && micro < 0.1);

                boolean previousWasAir = true;

                for (int y = maxY; y >= minY; y--) {
                    BlockState state = AIR;

                    if (y <= StarfallDimensions.MIN_Y + 1) {
                        state = BEDROCK;
                    } else if (y <= StarfallDimensions.MIN_Y + 5) {
                        state = (micro > -0.2 || y <= StarfallDimensions.MIN_Y + 2) ? ABYSS_BLOCK : STONE;
                    } else if (isMegaPillar && y >= GROUND_MIN_Y && y <= StarfallDimensions.MAX_Y) {
                        double edgeNoise = detailNoise.getValue(wx * 0.04, y * 0.03 + wz * 0.04);
                        if (pillarMask + edgeNoise * 0.06 > 0.71) {
                            state = PILLAR_BLOCK;
                        }
                    } else if (y >= CEILING_MIN_Y) {
                        // 天井層：地上バイオームとは独立して形成（仮実装）
                        if (!isCeilingGap && y >= ceilingBottomY) {
                            boolean isUnderside = (y == ceilingBottomY);
                            state = (isUnderside && micro > 0.62) ? STAR_LIGHT : CEILING_STONE;
                        }
                    } else if (y >= OPEN_SKY_MIN_Y) {
                        // 吹き抜け帯：バイオーム固有ロジック
                        state = biomeGen.getOpenSkyBlock(wx, y, wz, previousWasAir, macro, micro, caveNoise, AIR);
                    } else if (y >= GROUND_MIN_Y) {
                        // 地上層：バイオーム固有ロジック
                        state = biomeGen.getGroundBlock(wx, y, wz, groundTopY, isSinkhole, previousWasAir, macro, micro, AIR);
                    } else {
                        // 地下層：バイオーム固有ロジック
                        state = biomeGen.getUndergroundBlock(wx, y, wz, isSinkhole, macro, micro, caveNoise, detailNoise, AIR);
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

                // 列単位の装飾（結晶クラスタや高純度結晶など）
                biomeGen.decorateColumn(
                        chunk, worldPos, oceanFloor, worldSurface,
                        lx, lz, wx, wz, groundTopY, isSinkhole, micro, detailNoise
                );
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