package net.hectare100.benthosbathos.world.starfall;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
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

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 星卸し（Starfall）単一ディメンション・開放型3層（height = 512 / Y = -256 ～ +255）
 * - 天井層        : +176 ～ +255 (逆さ天蓋・裂け目・星屑ライト)
 * - 吹き抜け帯    : +48  ～ +175 (広大な空・浮遊島・貫通する巨柱)
 * - 地上層        : -64  ～ +47  (連続地表・台地・垂直シャフトで地下と接続)
 * - 地下層        : -256 ～ -65  (巨大空洞・柱状断崖・最下部は岩盤／黒曜石終端)
 */
public class StarfallChunkGenerator extends ChunkGenerator {

    public static final MapCodec<StarfallChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, StarfallChunkGenerator::new)
    );

    public static final int CEILING_MIN_Y = 176;
    public static final int OPEN_SKY_MIN_Y = 48;
    public static final int GROUND_MIN_Y = -64;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState STONE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState SURFACE_BLOCK = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState SUBSURFACE_BLOCK = Blocks.TUFF.defaultBlockState();
    private static final BlockState CEILING_STONE = Blocks.END_STONE.defaultBlockState();
    private static final BlockState PILLAR_BLOCK = Blocks.BASALT.defaultBlockState();
    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState STAR_LIGHT = Blocks.SEA_LANTERN.defaultBlockState();

    private final SimplexNoise baseNoise;
    private final SimplexNoise detailNoise;
    private final SimplexNoise caveNoise;

    public StarfallChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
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
        int minY = Math.max(chunk.getMinBuildHeight(), StarfallDimensions.MIN_Y);
        int maxY = Math.min(chunk.getMaxBuildHeight() - 1, StarfallDimensions.MAX_Y);

        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            int wx = chunkMinX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = chunkMinZ + lz;

                double macro = baseNoise.getValue(wx * 0.005, wz * 0.005);
                double micro = detailNoise.getValue(wx * 0.022, wz * 0.022);

                // 地上⇄天井を貫く巨柱（ピラー）
                double pillarMask = baseNoise.getValue(wx * 0.011 + 100.0, wz * 0.011 - 100.0);
                boolean isMegaPillar = pillarMask > 0.72;

                // 地上⇄地下を貫く縦穴（シンクホール）
                boolean isSinkhole = !isMegaPillar && Math.abs(macro) < 0.032 && micro > 0.35;

                // 地表と天井の基準高度
                int groundTopY = (int) Math.round(-6.0 + macro * 28.0 + micro * 10.0);
                int ceilingBottomY = (int) Math.round(202.0 + macro * 22.0 + micro * 12.0);
                boolean isCeilingGap = (macro < -0.58 && micro < 0.1);

                boolean previousWasAir = true;

                for (int y = maxY; y >= minY; y--) {
                    BlockState state = AIR;

                    if (y <= StarfallDimensions.MIN_Y + 1) {
                        state = BEDROCK;
                    } else if (y <= StarfallDimensions.MIN_Y + 5) {
                        state = (micro > -0.2 || y <= StarfallDimensions.MIN_Y + 2) ? ABYSS_BLOCK : STONE;
                    } else if (isMegaPillar && y >= GROUND_MIN_Y && y <= StarfallDimensions.MAX_Y) {
                        // 巨柱は表面をわずかに削って丸みを出す
                        double edgeNoise = detailNoise.getValue(wx * 0.04, y * 0.03 + wz * 0.04);
                        if (pillarMask + edgeNoise * 0.06 > 0.71) {
                            state = PILLAR_BLOCK;
                        }
                    } else if (y >= CEILING_MIN_Y) {
                        // 天井層：逆さの天蓋＋裂け目＋星屑ライト
                        if (!isCeilingGap && y >= ceilingBottomY) {
                            boolean isUnderside = (y == ceilingBottomY);
                            if (isUnderside && micro > 0.62) {
                                state = STAR_LIGHT;
                            } else {
                                state = CEILING_STONE;
                            }
                        }
                    } else if (y >= OPEN_SKY_MIN_Y) {
                        // 吹き抜け帯：3Dノイズを絞った浮遊島
                        double islandNoise = caveNoise.getValue(wx * 0.018, y * 0.032, wz * 0.018);
                        double verticalFade = 1.0 - Math.abs(y - 112.0) / 64.0;
                        if (islandNoise + verticalFade * 0.25 > 0.62) {
                            state = previousWasAir ? SURFACE_BLOCK : STONE;
                        }
                    } else if (y >= GROUND_MIN_Y) {
                        // 地上層：連続地表・台地（シンクホール部分は地下へ貫通）
                        if (!isSinkhole && y <= groundTopY) {
                            if (previousWasAir) {
                                state = SURFACE_BLOCK;
                            } else if (y >= groundTopY - 3) {
                                state = SUBSURFACE_BLOCK;
                            } else {
                                state = STONE;
                            }
                        }
                    } else {
                        // 地下層：巨大空洞＋柱状断崖
                        if (isSinkhole && y >= -110) {
                            state = AIR;
                        } else {
                            double n3d = caveNoise.getValue(wx * 0.018, y * 0.024, wz * 0.018);
                            double pillar = Math.abs(detailNoise.getValue(wx * 0.035, wz * 0.035));
                            boolean isFloorSlope = (y < -225 && macro + micro * 0.5 > -0.2);
                            if (n3d > 0.14 || pillar < 0.055 || isFloorSlope) {
                                state = (y < -190) ? ABYSS_BLOCK : (pillar < 0.055 ? PILLAR_BLOCK : STONE);
                            }
                        }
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
                : (y >= OPEN_SKY_MIN_Y) ? "Open Sky / Islands"
                : (y >= GROUND_MIN_Y) ? "Ground"
                : "Underground";
        info.add(String.format("Starfall Zone: %s (Y: %d)", zone, y));
    }
}