package net.hectare100.benthosbathos.worldgen.structure;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.BlackSeaCircleHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.Optional;

public class DarknessSinkholeStructure extends Structure {

    public static final MapCodec<DarknessSinkholeStructure> CODEC = simpleCodec(DarknessSinkholeStructure::new);

    public DarknessSinkholeStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        long worldSeed = context.seed();
        BlackSeaCircleHelper.syncWorldSeed(worldSeed);

        ChunkPos chunkPos = context.chunkPos();
        BlackSeaCircleHelper.SinkholeOrigin origin = BlackSeaCircleHelper.findNearestSinkhole(
                chunkPos.getMiddleBlockX(),
                chunkPos.getMiddleBlockZ(),
                worldSeed,
                context.chunkGenerator().getBiomeSource(),
                context.randomState().sampler()
        );

        if (origin == null) {
            return Optional.empty();
        }

        // 地形生成側がシンクホールを生成する中心チャンク1箇所だけを確定させる
        int targetChunkX = origin.centerX() >> 4;
        int targetChunkZ = origin.centerZ() >> 4;
        if (chunkPos.x != targetChunkX || chunkPos.z != targetChunkZ) {
            return Optional.empty();
        }

        BlockPos centerPos = new BlockPos(origin.centerX(), 84, origin.centerZ());
        return Optional.of(new GenerationStub(centerPos, builder -> generatePieces(builder, origin)));
    }

    private void generatePieces(StructurePiecesBuilder builder, BlackSeaCircleHelper.SinkholeOrigin origin) {
        builder.addPiece(new DarknessSinkholePiece(
                origin.centerX(),
                origin.centerZ(),
                origin.sinkholeRadius(),
                origin.seed()
        ));
    }

    @Override
    public StructureType<?> type() {
        return ModStructures.DARKNESS_SINKHOLE_TYPE.get();
    }
}