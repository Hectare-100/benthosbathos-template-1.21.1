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

    private final int centerX;
    private final int centerZ;
    private final double sinkRadius;
    private final long rimSeed;

    public DarknessSinkholePiece(int centerX, int centerZ, double sinkRadius, long rimSeed) {
        super(
                ModStructures.DARKNESS_SINKHOLE_PIECE.get(),
                0,
                new BoundingBox(
                        centerX - DarknessSinkholeStructure.STRUCTURE_BOUND_RADIUS,
                        -46,
                        centerZ - DarknessSinkholeStructure.STRUCTURE_BOUND_RADIUS,
                        centerX + DarknessSinkholeStructure.STRUCTURE_BOUND_RADIUS,
                        68,
                        centerZ + DarknessSinkholeStructure.STRUCTURE_BOUND_RADIUS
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
        // 地形生成ステップ間の整合性を保つため、実際の穴・縁スパイクの彫り込みは
        // BlackSeaAbyssFeature が本ピースの座標・半径を参照して一括構築します。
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