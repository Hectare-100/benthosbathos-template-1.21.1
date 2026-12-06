package net.hectare100.benthosbathos.worldgen.structure;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.Optional;

public class BenthosGeodeStructure extends Structure {

    public static final MapCodec<BenthosGeodeStructure> CODEC = simpleCodec(BenthosGeodeStructure::new);

    public BenthosGeodeStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        ChunkPos chunkPos = context.chunkPos();
        int centerX = chunkPos.getMiddleBlockX();
        int centerZ = chunkPos.getMiddleBlockZ();

        // チャンク中心または四隅のいずれかが黒海バイオームであれば生成候補にする
        boolean isBlackSea = isBlackSeaAt(context, centerX, centerZ)
                || isBlackSeaAt(context, chunkPos.getMinBlockX() + 2, chunkPos.getMinBlockZ() + 2)
                || isBlackSeaAt(context, chunkPos.getMaxBlockX() - 2, chunkPos.getMaxBlockZ() - 2);

        if (!isBlackSea) {
            return Optional.empty();
        }

        // 海底面（Y = -50 〜 +68）の探索基準点
        BlockPos origin = new BlockPos(centerX, -10, centerZ);
        return Optional.of(new GenerationStub(origin, builder -> generatePieces(builder, origin, context)));
    }

    private static boolean isBlackSeaAt(GenerationContext context, int x, int z) {
        return context.biomeSource().getNoiseBiome(
                QuartPos.fromBlock(x),
                QuartPos.fromBlock(16),
                QuartPos.fromBlock(z),
                context.randomState().sampler()
        ).is(ModBiomes.BLACK_SEA);
    }

    private void generatePieces(StructurePiecesBuilder builder, BlockPos origin, GenerationContext context) {
        long seed = context.seed() ^ (origin.getX() * 341873128712L + origin.getZ() * 132897987541L);
        builder.addPiece(new BenthosGeodePiece(origin.getX(), origin.getY(), origin.getZ(), seed));
    }

    @Override
    public StructureType<?> type() {
        return ModStructures.BENTHOS_GEODE_TYPE.get();
    }
}