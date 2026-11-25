package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModFluids;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholePiece;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholeStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class BlackSeaAbyssFeature extends Feature<NoneFeatureConfiguration> {

    private static final int SEA_LEVEL = 63;
    private static final int BASE_LAYER_THICKNESS = 5;
    private static final int ABYSS_FLOOR_Y = -46;

    private static final double CANDIDATE_GRID_SIZE = 26.0;
    private static final double MESH_REGION_SIZE = 128.0;
    private static final double MESH_PADDING = 320.0;

    private static final double OBSIDIAN_BAND_HALF_WIDTH = 3.1;
    private static final double SINK_MAIN_RADIUS = DarknessSinkholeStructure.SINK_BASE_RADIUS;

    private static volatile long cachedSeed = Long.MIN_VALUE;
    private static final ConcurrentHashMap<Long, WaypointVertex> WAYPOINT_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, List<DelaunayTriangle>> TRIANGLE_MESH_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, SinkholeAnchor> KNOWN_SINKHOLES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Integer> COARSE_GROUND_HEIGHT_CACHE = new ConcurrentHashMap<>();

    public BlackSeaAbyssFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    public static void clearCachesForNewWorld(long seed) {
        synchronized (BlackSeaAbyssFeature.class) {
            WAYPOINT_CACHE.clear();
            TRIANGLE_MESH_CACHE.clear();
            KNOWN_SINKHOLES.clear();
            COARSE_GROUND_HEIGHT_CACHE.clear();
            cachedSeed = seed;
        }
    }

    public static void registerSinkholeAnchor(int centerX, int centerZ, double radius, long rimSeed) {
        long key = (((long) centerX) << 32) | (centerZ & 0xFFFFFFFFL);
        KNOWN_SINKHOLES.putIfAbsent(key, new SinkholeAnchor(centerX, centerZ, radius, rimSeed));
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        long seed = level.getSeed();

        if (cachedSeed != seed) {
            clearCachesForNewWorld(seed);
        }

        ChunkAccess chunk = level.getChunk(origin);
        ChunkGenerator chunkGenerator = context.chunkGenerator();
        RandomState randomState = level.getLevel().getChunkSource().randomState();

        // 既存ワールド再読み込み時にもチャンク参照から大穴アンカーを復元
        syncChunkSinkholeReferences(level, chunk);

        int startX = origin.getX();
        int startZ = origin.getZ();
        int maxBuildY = level.getMaxBuildHeight() - 1;

        List<SinkholeAnchor> nearbySinkholes = getSinkholesNear(startX + 8, startZ + 8, 450.0);
        List<DelaunayTriangle> regionTriangles = getOrBuildDelaunayMesh(
                startX + 8, startZ + 8, seed, level, chunkGenerator, randomState
        );

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState blackWater = ModFluids.BLACK_WATER_BLOCK.get().defaultBlockState();
        BlockState gravel = Blocks.GRAVEL.defaultBlockState();
        BlockState coarseDirt = Blocks.COARSE_DIRT.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cryingObsidian = Blocks.CRYING_OBSIDIAN.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState abyssalStone = ModBlocks.ABYSSAL_STONE.get().defaultBlockState();
        BlockState extinctMagma = ModBlocks.EXTINCT_MAGMA_BLOCK.get().defaultBlockState();
        BlockState seethingObsidian = ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState();
        BlockState mud = Blocks.MUD.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState kelpPlant = Blocks.KELP_PLANT.defaultBlockState();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int lx = 0; lx < 16; lx++) {
            int wx = startX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = startZ + lz;

                pos.set(wx, SEA_LEVEL, wz);
                if (!level.getBiome(pos).is(ModBiomes.BLACK_SEA)) {
                    continue;
                }

                MeshSample sample = evaluateDelaunayMeshAt(
                        wx, wz, seed, level, chunkGenerator, randomState, nearbySinkholes, regionTriangles
                );

                int baseLayerTopY = Mth.clamp(sample.surfaceTopY, 34, 88);
                int baseLayerBottomY = baseLayerTopY - BASE_LAYER_THICKNESS;

                int clearStartY = Math.max(SEA_LEVEL, baseLayerTopY + 1);
                for (int y = maxBuildY; y >= clearStartY; y--) {
                    pos.set(wx, y, wz);
                    if (!chunk.getBlockState(pos).isAir()) {
                        chunk.setBlockState(pos, air, false);
                    }
                }
                for (int y = SEA_LEVEL - 1; y > baseLayerTopY; y--) {
                    pos.set(wx, y, wz);
                    if (!chunk.getBlockState(pos).is(Blocks.WATER)) {
                        chunk.setBlockState(pos, water, false);
                    }
                }

                BlockState topSurfaceBlock = deepslate;

                for (int y = baseLayerTopY; y >= baseLayerBottomY; y--) {
                    pos.set(wx, y, wz);

                    if (sample.isBaseLayerOpening) {
                        if (y >= SEA_LEVEL) {
                            chunk.setBlockState(pos, air, false);
                        } else if (sample.isGiantSinkMain || sample.isGiantSinkRimCrack) {
                            chunk.setBlockState(pos, (y >= Math.min(baseLayerTopY - 1, SEA_LEVEL - 1)) ? water : blackWater, false);
                        } else {
                            chunk.setBlockState(pos, (y >= Math.min(baseLayerTopY, SEA_LEVEL - 1)) ? water : blackWater, false);
                        }
                        continue;
                    }

                    BlockState chosen = selectBaseLayerBlock(
                            wx, y, wz, seed,
                            sample.isObsidianBand,
                            deepslate, obsidian, cryingObsidian, smoothBasalt, abyssalStone, extinctMagma, seethingObsidian
                    );
                    if (y == baseLayerTopY) {
                        topSurfaceBlock = chosen;
                    }
                    chunk.setBlockState(pos, chosen, false);
                }

                boolean canReplaceSurface = topSurfaceBlock.is(Blocks.DEEPSLATE) || topSurfaceBlock.is(ModBlocks.ABYSSAL_STONE.get());

                if (!sample.isBaseLayerOpening && !sample.isObsidianBand && sample.nearestSinkDist > (SINK_MAIN_RADIUS + 2.0) && canReplaceSurface) {
                    double gravelWarpX = fbm2D(wx * 0.035, wz * 0.035, seed + 451L, 2) * 8.0;
                    double gravelWarpZ = fbm2D(wx * 0.035, wz * 0.035, seed + 457L, 2) * 8.0;
                    double marbleWave = Math.abs(fbm2D((wx + gravelWarpX) * 0.038, (wz + gravelWarpZ) * 0.038, seed + 461L, 3));
                    boolean isDepositPatch = marbleWave < 0.095;

                    if (isDepositPatch) {
                        boolean isAboveWater = baseLayerTopY >= SEA_LEVEL;
                        BlockState depositBlock = isAboveWater ? coarseDirt : gravel;

                        pos.set(wx, baseLayerTopY, wz);
                        chunk.setBlockState(pos, depositBlock, false);
                        if (marbleWave < 0.045 && baseLayerTopY - 1 >= baseLayerBottomY) {
                            pos.set(wx, baseLayerTopY - 1, wz);
                            BlockState belowState = chunk.getBlockState(pos);
                            if (belowState.is(Blocks.DEEPSLATE) || belowState.is(ModBlocks.ABYSSAL_STONE.get())) {
                                chunk.setBlockState(pos, depositBlock, false);
                            }
                        }

                        if (!isAboveWater) {
                            double kelpPatch = fbm2D(wx * 0.055, wz * 0.055, seed + 479L, 2);
                            double kelpSpot = hash2D(wx, wz, seed + 487L);
                            if (kelpPatch > 0.15 && kelpSpot > 0.25) {
                                int kelpHeight = 2 + (int) Math.floor(((kelpSpot - 0.25) / 0.75) * 7.0);
                                int topKelpY = Math.min(baseLayerTopY + kelpHeight, SEA_LEVEL - 2);
                                for (int ky = baseLayerTopY + 1; ky <= topKelpY; ky++) {
                                    pos.set(wx, ky, wz);
                                    if (ky == topKelpY) {
                                        int age = 18 + Math.abs((int) (hash2D(wx, wz, seed + 491L) * 7.0));
                                        chunk.setBlockState(pos, Blocks.KELP.defaultBlockState().setValue(KelpBlock.AGE, Mth.clamp(age, 18, 24)), false);
                                    } else {
                                        chunk.setBlockState(pos, kelpPlant, false);
                                    }
                                }
                            }
                        }
                    }
                }

                int cavityTopY = baseLayerBottomY - 1;
                int heightSpan = cavityTopY - ABYSS_FLOOR_Y + 1;
                if (heightSpan <= 0) {
                    continue;
                }
                boolean[] isCavityColumn = new boolean[heightSpan];

                for (int idx = 0; idx < heightSpan; idx++) {
                    int y = cavityTopY - idx;
                    isCavityColumn[idx] = isAbyssCavity(wx, y, wz, seed, cavityTopY, sample);
                }

                double sedimentPatch = fbm2D(wx * 0.032, wz * 0.032, seed + 503L, 3);
                int sedimentThickness = (sedimentPatch > 0.05)
                        ? Mth.clamp((int) Math.round((sedimentPatch - 0.05) * 14.0) + 2, 2, 10)
                        : 0;
                int mudSurfaceLayers = (sedimentThickness >= 5) ? 2 : 1;

                for (int idx = 0; idx < heightSpan; idx++) {
                    int y = cavityTopY - idx;
                    pos.set(wx, y, wz);

                    if (isCavityColumn[idx]) {
                        chunk.setBlockState(pos, blackWater, false);
                    } else {
                        int distFromCavityFloor = getDepthBelowCavity(isCavityColumn, idx, sedimentThickness);

                        if (sedimentThickness > 0 && distFromCavityFloor > 0 && distFromCavityFloor <= sedimentThickness) {
                            if (distFromCavityFloor <= mudSurfaceLayers) {
                                chunk.setBlockState(pos, mud, false);
                            } else {
                                chunk.setBlockState(pos, tuff, false);
                            }
                        } else {
                            BlockState wallBlock = selectErodedAbyssWall(wx, y, wz, seed, deepslate, abyssalStone);
                            chunk.setBlockState(pos, wallBlock, false);
                        }
                    }
                }
            }
        }

        return true;
    }

    private static void syncChunkSinkholeReferences(WorldGenLevel level, ChunkAccess chunk) {
        Registry<Structure> structureRegistry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure sinkholeStruct = structureRegistry.get(ModStructures.DARKNESS_SINKHOLE_KEY);
        if (sinkholeStruct == null) {
            return;
        }
        LongSet refChunks = chunk.getReferencesForStructure(sinkholeStruct);
        for (long packedChunkPos : refChunks) {
            int refChunkX = ChunkPos.getX(packedChunkPos);
            int refChunkZ = ChunkPos.getZ(packedChunkPos);
            if (!level.hasChunk(refChunkX, refChunkZ)) {
                continue;
            }
            ChunkAccess startChunk = level.getChunk(refChunkX, refChunkZ);
            StructureStart start = startChunk.getStartForStructure(sinkholeStruct);
            if (start == null || !start.isValid()) {
                continue;
            }
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof DarknessSinkholePiece sinkPiece) {
                    registerSinkholeAnchor(
                            sinkPiece.getCenterX(),
                            sinkPiece.getCenterZ(),
                            sinkPiece.getSinkRadius(),
                            sinkPiece.getRimSeed()
                    );
                }
            }
        }
    }

    private static List<SinkholeAnchor> getSinkholesNear(double x, double z, double maxRadius) {
        List<SinkholeAnchor> result = new ArrayList<>();
        double maxRadiusSq = maxRadius * maxRadius;
        for (SinkholeAnchor anchor : KNOWN_SINKHOLES.values()) {
            double dx = anchor.x - x;
            double dz = anchor.z - z;
            if ((dx * dx + dz * dz) <= maxRadiusSq) {
                result.add(anchor);
            }
        }
        return result;
    }

    private static List<DelaunayTriangle> getOrBuildDelaunayMesh(int centerX, int centerZ, long seed,
                                                                 WorldGenLevel level,
                                                                 ChunkGenerator chunkGenerator,
                                                                 RandomState randomState) {
        int regX = Mth.floor(centerX / MESH_REGION_SIZE);
        int regZ = Mth.floor(centerZ / MESH_REGION_SIZE);
        long regKey = ChunkPos.asLong(regX, regZ);

        List<DelaunayTriangle> cached = TRIANGLE_MESH_CACHE.get(regKey);
        if (cached != null) {
            return cached;
        }

        double minX = regX * MESH_REGION_SIZE - MESH_PADDING;
        double maxX = (regX + 1) * MESH_REGION_SIZE + MESH_PADDING;
        double minZ = regZ * MESH_REGION_SIZE - MESH_PADDING;
        double maxZ = (regZ + 1) * MESH_REGION_SIZE + MESH_PADDING;

        double regMidX = (regX + 0.5) * MESH_REGION_SIZE;
        double regMidZ = (regZ + 0.5) * MESH_REGION_SIZE;
        List<SinkholeAnchor> regionalSinkholes = getSinkholesNear(regMidX, regMidZ, 650.0);

        int minGx = Mth.floor(minX / CANDIDATE_GRID_SIZE);
        int maxGx = Mth.ceil(maxX / CANDIDATE_GRID_SIZE);
        int minGz = Mth.floor(minZ / CANDIDATE_GRID_SIZE);
        int maxGz = Mth.ceil(maxZ / CANDIDATE_GRID_SIZE);

        List<WaypointVertex> points = new ArrayList<>();

        for (int gx = minGx; gx <= maxGx; gx++) {
            for (int gz = minGz; gz <= maxGz; gz++) {
                double candX = (gx + 0.22 + (hash2D(gx, gz, seed + 1109L) * 0.5 + 0.5) * 0.56) * CANDIDATE_GRID_SIZE;
                double candZ = (gz + 0.22 + (hash2D(gx, gz, seed + 1117L) * 0.5 + 0.5) * 0.56) * CANDIDATE_GRID_SIZE;

                double minDistFromSinkRim = Double.MAX_VALUE;
                for (SinkholeAnchor sink : regionalSinkholes) {
                    double dRim = Math.hypot(candX - sink.x, candZ - sink.z) - sink.radius;
                    if (dRim < minDistFromSinkRim) {
                        minDistFromSinkRim = dRim;
                    }
                }

                if (minDistFromSinkRim < 10.0) {
                    continue;
                }

                double spawnProb;
                if (minDistFromSinkRim < Double.MAX_VALUE) {
                    double distBeyondRim = Math.max(0.0, minDistFromSinkRim - 10.0);
                    spawnProb = 0.96 * Math.exp(-distBeyondRim / 95.0) + 0.035;
                } else {
                    spawnProb = 0.045;
                }

                double roll = hash2D(gx, gz, seed + 1103L) * 0.5 + 0.5;
                if (roll < spawnProb) {
                    points.add(getOrCreateWaypointVertex(gx, gz, candX, candZ, seed, level, chunkGenerator, randomState));
                }
            }
        }

        List<DelaunayTriangle> builtMesh = triangulateBowyerWatson(points);
        TRIANGLE_MESH_CACHE.putIfAbsent(regKey, builtMesh);
        return TRIANGLE_MESH_CACHE.get(regKey);
    }

    private static WaypointVertex getOrCreateWaypointVertex(int gx, int gz, double wx, double wz, long seed,
                                                            WorldGenLevel level,
                                                            ChunkGenerator chunkGenerator,
                                                            RandomState randomState) {
        long key = ChunkPos.asLong(gx, gz);
        WaypointVertex cached = WAYPOINT_CACHE.get(key);
        if (cached != null) {
            return cached;
        }

        int originalGroundY = chunkGenerator.getBaseHeight(
                Mth.floor(wx),
                Mth.floor(wz),
                Heightmap.Types.OCEAN_FLOOR_WG,
                level,
                randomState
        );

        double adaptedY = (originalGroundY > SEA_LEVEL)
                ? SEA_LEVEL + (originalGroundY - SEA_LEVEL) * 0.60
                : originalGroundY;
        adaptedY = Mth.clamp(adaptedY, 38.0, 84.0);

        WaypointVertex created = new WaypointVertex(gx, gz, wx, adaptedY, wz);
        WAYPOINT_CACHE.putIfAbsent(key, created);
        return WAYPOINT_CACHE.get(key);
    }

    private static double getInterpolatedVanillaGroundY(int wx, int wz,
                                                        WorldGenLevel level,
                                                        ChunkGenerator chunkGenerator,
                                                        RandomState randomState) {
        int gx0 = Mth.floor(wx / 16.0);
        int gz0 = Mth.floor(wz / 16.0);
        double fx = (wx - gx0 * 16.0) / 16.0;
        double fz = (wz - gz0 * 16.0) / 16.0;

        int h00 = getCoarseGroundHeight(gx0, gz0, level, chunkGenerator, randomState);
        int h10 = getCoarseGroundHeight(gx0 + 1, gz0, level, chunkGenerator, randomState);
        int h01 = getCoarseGroundHeight(gx0, gz0 + 1, level, chunkGenerator, randomState);
        int h11 = getCoarseGroundHeight(gx0 + 1, gz0 + 1, level, chunkGenerator, randomState);

        return Mth.lerp(fz, Mth.lerp(fx, h00, h10), Mth.lerp(fx, h01, h11));
    }

    private static int getCoarseGroundHeight(int gx, int gz,
                                             WorldGenLevel level,
                                             ChunkGenerator chunkGenerator,
                                             RandomState randomState) {
        long key = ChunkPos.asLong(gx, gz);
        Integer cached = COARSE_GROUND_HEIGHT_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        int h = chunkGenerator.getBaseHeight(gx * 16, gz * 16, Heightmap.Types.OCEAN_FLOOR_WG, level, randomState);
        COARSE_GROUND_HEIGHT_CACHE.putIfAbsent(key, h);
        return h;
    }

    private static List<DelaunayTriangle> triangulateBowyerWatson(List<WaypointVertex> points) {
        if (points.size() < 3) {
            return List.of();
        }

        double midX = 0.0;
        double midZ = 0.0;
        for (WaypointVertex p : points) {
            midX += p.x;
            midZ += p.z;
        }
        midX /= points.size();
        midZ /= points.size();

        double span = 25000.0;
        WaypointVertex superA = new WaypointVertex(Integer.MIN_VALUE, 0, midX - span, SEA_LEVEL, midZ - span);
        WaypointVertex superB = new WaypointVertex(Integer.MIN_VALUE, 1, midX + span, SEA_LEVEL, midZ - span);
        WaypointVertex superC = new WaypointVertex(Integer.MIN_VALUE, 2, midX, SEA_LEVEL, midZ + span);

        List<DelaunayTriangle> triangles = new ArrayList<>();
        triangles.add(createTriangle(superA, superB, superC));

        List<DelaunayTriangle> badTriangles = new ArrayList<>();
        List<PolyEdge> allEdges = new ArrayList<>();

        for (WaypointVertex p : points) {
            badTriangles.clear();
            for (DelaunayTriangle tri : triangles) {
                if (tri.inCircumcircle(p)) {
                    badTriangles.add(tri);
                }
            }

            allEdges.clear();
            for (DelaunayTriangle bad : badTriangles) {
                allEdges.add(new PolyEdge(bad.a, bad.b));
                allEdges.add(new PolyEdge(bad.b, bad.c));
                allEdges.add(new PolyEdge(bad.c, bad.a));
            }

            triangles.removeAll(badTriangles);

            for (int i = 0; i < allEdges.size(); i++) {
                PolyEdge e1 = allEdges.get(i);
                boolean shared = false;
                for (int j = 0; j < allEdges.size(); j++) {
                    if (i != j && e1.sameAs(allEdges.get(j))) {
                        shared = true;
                        break;
                    }
                }
                if (!shared) {
                    triangles.add(createTriangle(e1.p1, e1.p2, p));
                }
            }
        }

        triangles.removeIf(tri ->
                tri.a == superA || tri.a == superB || tri.a == superC ||
                        tri.b == superA || tri.b == superB || tri.b == superC ||
                        tri.c == superA || tri.c == superB || tri.c == superC
        );

        return triangles;
    }

    private static DelaunayTriangle createTriangle(WaypointVertex v1, WaypointVertex v2, WaypointVertex v3) {
        WaypointVertex a = v1;
        WaypointVertex b = v2;
        WaypointVertex c = v3;
        double cross = (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
        if (cross < 0.0) {
            WaypointVertex tmp = b;
            b = c;
            c = tmp;
        }

        double d = 2.0 * (a.x * (b.z - c.z) + b.x * (c.z - a.z) + c.x * (a.z - b.z));
        double ux, uz, rSq;
        if (Math.abs(d) < 1e-9) {
            ux = (a.x + b.x + c.x) / 3.0;
            uz = (a.z + b.z + c.z) / 3.0;
            rSq = 1e18;
        } else {
            double aSq = a.x * a.x + a.z * a.z;
            double bSq = b.x * b.x + b.z * b.z;
            double cSq = c.x * c.x + c.z * c.z;
            ux = (aSq * (b.z - c.z) + bSq * (c.z - a.z) + cSq * (a.z - b.z)) / d;
            uz = (aSq * (c.x - b.x) + bSq * (a.x - c.x) + cSq * (b.x - a.x)) / d;
            double dx = a.x - ux;
            double dz = a.z - uz;
            rSq = dx * dx + dz * dz;
        }

        long hA = (a.gx * 73856093L) ^ (a.gz * 19349663L);
        long hB = (b.gx * 73856093L) ^ (b.gz * 19349663L);
        long hC = (c.gx * 73856093L) ^ (c.gz * 19349663L);
        long triSeed = hA + hB + hC;

        return new DelaunayTriangle(a, b, c, triSeed, ux, uz, rSq);
    }

    private static MeshSample evaluateDelaunayMeshAt(int wx, int wz, long seed,
                                                     WorldGenLevel level,
                                                     ChunkGenerator chunkGenerator,
                                                     RandomState randomState,
                                                     List<SinkholeAnchor> sinkholes,
                                                     List<DelaunayTriangle> triangles) {
        double minSinkSurfaceDist = 999.0;
        double minSinkCenterDist = 999.0;
        SinkholeAnchor nearestSink = null;
        double rimRoughness = valueNoise2D(wx * 0.14, wz * 0.14, seed + 2053L) * 2.5;

        for (SinkholeAnchor sink : sinkholes) {
            double dist = Math.hypot(wx - sink.x, wz - sink.z);
            double surfaceDist = (dist + rimRoughness) - sink.radius;
            if (surfaceDist < minSinkSurfaceDist) {
                minSinkSurfaceDist = surfaceDist;
                minSinkCenterDist = dist + rimRoughness;
                nearestSink = sink;
            }
        }

        boolean isGiantSinkMain = minSinkSurfaceDist < 0.0;
        boolean isGiantSinkRimCrack = false;

        if (!isGiantSinkMain && nearestSink != null && minSinkSurfaceDist < 28.0) {
            double dx = wx - nearestSink.x;
            double dz = wz - nearestSink.z;
            double angle = Math.atan2(dz, dx);
            if (angle < 0) angle += Math.PI * 2.0;

            double rotOffset = (hash2D((int) nearestSink.x, (int) nearestSink.z, nearestSink.rimSeed) * 0.5 + 0.5) * (Math.PI * 2.0);
            double shiftedAngle = (angle + rotOffset) % (Math.PI * 2.0);
            int spikeSlots = 14;
            double sectorAngle = (Math.PI * 2.0) / spikeSlots;
            int slotIdx = Mth.floor(shiftedAngle / sectorAngle);

            double jitterCenter = hash2D((int) nearestSink.x * 19 + slotIdx, (int) nearestSink.z * 23, nearestSink.rimSeed + 17L) * (sectorAngle * 0.28);
            double spikeCenterAngle = (slotIdx + 0.5) * sectorAngle + jitterCenter;

            double lengthRoll = hash2D((int) nearestSink.x * 31 + slotIdx, (int) nearestSink.z * 37, nearestSink.rimSeed + 31L) * 0.5 + 0.5;
            if (lengthRoll > 0.22) {
                double spikeLength = 8.0 + ((lengthRoll - 0.22) / 0.78) * 18.0;
                if (minSinkSurfaceDist <= spikeLength) {
                    double tipBend = valueNoise2D(wx * 0.18, wz * 0.18, seed + 2071L) * 0.025;
                    double angularDiff = Math.abs(shiftedAngle - spikeCenterAngle + tipBend);
                    double t = Mth.clamp(minSinkSurfaceDist / spikeLength, 0.0, 1.0);
                    double allowedHalfAngle = 0.095 * (1.0 - t);
                    if (angularDiff <= allowedHalfAngle) {
                        isGiantSinkRimCrack = true;
                    }
                }
            }
        }

        DelaunayTriangle matchedTri = null;
        double baryU = 0.0;
        double baryV = 0.0;
        double baryW = 0.0;

        for (DelaunayTriangle tri : triangles) {
            WaypointVertex a = tri.a;
            WaypointVertex b = tri.b;
            WaypointVertex c = tri.c;

            double denom = (b.z - c.z) * (a.x - c.x) + (c.x - b.x) * (a.z - c.z);
            if (Math.abs(denom) < 1e-6) continue;

            double u = ((b.z - c.z) * (wx - c.x) + (c.x - b.x) * (wz - c.z)) / denom;
            double v = ((c.z - a.z) * (wx - c.x) + (a.x - c.x) * (wz - c.z)) / denom;
            double w = 1.0 - u - v;

            if (u >= -1e-4 && v >= -1e-4 && w >= -1e-4) {
                matchedTri = tri;
                baryU = Mth.clamp(u, 0.0, 1.0);
                baryV = Mth.clamp(v, 0.0, 1.0);
                baryW = Mth.clamp(w, 0.0, 1.0);
                break;
            }
        }

        double polyHeight;
        double minEdgeDist;
        boolean isBasinLowered = false;

        if (matchedTri != null) {
            WaypointVertex a = matchedTri.a;
            WaypointVertex b = matchedTri.b;
            WaypointVertex c = matchedTri.c;

            polyHeight = baryU * a.y + baryV * b.y + baryW * c.y;

            double edgeJitterX = valueNoise2D(wx * 0.22, wz * 0.22, seed + 2027L) * 1.1;
            double edgeJitterZ = valueNoise2D(wx * 0.22, wz * 0.22, seed + 2039L) * 1.1;
            double qx = wx + edgeJitterX;
            double qz = wz + edgeJitterZ;

            double dAB = distToSegment(qx, qz, a.x, a.z, b.x, b.z);
            double dBC = distToSegment(qx, qz, b.x, b.z, c.x, c.z);
            double dCA = distToSegment(qx, qz, c.x, c.z, a.x, a.z);
            minEdgeDist = Math.min(dAB, Math.min(dBC, dCA));

            long ts = matchedTri.triSeed;
            double facetRoll = hash2D((int) (ts >> 16), (int) ts, seed + 4111L) * 0.5 + 0.5;
            double macroWaterZone = fbm2D((a.x + b.x + c.x) * 0.002, (a.z + b.z + c.z) * 0.002, seed + 4127L, 2) * 0.5 + 0.5;
            double waterBasinChance = 0.25 + macroWaterZone * 0.45;

            if (facetRoll < waterBasinChance && polyHeight >= (SEA_LEVEL - 2.0)) {
                isBasinLowered = true;
                double innerFactor = Mth.clamp((minEdgeDist - OBSIDIAN_BAND_HALF_WIDTH) / 3.5, 0.0, 1.0);
                double smoothInner = innerFactor * innerFactor * (3.0 - 2.0 * innerFactor);
                double basinFloorY = (SEA_LEVEL - 3.0) - (hash2D((int) ts, (int) (ts >> 8), seed + 4139L) * 0.5 + 0.5) * 3.0;
                polyHeight = Mth.lerp(smoothInner, polyHeight, basinFloorY);
            }
        } else {
            polyHeight = SEA_LEVEL - 2.0;
            minEdgeDist = 999.0;
        }

        int macroCellX = Mth.floor(wx / BlackSeaExpansionHelper.MACRO_CELL_SIZE);
        int macroCellZ = Mth.floor(wz / BlackSeaExpansionHelper.MACRO_CELL_SIZE);
        double circleCenterX = BlackSeaExpansionHelper.getCircleCenterX(macroCellX, macroCellZ, seed);
        double circleCenterZ = BlackSeaExpansionHelper.getCircleCenterZ(macroCellX, macroCellZ, seed);
        double distFromCircleCenter = Math.hypot(wx - circleCenterX, wz - circleCenterZ);
        double effectiveRadius = BlackSeaExpansionHelper.getEffectiveRadiusAt(wx, wz, seed);
        double distToPerimeter = effectiveRadius - distFromCircleCenter;

        if (distToPerimeter >= 0.0 && distToPerimeter < 48.0) {
            double vanillaGroundY = getInterpolatedVanillaGroundY(wx, wz, level, chunkGenerator, randomState);
            double edgeBlend = distToPerimeter / 48.0;
            double smoothEdge = edgeBlend * edgeBlend * (3.0 - 2.0 * edgeBlend);
            polyHeight = Mth.lerp(smoothEdge, vanillaGroundY, polyHeight);
        }

        if (minSinkCenterDist < 72.0) {
            double sinkBlend = Mth.clamp((minSinkCenterDist - SINK_MAIN_RADIUS) / (72.0 - SINK_MAIN_RADIUS), 0.0, 1.0);
            polyHeight = Mth.lerp(sinkBlend, SEA_LEVEL - 5.0, polyHeight);
        }

        boolean isObsidianBand = (minEdgeDist <= OBSIDIAN_BAND_HALF_WIDTH) && !isBasinLowered;
        double fissureHalfWidth = 0.95 + valueNoise2D(wx * 0.26, wz * 0.26, seed + 2083L) * 0.25;
        boolean isRavineCrack = isObsidianBand && (minEdgeDist <= fissureHalfWidth);
        boolean isBaseLayerOpening = isGiantSinkMain || isGiantSinkRimCrack || isRavineCrack;

        int surfaceTopY = (int) Math.round(polyHeight);
        int ravineBottomY = (surfaceTopY - BASE_LAYER_THICKNESS - 10)
                - Math.abs((int) Math.round(fbm2D(wx * 0.06, wz * 0.06, seed + 2089L, 2) * 5.0));

        return new MeshSample(
                isGiantSinkMain,
                isGiantSinkRimCrack,
                minSinkCenterDist,
                isObsidianBand,
                isRavineCrack,
                minEdgeDist,
                ravineBottomY,
                isBaseLayerOpening,
                surfaceTopY
        );
    }

    private static double distToSegment(double px, double pz, double x1, double z1, double x2, double z2) {
        double vx = x2 - x1;
        double vz = z2 - z1;
        double lenSq = vx * vx + vz * vz;
        if (lenSq < 1e-6) {
            return Math.hypot(px - x1, pz - z1);
        }
        double t = Mth.clamp(((px - x1) * vx + (pz - z1) * vz) / lenSq, 0.0, 1.0);
        double projX = x1 + t * vx;
        double projZ = z1 + t * vz;
        return Math.hypot(px - projX, pz - projZ);
    }

    private BlockState selectBaseLayerBlock(int x, int y, int z, long seed,
                                            boolean isObsidianBand,
                                            BlockState deepslate, BlockState obsidian, BlockState cryingObsidian,
                                            BlockState smoothBasalt, BlockState abyssalStone,
                                            BlockState extinctMagma, BlockState seethingObsidian) {
        double hsLengthMask = fbm2D(x * 0.011, z * 0.011, seed + 201L, 3);
        if (hsLengthMask > 0.28) {
            double hsBendX = fbm2D(x * 0.025, z * 0.025, seed + 293L, 2) * 12.0;
            double hsBendZ = fbm2D(x * 0.025, z * 0.025, seed + 299L, 2) * 12.0;
            double hsKinkX = valueNoise2D((x + hsBendX) * 0.085, (z + hsBendZ) * 0.085, seed + 301L) * 4.2
                    + valueNoise2D(x * 0.25, z * 0.25, seed + 307L) * 1.0;
            double hsKinkZ = valueNoise2D((x + hsBendX) * 0.085, (z + hsBendZ) * 0.085, seed + 309L) * 4.2
                    + valueNoise2D(x * 0.25, z * 0.25, seed + 313L) * 1.0;

            double hx = x + hsBendX + hsKinkX;
            double hz = z + hsBendZ + hsKinkZ;

            double hsCrack1 = cellularEdgeDistance2D(hx * 0.009, hz * 0.009, seed + 311L) * 60.0;
            double hsBranchGate1 = fbm2D(x * 0.032, z * 0.032, seed + 315L, 2);
            double hsCrack2 = (hsBranchGate1 > -0.10)
                    ? cellularEdgeDistance2D((hx - hz * 0.58) * 0.0145, (hz + hx * 0.58) * 0.0145, seed + 319L) * 38.0
                    : 999.0;
            double hsBranchGate2 = fbm2D(x * 0.042, z * 0.042, seed + 321L, 2);
            double hsCrack3 = (hsBranchGate2 > 0.16)
                    ? cellularEdgeDistance2D((hx + hz * 0.42) * 0.020, (hz - hx * 0.42) * 0.020, seed + 327L) * 28.0
                    : 999.0;

            double approxBlockDist = Math.min(hsCrack1, Math.min(hsCrack2 * 1.12, hsCrack3 * 1.18));
            double smoothBasaltRadius = 15.0 + fbm2D(x * 0.025, z * 0.025, seed + 323L, 2) * 5.0;

            if (approxBlockDist <= smoothBasaltRadius) {
                if (approxBlockDist <= 1.35) {
                    double roll = hash3D(x, y, z, seed + 331L) * 0.5 + 0.5;
                    if (roll < 0.60) {
                        return seethingObsidian;
                    } else if (roll < 0.75) {
                        return cryingObsidian;
                    } else {
                        return obsidian;
                    }
                }

                double erosionNoise = fbm3D(x * 0.22, y * 0.22, z * 0.22, seed + 337L, 2)
                        + valueNoise3D(x * 0.52, y * 0.52, z * 0.52, seed + 347L) * 0.35;
                double erosionReach = 5.2 + erosionNoise * 3.4;
                if (approxBlockDist <= erosionReach && erosionNoise > -0.32) {
                    return abyssalStone;
                }

                double magmaSpot = valueNoise3D(x * 0.20, y * 0.20, z * 0.20, seed + 353L);
                if (approxBlockDist > smoothBasaltRadius - 3.0 && magmaSpot > 0.56) {
                    return extinctMagma;
                }
                return smoothBasalt;
            }
        }

        return isObsidianBand ? obsidian : deepslate;
    }

    private BlockState selectErodedAbyssWall(int x, int y, int z, long seed,
                                             BlockState deepslate, BlockState abyssalStone) {
        double w1x = fbm3D(x * 0.075, y * 0.075, z * 0.075, seed + 601L, 3) * 7.0;
        double w1y = fbm3D(x * 0.075, y * 0.075, z * 0.075, seed + 607L, 3) * 7.0;
        double w1z = fbm3D(x * 0.075, y * 0.075, z * 0.075, seed + 613L, 3) * 7.0;

        double w2x = valueNoise3D((x + w1x) * 0.22, (y + w1y) * 0.22, (z + w1z) * 0.22, seed + 617L) * 3.2;
        double w2y = valueNoise3D((x + w1x) * 0.22, (y + w1y) * 0.22, (z + w1z) * 0.22, seed + 619L) * 3.2;
        double w2z = valueNoise3D((x + w1x) * 0.22, (y + w1y) * 0.22, (z + w1z) * 0.22, seed + 631L) * 3.2;

        double ex = x + w1x + w2x;
        double ey = y + w1y + w2y;
        double ez = z + w1z + w2z;

        double macro = fbm3D(ex * 0.045, ey * 0.045, ez * 0.045, seed + 641L, 4);
        double sharpBite = (0.5 - Math.abs(valueNoise3D(ex * 0.28, ey * 0.28, ez * 0.28, seed + 643L))) * 0.36;
        double microGrain = valueNoise3D(x * 0.55, y * 0.55, z * 0.55, seed + 647L) * 0.16;

        double combined = macro + sharpBite + microGrain;
        return (combined > 0.14) ? abyssalStone : deepslate;
    }

    private boolean isAbyssCavity(int x, int y, int z, long seed, int cavityTopY, MeshSample sample) {
        if (sample.isGiantSinkMain && y >= -26) {
            double shaftWallWobble = fbm3D(x * 0.08, y * 0.08, z * 0.08, seed + 173L, 2) * 3.2;
            if ((sample.nearestSinkDist + shaftWallWobble) < (SINK_MAIN_RADIUS - 1.5)) {
                return true;
            }
        }
        if (sample.isGiantSinkRimCrack && y >= (cavityTopY - 8)) {
            return true;
        }

        if (sample.isRavineCrack && y >= sample.ravineBottomY) {
            double depthProgress = (double) (cavityTopY + 1 - y) / Math.max(1, (cavityTopY + 1 - sample.ravineBottomY));
            double narrowHalfWidth = 1.15 * (1.0 - depthProgress * 0.70);
            if (sample.fissureDist <= narrowHalfWidth) {
                return true;
            }
        }

        double bottomSeal = 0.0;
        if (y < -39) {
            bottomSeal = (-39 - y) * 0.16;
        }
        double topSeal = 0.0;
        boolean underGiantSink = sample.nearestSinkDist < (SINK_MAIN_RADIUS + 2.0);
        int roofSealStart = cavityTopY - 4;
        if (y > roofSealStart && !underGiantSink) {
            topSeal = (y - roofSealStart) * 0.14;
        }

        double domeScale = 0.0052;
        double dWarpX = fbm3D(x * 0.015, y * 0.015, z * 0.015, seed + 901L, 2) * 12.0;
        double dWarpZ = fbm3D(x * 0.015, y * 0.015, z * 0.015, seed + 907L, 2) * 12.0;
        double sx = (x + dWarpX) * domeScale;
        double sz = (z + dWarpZ) * domeScale;
        int cellX = Mth.floor(sx);
        int cellZ = Mth.floor(sz);

        double domeSpawnRoll = hash2D(cellX, cellZ, seed + 911L);
        if (domeSpawnRoll > 0.72) {
            double centerX = (cellX + 0.25 + (hash2D(cellX, cellZ, seed + 919L) * 0.5 + 0.5) * 0.50) / domeScale;
            double centerZ = (cellZ + 0.25 + (hash2D(cellX, cellZ, seed + 929L) * 0.5 + 0.5) * 0.50) / domeScale;

            double dx = x - centerX;
            double dz = z - centerZ;
            double horizDist = Math.sqrt(dx * dx + dz * dz);

            double domeRadius = 42.0 + (hash2D(cellX, cellZ, seed + 937L) * 0.5 + 0.5) * 14.0;
            double floorY = -36.0;
            double apexY = Math.min(cavityTopY - 3, 46.0);

            if (horizDist < domeRadius && y >= floorY) {
                double normR = horizDist / domeRadius;
                double archHeight = Math.sqrt(Math.max(0.0, 1.0 - normR * normR));
                double wallRoughness = fbm3D(x * 0.04, y * 0.04, z * 0.04, seed + 941L, 2) * 4.5;
                double ceilingY = floorY + (apexY - floorY) * archHeight + wallRoughness;

                if (y <= ceilingY) {
                    return true;
                }
            }
        }

        double warpX = fbm3D(x * 0.014, y * 0.018, z * 0.014, seed + 701L, 2) * 14.0;
        double warpY = fbm3D(x * 0.014, y * 0.018, z * 0.014, seed + 709L, 2) * 8.0;
        double warpZ = fbm3D(x * 0.014, y * 0.018, z * 0.014, seed + 719L, 2) * 14.0;

        double wx = x + warpX;
        double wy = y + warpY;
        double wz = z + warpZ;

        double megaChamber = fbm3D(wx * 0.0125, wy * 0.019, wz * 0.0125, seed + 809L, 2);

        double tunnelA = Math.abs(fbm3D(wx * 0.016, wy * 0.022, wz * 0.016, seed + 821L, 2));
        double tunnelB = Math.abs(fbm3D(wx * 0.016, wy * 0.022, wz * 0.016, seed + 829L, 2));
        boolean isGiantTunnel = (tunnelA < 0.075 && tunnelB < 0.11);

        if (underGiantSink && y <= -16 && y >= -34) {
            return true;
        }

        double effectiveValue = megaChamber - bottomSeal - topSeal;
        return effectiveValue > 0.03 || (isGiantTunnel && bottomSeal < 0.45 && topSeal < 0.25);
    }

    private int getDepthBelowCavity(boolean[] isCavityColumn, int currentIdx, int maxCheck) {
        for (int offset = 1; offset <= maxCheck; offset++) {
            int checkIdx = currentIdx - offset;
            if (checkIdx < 0) {
                return -1;
            }
            if (isCavityColumn[checkIdx]) {
                return offset;
            }
        }
        return -1;
    }

    private static double cellularEdgeDistance2D(double x, double z, long seed) {
        int xi = Mth.floor(x);
        int zi = Mth.floor(z);
        double f1 = 100.0;
        double f2 = 100.0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int cx = xi + dx;
                int cz = zi + dz;

                double px = cx + 0.15 + (hash2D(cx, cz, seed) * 0.5 + 0.5) * 0.70;
                double pz = cz + 0.15 + (hash2D(cx, cz, seed + 53L) * 0.5 + 0.5) * 0.70;

                double dist = Math.sqrt((x - px) * (x - px) + (z - pz) * (z - pz));
                if (dist < f1) {
                    f2 = f1;
                    f1 = dist;
                } else if (dist < f2) {
                    f2 = dist;
                }
            }
        }
        return f2 - f1;
    }

    private record WaypointVertex(int gx, int gz, double x, double y, double z) {}

    private record PolyEdge(WaypointVertex p1, WaypointVertex p2) {
        boolean sameAs(PolyEdge other) {
            return (p1 == other.p1 && p2 == other.p2) || (p1 == other.p2 && p2 == other.p1);
        }
    }

    private record DelaunayTriangle(WaypointVertex a, WaypointVertex b, WaypointVertex c,
                                    long triSeed, double circumX, double circumZ, double circumRadiusSq) {
        boolean inCircumcircle(WaypointVertex p) {
            double dx = p.x - circumX;
            double dz = p.z - circumZ;
            return (dx * dx + dz * dz) < (circumRadiusSq - 1e-6);
        }
    }

    private record SinkholeAnchor(double x, double z, double radius, long rimSeed) {}

    private record MeshSample(boolean isGiantSinkMain, boolean isGiantSinkRimCrack, double nearestSinkDist,
                              boolean isObsidianBand, boolean isRavineCrack, double fissureDist,
                              int ravineBottomY, boolean isBaseLayerOpening, int surfaceTopY) {}

    private static double fbm2D(double x, double z, long seed, int octaves) {
        double sum = 0.0;
        double amp = 0.5;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += valueNoise2D(x * freq, z * freq, seed + i * 97L) * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    private static double fbm3D(double x, double y, double z, long seed, int octaves) {
        double sum = 0.0;
        double amp = 0.5;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += valueNoise3D(x * freq, y * freq, z * freq, seed + i * 131L) * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    private static double valueNoise2D(double x, double z, long seed) {
        int x0 = Mth.floor(x);
        int z0 = Mth.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);

        double n00 = hash2D(x0, z0, seed);
        double n10 = hash2D(x0 + 1, z0, seed);
        double n01 = hash2D(x0, z0 + 1, seed);
        double n11 = hash2D(x0 + 1, z0 + 1, seed);

        double nx0 = Mth.lerp(u, n00, n10);
        double nx1 = Mth.lerp(u, n01, n11);
        return Mth.lerp(v, nx0, nx1);
    }

    private static double valueNoise3D(double x, double y, double z, long seed) {
        int x0 = Mth.floor(x);
        int y0 = Mth.floor(y);
        int z0 = Mth.floor(z);
        double fx = x - x0;
        double fy = y - y0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fy * fy * (3.0 - 2.0 * fy);
        double w = fz * fz * (3.0 - 2.0 * fz);

        double c000 = hash3D(x0, y0, z0, seed);
        double c100 = hash3D(x0 + 1, y0, z0, seed);
        double c010 = hash3D(x0, y0 + 1, z0, seed);
        double c110 = hash3D(x0 + 1, y0 + 1, z0, seed);
        double c001 = hash3D(x0, y0, z0 + 1, seed);
        double c101 = hash3D(x0 + 1, y0, z0 + 1, seed);
        double c011 = hash3D(x0, y0 + 1, z0 + 1, seed);
        double c111 = hash3D(x0 + 1, y0 + 1, z0 + 1, seed);

        double x00 = Mth.lerp(u, c000, c100);
        double x10 = Mth.lerp(u, c010, c110);
        double x01 = Mth.lerp(u, c001, c101);
        double x11 = Mth.lerp(u, c011, c111);

        double y0v = Mth.lerp(v, x00, x10);
        double y1v = Mth.lerp(v, x01, x11);
        return Mth.lerp(w, y0v, y1v);
    }

    private static double hash2D(int x, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x80000000L - 1.0;
    }

    private static double hash3D(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 1442695041L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x80000000L - 1.0;
    }
}