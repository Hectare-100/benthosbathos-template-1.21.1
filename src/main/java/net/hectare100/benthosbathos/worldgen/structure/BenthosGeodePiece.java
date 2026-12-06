package net.hectare100.benthosbathos.worldgen.structure;

import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModFluids;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.ArrayList;
import java.util.List;

public class BenthosGeodePiece extends StructurePiece {

    private static final double SQRT6_OVER_4 = 0.6123724356957945;
    private static final double INV_SQRT3 = 0.5773502691896258;

    private static final double OUTER_SHELL_THICKNESS = 2.0;
    private static final double ORE_LAYER_THICKNESS = 2.0;
    private static final double TOTAL_SHELL_THICKNESS = OUTER_SHELL_THICKNESS + ORE_LAYER_THICKNESS; // 4.0マス
    private static final double EXTRA_SPACING = 5.0;

    private final int anchorX;
    private final int anchorY;
    private final int anchorZ;
    private final long clusterSeed;

    private record TetrahedronNode(
            double x, double y, double z,
            double edgeLength,
            double circumRadius,
            double inRadius,
            double m00, double m01, double m02,
            double m10, double m11, double m12,
            double m20, double m21, double m22
    ) {}

    public BenthosGeodePiece(int anchorX, int anchorY, int anchorZ, long clusterSeed) {
        super(ModStructures.BENTHOS_GEODE_PIECE.get(), 0, createMaxBounds(anchorX, anchorY, anchorZ));
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
        this.clusterSeed = clusterSeed;
    }

