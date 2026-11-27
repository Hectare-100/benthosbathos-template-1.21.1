package net.hectare100.benthosbathos.worldgen.structure;

import net.hectare100.benthosbathos.registry.ModStructures;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

public class DarknessSinkholePiece extends StructurePiece {

    private static final int BOUND_RADIUS = 56;

    private final int centerX;
    private final int centerZ;
    private final double sinkRadius;
    private final long rimSeed;

    public DarknessSinkholePiece(int centerX, int centerZ, double sinkRadius, long rimSeed) {
        super(
                ModStructures.DARKNESS_SINKHOLE_PIECE.get(),
                0,
                new BoundingBox(
                        centerX - BOUND_RADIUS, -54, centerZ - BOUND_RADIUS,
                        centerX + BOUND_RADIUS, 148, centerZ + BOUND_RADIUS
                )
        );
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.sinkRadius = sinkRadius;
        this.rimSeed = rimSeed;
    }

    public DarknessSinkholePiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(ModStructures.DARKNESS_SINKHOLE_PIECE.get(), tag);
        this.centerX = tag.getInt("CenterX");
        this.centerZ = tag.getInt("CenterZ");
        this.sinkRadius = tag.getDouble("SinkRadius");
        this.rimSeed = tag.getLong("RimSeed");
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("CenterX", this.centerX);
        tag.putInt("CenterZ", this.centerZ);
        tag.putDouble("SinkRadius", this.sinkRadius);
        tag.putLong("RimSeed", this.rimSeed);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator,
                            RandomSource random, BoundingBox box, ChunkPos chunkPos, BlockPos pos) {
        // 実際の竪穴掘削・すり鉢地形は BlackSeaAbyssFeature 側で同一座標を参照して一体生成する
    }

    public int getCenterX() {
        return centerX;
    }

    public int getCenterZ() {
        return centerZ;
    }

    public double getSinkRadius() {
        return sinkRadius;
    }

    public long getRimSeed() {
        return rimSeed;
    }
}