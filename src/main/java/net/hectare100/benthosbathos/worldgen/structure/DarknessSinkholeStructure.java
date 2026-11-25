package net.hectare100.benthosbathos.worldgen.structure;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.BlackSeaAbyssFeature;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.Optional;

public class DarknessSinkholeStructure extends Structure {

    public static final MapCodec<DarknessSinkholeStructure> CODEC = simpleCodec(DarknessSinkholeStructure::new);

    public static final int STRUCTURE_BOUND_RADIUS = 56;
    public static final double SINK_BASE_RADIUS = 24.0;

    public DarknessSinkholeStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        ChunkPos chunkPos = context.chunkPos();
        int centerX = chunkPos.getMiddleBlockX();
        int centerZ = chunkPos.getMiddleBlockZ();

        if (!isInsideBiomeCore(context, centerX, centerZ, 48)) {
            return Optional.empty();
        }

        BlockPos centerPos = new BlockPos(centerX, 61, centerZ);
        return Optional.of(new GenerationStub(centerPos, builder -> generatePieces(builder, context, centerPos)));
    }

    private boolean isInsideBiomeCore(GenerationContext context, int cx, int cz, int checkRadius) {
        ChunkGenerator generator = context.chunkGenerator();
        BiomeSource biomeSource = generator.getBiomeSource();
        RandomState randomState = context.randomState();
        int sampleY = 60 >> 2;

        Holder<Biome> centerBiome = biomeSource.getNoiseBiome(cx >> 2, sampleY, cz >> 2, randomState.sampler());
        if (!centerBiome.is(ModBiomes.BLACK_SEA)) {
            return false;
        }

        for (int dir = 0; dir < 8; dir++) {
            double angle = dir * (Math.PI * 0.25);
            int sx = cx + (int) Math.round(Math.cos(angle) * checkRadius);
            int sz = cz + (int) Math.round(Math.sin(angle) * checkRadius);
            Holder<Biome> edgeBiome = biomeSource.getNoiseBiome(sx >> 2, sampleY, sz >> 2, randomState.sampler());
            if (!edgeBiome.is(ModBiomes.BLACK_SEA)) {
                return false;
            }
        }
        return true;
    }

    private void generatePieces(StructurePiecesBuilder builder, GenerationContext context, BlockPos centerPos) {
        RandomSource random = context.random();
        double sinkRadius = SINK_BASE_RADIUS + (random.nextDouble() * 2.0 - 1.0) * 3.0;
        long rimSeed = random.nextLong();

        // Feature 側が WorldGenRegion 境界を越えて大穴との距離を認識できるよう共有キャッシュへ登録
        BlackSeaAbyssFeature.registerSinkholeAnchor(centerPos.getX(), centerPos.getZ(), sinkRadius, rimSeed);

        builder.addPiece(new DarknessSinkholePiece(centerPos.getX(), centerPos.getZ(), sinkRadius, rimSeed));
    }

    @Override
    public StructureType<?> type() {
        return ModStructures.DARKNESS_SINKHOLE_TYPE.get();
    }
}