    public BenthosGeodePiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(ModStructures.BENTHOS_GEODE_PIECE.get(), tag);
        this.anchorX = tag.getInt("AnchorX");
        this.anchorY = tag.getInt("AnchorY");
        this.anchorZ = tag.getInt("AnchorZ");
        this.clusterSeed = tag.getLong("ClusterSeed");
    }

    private static BoundingBox createMaxBounds(int x, int y, int z) {
        int pad = 112;
        return new BoundingBox(x - pad, -62, z - pad, x + pad, 72, z + pad);
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("AnchorX", this.anchorX);
        tag.putInt("AnchorY", this.anchorY);
        tag.putInt("AnchorZ", this.anchorZ);
        tag.putLong("ClusterSeed", this.clusterSeed);
    }

    private static boolean isSeaFluid(BlockState state) {
        return state.is(Blocks.WATER) || state.is(ModFluids.BLACK_WATER_BLOCK.get());
    }

    private static boolean isSeafloorSolid(BlockState state) {
        return !isSeaFluid(state) && !state.isAir() && !state.is(Blocks.BEDROCK);
    }

    private BlockPos findSeafloorAnchor(WorldGenLevel level) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();

        int bestX = Integer.MIN_VALUE;
        int bestY = Integer.MIN_VALUE;
        int bestZ = Integer.MIN_VALUE;
        int bestScore = Integer.MAX_VALUE;

        for (int ox = -16; ox <= 16; ox += 4) {
            for (int oz = -16; oz <= 16; oz += 4) {
                int sx = this.anchorX + ox;
                int sz = this.anchorZ + oz;
                if (!level.hasChunk(sx >> 4, sz >> 4)) {
                    continue;
                }

                int horizDistSq = ox * ox + oz * oz;

                for (int y = -50; y <= 68; y++) {
                    cursor.set(sx, y, sz);
                    if (!isSeafloorSolid(level.getBlockState(cursor))) {
                        continue;
                    }

                    above.set(sx, y + 1, sz);
                    if (!isSeaFluid(level.getBlockState(above))) {
                        continue;
                    }

                    above.set(sx, y + 2, sz);
                    int shallowPenalty = isSeaFluid(level.getBlockState(above)) ? 0 : 400;

                    int score = horizDistSq + (y + 50) * 3 + shallowPenalty;
                    if (score < bestScore) {
                        bestScore = score;
                        bestX = sx;
                        bestY = y;
                        bestZ = sz;
                    }
                }
            }
        }

        return bestY == Integer.MIN_VALUE ? null : new BlockPos(bestX, bestY, bestZ);
    }

    private static double[] createUniformRandomRotationMatrix(RandomSource rand) {
        double u1 = rand.nextDouble();
        double u2 = rand.nextDouble() * Math.PI * 2.0;
        double u3 = rand.nextDouble() * Math.PI * 2.0;

        double s1 = Math.sqrt(1.0 - u1);
        double s2 = Math.sqrt(u1);

        double qx = s1 * Math.sin(u2);
        double qy = s1 * Math.cos(u2);
        double qz = s2 * Math.sin(u3);
        double qw = s2 * Math.cos(u3);

        double xx = qx * qx, yy = qy * qy, zz = qz * qz;
        double xy = qx * qy, xz = qx * qz, yz = qy * qz;
        double wx = qw * qx, wy = qw * qy, wz = qw * qz;

        return new double[]{
                1.0 - 2.0 * (yy + zz), 2.0 * (xy - wz),       2.0 * (xz + wy),
                2.0 * (xy + wz),       1.0 - 2.0 * (xx + zz), 2.0 * (yz - wx),
                2.0 * (xz - wy),       2.0 * (yz + wx),       1.0 - 2.0 * (xx + yy)
        };
    }

    private TetrahedronNode createNode(double x, double y, double z, RandomSource rand) {
        double edge = 24.0 + rand.nextDouble() * 16.0;
        double circumR = edge * SQRT6_OVER_4;
        double inR = circumR / 3.0;
        double[] rot = createUniformRandomRotationMatrix(rand);

        return new TetrahedronNode(
                x, y, z, edge, circumR, inR,
                rot[0], rot[1], rot[2],
                rot[3], rot[4], rot[5],
                rot[6], rot[7], rot[8]
        );
    }

    private List<TetrahedronNode> buildClusterNodes(int resolvedX, int resolvedY, int resolvedZ) {
        RandomSource rand = RandomSource.create(this.clusterSeed);
        int count = 3 + rand.nextInt(3); // 3〜5個
        List<TetrahedronNode> nodes = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            if (i == 0) {
                TetrahedronNode first = createNode(resolvedX + 0.5, resolvedY, resolvedZ + 0.5, rand);
                double adjustedY = Mth.clamp(resolvedY + first.inRadius * 0.72, -46.0, 62.0);
                nodes.add(new TetrahedronNode(
                        first.x, adjustedY, first.z,
                        first.edgeLength, first.circumRadius, first.inRadius,
                        first.m00, first.m01, first.m02,
                        first.m10, first.m11, first.m12,
                        first.m20, first.m21, first.m22
                ));
            } else {
                TetrahedronNode candidate = null;
                for (int attempt = 0; attempt < 16; attempt++) {
                    TetrahedronNode parent = nodes.get(rand.nextInt(nodes.size()));
                    TetrahedronNode trial = createNode(0, 0, 0, rand);

                    double minSep = (parent.circumRadius + trial.circumRadius) * 0.82 + EXTRA_SPACING;
                    double maxSep = (parent.circumRadius + trial.circumRadius) * 1.18 + EXTRA_SPACING;
                    double dist = minSep + rand.nextDouble() * (maxSep - minSep);
                    double theta = rand.nextDouble() * Math.PI * 2.0;

                    double nx = parent.x + Math.cos(theta) * dist;
                    double nz = parent.z + Math.sin(theta) * dist;
                    double ny = Mth.clamp(
                            resolvedY + trial.inRadius * (0.55 + rand.nextDouble() * 0.45) + (rand.nextDouble() - 0.5) * 4.0,
                            -46.0, 62.0
                    );

                    boolean tooClose = false;
                    for (TetrahedronNode existing : nodes) {
                        double dx = nx - existing.x;
                        double dz = nz - existing.z;
                        double allowed = (existing.circumRadius + trial.circumRadius) * 0.75 + EXTRA_SPACING;
                        if (dx * dx + dz * dz < allowed * allowed) {
                            tooClose = true;
                            break;
                        }
                    }

                    candidate = new TetrahedronNode(
                            nx, ny, nz,
                            trial.edgeLength, trial.circumRadius, trial.inRadius,
                            trial.m00, trial.m01, trial.m02,
                            trial.m10, trial.m11, trial.m12,
                            trial.m20, trial.m21, trial.m22
                    );
                    if (!tooClose) {
                        break;
                    }
                }
                if (candidate != null) {
                    nodes.add(candidate);
                }
            }
        }
        return nodes;
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator,
                            RandomSource random, BoundingBox chunkBox, ChunkPos chunkPos, BlockPos pivot) {
        BlockPos resolvedAnchor = findSeafloorAnchor(level);
        if (resolvedAnchor == null) {
            return;
        }

        List<TetrahedronNode> nodes = buildClusterNodes(
                resolvedAnchor.getX(), resolvedAnchor.getY(), resolvedAnchor.getZ()
        );

        int minX = chunkBox.minX();
        int maxX = chunkBox.maxX();
        int minY = Math.max(-62, chunkBox.minY());
        int maxY = Math.min(72, chunkBox.maxY());
        int minZ = chunkBox.minZ();
        int maxZ = chunkBox.maxZ();

        BlockState outerBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState lapisOre = Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState();
        BlockState emeraldOre = Blocks.DEEPSLATE_EMERALD_ORE.defaultBlockState();
        BlockState diamondOre = Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState();
        BlockState benthosOre = ModBlocks.BENTHOS_CRYSTAL_ORE.get().defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int wx = minX; wx <= maxX; wx++) {
            for (int wz = minZ; wz <= maxZ; wz++) {
                boolean anyNearXZ = false;
                for (TetrahedronNode n : nodes) {
                    double dx = wx + 0.5 - n.x;
                    double dz = wz + 0.5 - n.z;
                    if (dx * dx + dz * dz <= n.circumRadius * n.circumRadius) {
                        anyNearXZ = true;
                        break;
                    }
                }
                if (!anyNearXZ) continue;

                for (int wy = minY; wy <= maxY; wy++) {
                    double maxDepthFromSurface = -1.0;

                    for (TetrahedronNode n : nodes) {
                        double relX = wx + 0.5 - n.x;
                        double relY = wy + 0.5 - n.y;
                        double relZ = wz + 0.5 - n.z;
                        double distSq = relX * relX + relY * relY + relZ * relZ;

                        if (distSq > n.circumRadius * n.circumRadius) {
                            continue;
                        }

                        double depth = computeTetrahedronSurfaceDepth(relX, relY, relZ, n);
                        if (depth > maxDepthFromSurface) {
                            maxDepthFromSurface = depth;
                        }
                    }

                    if (maxDepthFromSurface < 0.0) {
                        continue;
                    }

                    pos.set(wx, wy, wz);
                    if (level.getBlockState(pos).is(Blocks.BEDROCK)) {
                        continue;
                    }

                    if (maxDepthFromSurface < OUTER_SHELL_THICKNESS) {
                        // 1. 外郭：厚さ2マスの滑らかな玄武岩
                        level.setBlock(pos, outerBasalt, 2);
                    } else if (maxDepthFromSurface < TOTAL_SHELL_THICKNESS) {
                        // 2. 鉱石層（厚さ2マス）：85%で深層岩、15%に収まった場合のみ鉱石を生成
                        int spawnRoll = pickOreRollPercent(wx, wy, wz, this.clusterSeed ^ 0x4F5245L);
                        if (spawnRoll >= 15) {
                            level.setBlock(pos, deepslate, 2);
                        } else {
                            int oreRoll = pickOreRollPercent(wx, wy, wz, this.clusterSeed);
                            BlockState oreState;
                            if (oreRoll < 40) {
                                oreState = lapisOre;
                            } else if (oreRoll < 70) {
                                oreState = emeraldOre;
                            } else if (oreRoll < 90) {
                                oreState = diamondOre;
                            } else {
                                oreState = benthosOre;
                            }
                            level.setBlock(pos, oreState, 2);
                        }
                    } else {
                        // 3. 内部空洞
                        level.setBlock(pos, water, 2);
                    }
                }
            }
        }
    }

    private static int pickOreRollPercent(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 668265263L) ^ (z * 2147483647L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= (h >>> 16);
        return (int) Math.floorMod(h, 100);
    }

    private static double computeTetrahedronSurfaceDepth(double x, double y, double z, TetrahedronNode n) {
        double lx = n.m00 * x + n.m01 * y + n.m02 * z;
        double ly = n.m10 * x + n.m11 * y + n.m12 * z;
        double lz = n.m20 * x + n.m21 * y + n.m22 * z;

        double d1 = ( lx + ly + lz) * INV_SQRT3;
        double d2 = ( lx - ly - lz) * INV_SQRT3;
        double d3 = (-lx + ly - lz) * INV_SQRT3;
        double d4 = (-lx - ly + lz) * INV_SQRT3;

        double maxFaceDist = Math.max(Math.max(d1, d2), Math.max(d3, d4));
        return n.inRadius - maxFaceDist;
    }
}