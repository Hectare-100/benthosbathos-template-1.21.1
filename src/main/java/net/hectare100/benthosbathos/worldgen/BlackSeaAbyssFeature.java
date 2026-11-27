package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.Codec;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class BlackSeaAbyssFeature extends Feature<NoneFeatureConfiguration> {

    private static final int SEA_LEVEL = 63;

    // 高台ベース地表高度（Y=124）と広大な地下の海ゾーン（Y=72 ～ Y=-52：縦幅124マス）
    private static final double BASE_SURFACE_Y = 124.0;
    private static final int UNDERGROUND_SEA_TOP_Y = 72;
    private static final int ABYSS_FLOOR_Y = -52;

    // 周辺バイオームへ強力に食い込む外縁接続幅（外側140m先から黒曜石・玄武岩三角柱が浸食開始）
    private static final double OUTER_BLEND_DIST = 140.0;
    private static final double INNER_BLEND_DIST = 90.0;

    // 正三角柱の散布設定（サイズ大型化 ＋ 明確な段差・傾斜）
    private static final double PRISM_SCATTER_CELL = 26.0;
    private static final int PRISMS_PER_CELL = 2;
    private static final double MIN_PRISM_RADIUS = 12.0;
    private static final double MAX_PRISM_RADIUS = 42.0;

    // ダークネスシンクホール（すり鉢生成予定地・すぼみ大穴・スパイク亀裂）
    private static final double SINKHOLE_FUNNEL_RADIUS = 156.0;
    private static final int SINKHOLE_BASIN_FLOOR_Y = 84;
    private static final int SINKHOLE_WATER_LEVEL_Y = 74;

    // 地下の海（Y=72 ～ Y=-52）を構成する2段階の水没空洞グリッド
    private static final int CHAMBER_GRID_XZ = 52;
    private static final int CHAMBER_GRID_Y = 36;
    private static final int BUBBLE_GRID_XZ = 28;
    private static final int BUBBLE_GRID_Y = 24;

    private static volatile boolean loggedFirstPlacement = false;

    public BlackSeaAbyssFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        ChunkAccess chunk = level.getChunk(origin);
        ChunkGenerator generator = context.chunkGenerator();
        BiomeSource biomeSource = generator.getBiomeSource();
        RandomState randomState = level.getLevel().getChunkSource().randomState();
        Climate.Sampler sampler = randomState.sampler();

        long worldSeed = level.getSeed();
        BlackSeaCircleHelper.syncWorldSeed(worldSeed);

        int startX = origin.getX();
        int startZ = origin.getZ();
        int worldMaxY = chunk.getMaxBuildHeight() - 1;

        BlackSeaCircleHelper.SinkholeOrigin basin = BlackSeaCircleHelper.findNearestSinkhole(
                startX + 8, startZ + 8, worldSeed, biomeSource, sampler
        );

        boolean chunkHasBlackSea = chunk.getNoiseBiome(2, 16, 2).is(ModBiomes.BLACK_SEA)
                || chunk.getNoiseBiome(0, 16, 0).is(ModBiomes.BLACK_SEA)
                || chunk.getNoiseBiome(3, 16, 3).is(ModBiomes.BLACK_SEA);

        List<EquilateralPrism> prisms = collectEquilateralPrisms(
                level, generator, randomState, sampler, startX, startZ, basin, chunkHasBlackSea, worldSeed
        );

        List<WaterBubble> undergroundSeaCavities = collectUndergroundSeaCavities(startX, startZ, worldSeed);

        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cryingObsidian = Blocks.CRYING_OBSIDIAN.defaultBlockState();
        BlockState seethingObsidian = ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState abyssalStone = ModBlocks.ABYSSAL_STONE.get().defaultBlockState();
        BlockState coalOre = Blocks.DEEPSLATE_COAL_ORE.defaultBlockState();
        BlockState ironOre = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
        BlockState redstoneOre = Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState();
        BlockState lapisOre = Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState mud = Blocks.MUD.defaultBlockState();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean placedAny = false;

        for (int lx = 0; lx < 16; lx++) {
            int wx = startX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = startZ + lz;

                boolean isColBlackSea = chunk.getNoiseBiome(lx >> 2, 16, lz >> 2).is(ModBiomes.BLACK_SEA);
                double signedEdgeDist = BlackSeaCircleHelper.getSignedDistanceFromEdge(
                        wx + 0.5, wz + 0.5, worldSeed, sampler
                );
                if (isColBlackSea && signedEdgeDist < 48.0) {
                    signedEdgeDist = Math.max(signedEdgeDist, 48.0);
                }

                if (!isColBlackSea && signedEdgeDist < -OUTER_BLEND_DIST) {
                    continue;
                }
                placedAny = true;

                // =============================================================
                // 段階 1: 高台ベース地形高度の生成（Y=124前後）
                // =============================================================
                double baseTerrainY = evaluateBaseTerrainHeight(
                        level, generator, randomState, wx, wz, signedEdgeDist, worldSeed
                );

                // =============================================================
                // 段階 2: すり鉢状のシンクホール生成予定地の形成
                // =============================================================
                SinkholeFunnelState funnel = evaluateSinkholeFunnel(
                        wx + 0.5, wz + 0.5, baseTerrainY, basin
                );

                // =============================================================
                // 段階 3: 正三角柱の配置（シンクホール周りはすり鉢・大穴を最優先）
                // =============================================================
                double prismTopY = funnel.surfaceY;
                EquilateralPrism winningPrism = null;

                if (funnel.funnelPriority < 0.92) {
                    for (EquilateralPrism prism : prisms) {
                        if (prism.contains(wx + 0.5, wz + 0.5)) {
                            double candidateTopY = prism.sampleTopY(wx + 0.5, wz + 0.5);
                            if (candidateTopY > prismTopY) {
                                prismTopY = candidateTopY;
                                winningPrism = prism;
                            }
                        }
                    }
                }

                double finalSurfaceYDouble = Mth.lerp(funnel.funnelPriority, prismTopY, funnel.surfaceY);
                int surfaceY = (int) Math.round(finalSurfaceYDouble);

                // =============================================================
                // 段階 4: シンクホール中心からの直線ひび割れ判定
                // =============================================================
                SinkholeCrackHelper.CrackResult crack = SinkholeCrackHelper.evaluateCrack(basin, wx, wz);
                if (crack.isCrack()) {
                    surfaceY += crack.depthOffset();
                }

                // 地下の海の天井高度（外縁付近では自然に閉じて隣接バイオームへ漏れないようにする）
                int localSeaTopY = UNDERGROUND_SEA_TOP_Y;
                if (signedEdgeDist < 36.0) {
                    double edgeClampT = Mth.clamp((signedEdgeDist - 8.0) / 28.0, 0.0, 1.0);
                    localSeaTopY = (int) Math.round(Mth.lerp(edgeClampT, ABYSS_FLOOR_Y + 4.0, UNDERGROUND_SEA_TOP_Y));
                }

                // 元の地形（山岳・高台）の切れ端が上空に残らないよう、シンクホール周辺・黒海内は最上階までクリア
                int clearTop = (funnel.inShaft || funnel.funnelPriority > 0.0 || isColBlackSea)
                        ? worldMaxY
                        : Math.min(worldMaxY, Math.max(SEA_LEVEL + 64, surfaceY + 48));

                // =============================================================
                // A. ダークネスシンクホール竪穴（高台から地下の海まで垂直貫通）
                // =============================================================
                if (funnel.inShaft) {
                    for (int y = clearTop; y > SINKHOLE_BASIN_FLOOR_Y; y--) {
                        pos.set(wx, y, wz);
                        if (!chunk.getBlockState(pos).isAir()) {
                            chunk.setBlockState(pos, air, false);
                        }
                    }

                    for (int y = SINKHOLE_BASIN_FLOOR_Y; y >= ABYSS_FLOOR_Y; y--) {
                        pos.set(wx, y, wz);
                        if (y <= ABYSS_FLOOR_Y + 2) {
                            chunk.setBlockState(pos, (y == ABYSS_FLOOR_Y + 2) ? mud : tuff, false);
                            continue;
                        }

                        double throatFactor = computeShaftThroatFactor(y);
                        double allowedRadius = funnel.effectiveMouthRadius * throatFactor;

                        if (funnel.distToCenter <= allowedRadius) {
                            if (y > SINKHOLE_WATER_LEVEL_Y) {
                                chunk.setBlockState(pos, air, false);
                            } else {
                                chunk.setBlockState(pos, water, false);
                            }
                        } else if (y >= SINKHOLE_BASIN_FLOOR_Y - 3 && funnel.distToCenter <= allowedRadius + 3.5) {
                            // 竪穴の口元内壁：一番内側の縁を泣く黒曜石と煮える黒曜石で統一
                            double lipMix = hash3D(wx, y, wz, worldSeed + 509L);
                            chunk.setBlockState(pos, (lipMix > 0.0) ? seethingObsidian : cryingObsidian, false);
                        } else {
                            double wallMix = hash3D(wx >> 1, y >> 1, wz >> 1, worldSeed + 71L);
                            chunk.setBlockState(pos, (wallMix > 0.25) ? obsidian : ((wallMix > -0.2) ? deepslate : abyssalStone), false);
                        }
                    }
                    continue;
                }

                // =============================================================
                // B. 上部地殻層（surfaceY ～ localSeaTopY + 1）
                // =============================================================
                for (int y = clearTop; y > surfaceY; y--) {
                    pos.set(wx, y, wz);
                    if (!chunk.getBlockState(pos).isAir()) {
                        chunk.setBlockState(pos, air, false);
                    }
                }

                for (int y = surfaceY; y > localSeaTopY; y--) {
                    pos.set(wx, y, wz);
                    int depthFromTop = surfaceY - y;

                    if (crack.isCrack() && depthFromTop <= 2) {
                        chunk.setBlockState(pos, (depthFromTop == 0) ? crack.blockState() : obsidian, false);
                    } else if (funnel.funnelPriority >= 0.45) {
                        chunk.setBlockState(pos, pickFunnelBlock(
                                funnel, wx, y, wz, depthFromTop, worldSeed,
                                obsidian, cryingObsidian, seethingObsidian, smoothBasalt, abyssalStone, deepslate
                        ), false);
                    } else if (winningPrism != null) {
                        chunk.setBlockState(pos, winningPrism.sampleLayerBlock(
                                wx, y, wz, depthFromTop, worldSeed,
                                obsidian, cryingObsidian, seethingObsidian,
                                smoothBasalt, deepslate, abyssalStone,
                                coalOre, ironOre, redstoneOre, lapisOre
                        ), false);
                    } else {
                        if (depthFromTop <= 1) {
                            double n = valueNoise2D(wx * 0.14, wz * 0.14, worldSeed + 101L);
                            chunk.setBlockState(pos, (n > 0.05) ? smoothBasalt : deepslate, false);
                        } else if (depthFromTop <= 8) {
                            chunk.setBlockState(pos, abyssalStone, false);
                        } else {
                            chunk.setBlockState(pos, deepslate, false);
                        }
                    }
                }

                // =============================================================
                // C. 広大な地下の海ゾーン（localSeaTopY ～ ABYSS_FLOOR_Y）
                // =============================================================
                for (int y = localSeaTopY; y >= ABYSS_FLOOR_Y; y--) {
                    pos.set(wx, y, wz);
                    if (y <= ABYSS_FLOOR_Y + 2) {
                        chunk.setBlockState(pos, (y == ABYSS_FLOOR_Y + 2) ? mud : tuff, false);
                    } else if (signedEdgeDist >= 8.0 && isInsideAnyBubble(undergroundSeaCavities, wx, y, wz)) {
                        chunk.setBlockState(pos, water, false);
                    } else {
                        double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                        chunk.setBlockState(pos, (deepMix > 0.35) ? abyssalStone : deepslate, false);
                    }
                }
            }
        }

        if (placedAny && !loggedFirstPlacement) {
            loggedFirstPlacement = true;
            BenthosBathos.LOGGER.info("[BenthosBathos] BlackSeaAbyssFeature generated at ({}, {}), sinkhole={}",
                    startX, startZ, (basin != null) ? (basin.centerX() + "," + basin.centerZ()) : "none");
        }

        return placedAny;
    }

    // =========================================================================
    // 段階 1: 高台ベース地形高度の生成（BASE_SURFACE_Y = 124.0）
    // =========================================================================

    private double evaluateBaseTerrainHeight(WorldGenLevel level, ChunkGenerator generator,
                                             RandomState randomState, int wx, int wz,
                                             double signedEdgeDist, long seed) {
        int vanillaHeight = generator.getBaseHeight(wx, wz, Heightmap.Types.OCEAN_FLOOR_WG, level, randomState);
        if (signedEdgeDist <= -OUTER_BLEND_DIST) {
            return vanillaHeight;
        }

        double n1 = valueNoise2D(wx * 0.016, wz * 0.016, seed + 211L) * 7.5;
        double n2 = valueNoise2D(wx * 0.045, wz * 0.045, seed + 223L) * 3.0;
        double baseY = BASE_SURFACE_Y + n1 + n2;

        if (signedEdgeDist >= INNER_BLEND_DIST) {
            return baseY;
        }

        double blendT = Mth.clamp(
                (signedEdgeDist + OUTER_BLEND_DIST) / (OUTER_BLEND_DIST + INNER_BLEND_DIST),
                0.0, 1.0
        );
        double smoothAlpha = blendT * blendT * (3.0 - 2.0 * blendT);
        return Mth.lerp(smoothAlpha, vanillaHeight, baseY);
    }

    // =========================================================================
    // 段階 2: すり鉢状のシンクホール生成予定地の形成
    // =========================================================================

    private record SinkholeFunnelState(
            double surfaceY,
            double funnelPriority,
            boolean inShaft,
            double effectiveMouthRadius,
            double distToCenter,
            double spikeRay
    ) {}

    private SinkholeFunnelState evaluateSinkholeFunnel(double wx, double wz, double baseTerrainY,
                                                       @Nullable BlackSeaCircleHelper.SinkholeOrigin basin) {
        if (basin == null) {
            return new SinkholeFunnelState(baseTerrainY, 0.0, false, 0.0, Double.MAX_VALUE, 0.0);
        }

        double dx = wx - basin.centerX();
        double dz = wz - basin.centerZ();
        double dist = Math.hypot(dx, dz);

        if (dist >= SINKHOLE_FUNNEL_RADIUS) {
            return new SinkholeFunnelState(baseTerrainY, 0.0, false, 0.0, dist, 0.0);
        }

        double angle = Math.atan2(dz, dx);
        double spikeRay = computePureSpikeFactor(angle, basin.seed());
        double spikeOffset = -1.5 + spikeRay * 16.0;
        double mouthRadius = basin.sinkholeRadius() + spikeOffset;

        boolean inShaft = dist < mouthRadius;

        double t = Mth.clamp((dist - mouthRadius) / Math.max(1.0, SINKHOLE_FUNNEL_RADIUS - mouthRadius), 0.0, 1.0);
        double funnelCurve = Math.pow(t, 1.35);
        double funnelY = Mth.lerp(funnelCurve, SINKHOLE_BASIN_FLOOR_Y, baseTerrainY);

        double rayReach = mouthRadius + 48.0 * spikeRay;
        if (dist < rayReach && spikeRay > 0.22) {
            double rayT = 1.0 - Mth.clamp((dist - mouthRadius) / Math.max(1.0, rayReach - mouthRadius), 0.0, 1.0);
            funnelY -= rayT * rayT * spikeRay * 15.0;
        }

        double priorityStart = mouthRadius + 46.0;
        double funnelPriority;
        if (dist <= priorityStart) {
            funnelPriority = 1.0;
        } else {
            double pt = 1.0 - Mth.clamp((dist - priorityStart) / (SINKHOLE_FUNNEL_RADIUS - priorityStart), 0.0, 1.0);
            funnelPriority = pt * pt * (3.0 - 2.0 * pt);
        }

        return new SinkholeFunnelState(funnelY, funnelPriority, inShaft, mouthRadius, dist, spikeRay);
    }

    private static BlockState pickFunnelBlock(SinkholeFunnelState funnel, int wx, int y, int wz,
                                              int depthFromTop, long seed,
                                              BlockState obsidian, BlockState cryingObsidian,
                                              BlockState seethingObsidian, BlockState smoothBasalt,
                                              BlockState abyssalStone, BlockState deepslate) {
        double rimDist = funnel.distToCenter - funnel.effectiveMouthRadius;
        double n = hash3D(wx >> 1, y >> 1, wz >> 1, seed + 503L);
        double detail = hash3D(wx, y, wz, seed + 521L);

        // 1. シンクホールの一番内側の縁（0〜3.5ブロック）：泣く黒曜石と煮える黒曜石のみで形成
        if (rimDist < 3.5) {
            if (depthFromTop <= 2) {
                return (detail > 0.0) ? seethingObsidian : cryingObsidian;
            }
            return (n > 0.0) ? obsidian : smoothBasalt;
        }

        // 2. その外側を取り囲む通常黒曜石の縁取りリング（3.5〜12ブロック＆スパイク先端）
        if (rimDist < 12.0 || (funnel.spikeRay > 0.50 && rimDist < 30.0)) {
            if (depthFromTop <= 2) {
                return obsidian;
            }
            return (n > 0.12) ? obsidian : smoothBasalt;
        }

        // 3. すり鉢斜面の外側
        if (depthFromTop <= 2) {
            return (n > 0.25) ? smoothBasalt : deepslate;
        } else if (depthFromTop <= 8) {
            return (n > 0.0) ? abyssalStone : deepslate;
        }
        return deepslate;
    }

    // =========================================================================
    // 段階 3: 正三角柱（3種類・最上層3種限定・全層間割り込み）
    // =========================================================================

    private enum PrismType {
        OBSIDIAN,   // 25%
        DEEPSLATE,  // 62.5%
        MINE        // 12.5%
    }

    private static final int LAYER_INTRUSION_DEEPSLATE = 1;
    private static final int LAYER_INTRUSION_BASALT = 2;

    private static final int LAYER_OBS_OBSIDIAN = 10;
    private static final int LAYER_OBS_BASALT = 11;
    private static final int LAYER_OBS_MIXED = 12;

    private static final int LAYER_DEEP_DEEPSLATE = 20;
    private static final int LAYER_DEEP_BASALT = 21;
    private static final int LAYER_DEEP_ABYSSAL = 22;

    private static final int LAYER_MINE_DEEPSLATE = 30;
    private static final int LAYER_MINE_COAL = 31;
    private static final int LAYER_MINE_IRON = 32;
    private static final int LAYER_MINE_REDSTONE = 33;
    private static final int LAYER_MINE_LAPIS = 34;

    private static final class EquilateralPrism {
        final double ax, az, ay;
        final double bx, bz, by;
        final double cx, cz, cy;
        final double minX, maxX, minZ, maxZ;
        final double invDet;
        final PrismType prismType;
        final int[] layerIds;
        final int[] layerEndDepths;

        EquilateralPrism(double centerX, double centerZ, double radius, double rotation,
                         double centerTopY, double gradX, double gradZ,
                         PrismType prismType, long layerSeed) {
            double a0 = rotation;
            double a1 = rotation + (2.0 * Math.PI / 3.0);
            double a2 = rotation + (4.0 * Math.PI / 3.0);

            this.ax = centerX + Math.cos(a0) * radius;
            this.az = centerZ + Math.sin(a0) * radius;
            this.bx = centerX + Math.cos(a1) * radius;
            this.bz = centerZ + Math.sin(a1) * radius;
            this.cx = centerX + Math.cos(a2) * radius;
            this.cz = centerZ + Math.sin(a2) * radius;

            this.ay = centerTopY + (this.ax - centerX) * gradX + (this.az - centerZ) * gradZ;
            this.by = centerTopY + (this.bx - centerX) * gradX + (this.bz - centerZ) * gradZ;
            this.cy = centerTopY + (this.cx - centerX) * gradX + (this.cz - centerZ) * gradZ;

            this.minX = Math.min(ax, Math.min(bx, cx));
            this.maxX = Math.max(ax, Math.max(bx, cx));
            this.minZ = Math.min(az, Math.min(bz, cz));
            this.maxZ = Math.max(az, Math.max(bz, cz));

            double det = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz);
            this.invDet = (Math.abs(det) < 1e-9) ? 0.0 : (1.0 / det);
            this.prismType = prismType;

            int[] tempIds = new int[56];
            int[] tempEnds = new int[56];
            int count = 0;
            int depth = 0;
            int prevLayer = -1;

            while (depth < 100 && count < tempIds.length) {
                long stepSeed = layerSeed + count * 104729L;
                int chosenLayer;

                if (count == 0) {
                    chosenLayer = pickTopSurfaceLayer(prismType, stepSeed);
                } else {
                    chosenLayer = pickNextLayerWithIntrusion(prismType, prevLayer, stepSeed);
                }

                int thickness = pickLayerThickness(chosenLayer, stepSeed + 31L);
                depth += thickness;
                tempIds[count] = chosenLayer;
                tempEnds[count] = depth;
                prevLayer = chosenLayer;
                count++;
            }

            this.layerIds = new int[count];
            this.layerEndDepths = new int[count];
            System.arraycopy(tempIds, 0, this.layerIds, 0, count);
            System.arraycopy(tempEnds, 0, this.layerEndDepths, 0, count);
        }

        boolean contains(double px, double pz) {
            if (px < minX || px > maxX || pz < minZ || pz > maxZ || invDet == 0.0) {
                return false;
            }
            double w1 = ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) * invDet;
            if (w1 < 0.0) return false;
            double w2 = ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) * invDet;
            if (w2 < 0.0) return false;
            double w3 = 1.0 - w1 - w2;
            return w3 >= 0.0;
        }

        double sampleTopY(double px, double pz) {
            double w1 = ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) * invDet;
            double w2 = ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) * invDet;
            double w3 = 1.0 - w1 - w2;
            return w1 * ay + w2 * by + w3 * cy;
        }

        BlockState sampleLayerBlock(int wx, int y, int wz, int depthFromTop, long seed,
                                    BlockState obsidian, BlockState cryingObsidian, BlockState seethingObsidian,
                                    BlockState smoothBasalt, BlockState deepslate, BlockState abyssalStone,
                                    BlockState coalOre, BlockState ironOre, BlockState redstoneOre, BlockState lapisOre) {
            int layerId = layerIds[layerIds.length - 1];
            for (int i = 0; i < layerIds.length; i++) {
                if (depthFromTop < layerEndDepths[i]) {
                    layerId = layerIds[i];
                    break;
                }
            }

            return switch (layerId) {
                case LAYER_INTRUSION_DEEPSLATE -> deepslate;
                case LAYER_INTRUSION_BASALT -> smoothBasalt;

                case LAYER_OBS_OBSIDIAN -> obsidian;
                case LAYER_OBS_BASALT -> smoothBasalt;
                case LAYER_OBS_MIXED -> (hash3D(wx, y, wz, seed + 301L) > 0.0) ? seethingObsidian : cryingObsidian;

                case LAYER_DEEP_DEEPSLATE -> deepslate;
                case LAYER_DEEP_BASALT -> smoothBasalt;
                case LAYER_DEEP_ABYSSAL -> abyssalStone;

                case LAYER_MINE_DEEPSLATE -> deepslate;
                case LAYER_MINE_COAL -> (hash3D(wx, y, wz, seed + 311L) > -0.05) ? coalOre : deepslate;
                case LAYER_MINE_IRON -> (hash3D(wx, y, wz, seed + 313L) > -0.05) ? ironOre : deepslate;
                case LAYER_MINE_REDSTONE -> (hash3D(wx, y, wz, seed + 317L) > -0.05) ? redstoneOre : deepslate;
                case LAYER_MINE_LAPIS -> (hash3D(wx, y, wz, seed + 331L) > -0.05) ? lapisOre : deepslate;

                default -> deepslate;
            };
        }

        private static int pickTopSurfaceLayer(PrismType type, long seed) {
            double r = hash01(seed);
            return switch (type) {
                case OBSIDIAN -> (r < 0.55) ? LAYER_OBS_OBSIDIAN : LAYER_OBS_BASALT;
                case DEEPSLATE -> (r < 0.65) ? LAYER_DEEP_DEEPSLATE : LAYER_DEEP_BASALT;
                case MINE -> (r < 0.80) ? LAYER_MINE_DEEPSLATE : LAYER_INTRUSION_BASALT;
            };
        }

        private static boolean isOreLayer(int layerId) {
            return layerId == LAYER_MINE_COAL || layerId == LAYER_MINE_IRON
                    || layerId == LAYER_MINE_REDSTONE || layerId == LAYER_MINE_LAPIS;
        }

        private static int pickNextLayerWithIntrusion(PrismType type, int prevLayer, long seed) {
            double intrudeRoll = hash01(seed + 17L);
            double intrudeKind = hash01(seed + 43L);

            if (isOreLayer(prevLayer)) {
                return (intrudeKind < 0.82) ? LAYER_INTRUSION_DEEPSLATE : LAYER_INTRUSION_BASALT;
            }

            if (intrudeRoll < 0.42) {
                boolean prevIsBasalt = (prevLayer == LAYER_INTRUSION_BASALT
                        || prevLayer == LAYER_OBS_BASALT || prevLayer == LAYER_DEEP_BASALT);
                if (prevIsBasalt) {
                    return LAYER_INTRUSION_DEEPSLATE;
                }
                return (intrudeKind < 0.58) ? LAYER_INTRUSION_DEEPSLATE : LAYER_INTRUSION_BASALT;
            }

            double r = hash01(seed);
            return switch (type) {
                case OBSIDIAN -> {
                    int wObs = (prevLayer == LAYER_OBS_OBSIDIAN) ? 0 : 30;
                    int wBas = (prevLayer == LAYER_OBS_BASALT || prevLayer == LAYER_INTRUSION_BASALT) ? 0 : 40;
                    int wMix = (prevLayer == LAYER_OBS_MIXED) ? 0 : 30;
                    int total = wObs + wBas + wMix;
                    double pick = r * total;
                    if (pick < wObs) yield LAYER_OBS_OBSIDIAN;
                    if (pick < wObs + wBas) yield LAYER_OBS_BASALT;
                    yield LAYER_OBS_MIXED;
                }
                case DEEPSLATE -> {
                    int wDeep = 60;
                    int wBas = (prevLayer == LAYER_DEEP_BASALT || prevLayer == LAYER_INTRUSION_BASALT) ? 0 : 30;
                    int wAby = (prevLayer == LAYER_DEEP_ABYSSAL) ? 0 : 10;
                    int total = wDeep + wBas + wAby;
                    double pick = r * total;
                    if (pick < wDeep) yield LAYER_DEEP_DEEPSLATE;
                    if (pick < wDeep + wBas) yield LAYER_DEEP_BASALT;
                    yield LAYER_DEEP_ABYSSAL;
                }
                case MINE -> {
                    double pick = r * 110.0;
                    if (pick < 90.0) yield LAYER_MINE_DEEPSLATE;
                    if (pick < 95.0) yield LAYER_MINE_COAL;
                    if (pick < 100.0) yield LAYER_MINE_IRON;
                    if (pick < 105.0) yield LAYER_MINE_REDSTONE;
                    yield LAYER_MINE_LAPIS;
                }
            };
        }

        private static int pickLayerThickness(int layerId, long seed) {
            double r = hash01(seed);
            return switch (layerId) {
                case LAYER_INTRUSION_DEEPSLATE -> 2 + (int) (r * 4.0);
                case LAYER_INTRUSION_BASALT -> 1 + (int) (r * 3.0);
                case LAYER_OBS_OBSIDIAN -> 2 + (int) (r * 2.0);
                case LAYER_OBS_BASALT -> 4 + (int) (r * 4.0);
                case LAYER_OBS_MIXED -> 1 + (int) (r * 2.0);
                case LAYER_DEEP_DEEPSLATE -> 8 + (int) (r * 5.0);
                case LAYER_DEEP_BASALT -> 1 + (int) (r * 2.0);
                case LAYER_DEEP_ABYSSAL -> 1 + (int) (r * 3.0);
                case LAYER_MINE_DEEPSLATE -> 3 + (int) (r * 4.0);
                case LAYER_MINE_COAL -> 2 + (int) (r * 2.0);
                case LAYER_MINE_IRON -> 1 + (int) (r * 2.0);
                case LAYER_MINE_REDSTONE -> 3 + (int) (r * 2.0);
                case LAYER_MINE_LAPIS -> 2 + (int) (r * 4.0);
                default -> 4;
            };
        }
    }

    private List<EquilateralPrism> collectEquilateralPrisms(WorldGenLevel level, ChunkGenerator generator,
                                                            RandomState randomState, Climate.Sampler sampler,
                                                            int startX, int startZ,
                                                            @Nullable BlackSeaCircleHelper.SinkholeOrigin basin,
                                                            boolean forceActive, long seed) {
        int searchPad = (int) Math.ceil(MAX_PRISM_RADIUS + 4.0);
        int cMinX = Mth.floor((startX - searchPad) / PRISM_SCATTER_CELL);
        int cMaxX = Mth.floor((startX + 16 + searchPad) / PRISM_SCATTER_CELL);
        int cMinZ = Mth.floor((startZ - searchPad) / PRISM_SCATTER_CELL);
        int cMaxZ = Mth.floor((startZ + 16 + searchPad) / PRISM_SCATTER_CELL);

        List<EquilateralPrism> list = new ArrayList<>(36);

        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                for (int k = 0; k < PRISMS_PER_CELL; k++) {
                    long pSeed = seed + k * 7919L;

                    double centerX = (cx + 0.5 + hash2D(cx, cz, pSeed + 11L) * 0.48) * PRISM_SCATTER_CELL;
                    double centerZ = (cz + 0.5 + hash2D(cx, cz, pSeed + 17L) * 0.48) * PRISM_SCATTER_CELL;

                    double edgeDist = BlackSeaCircleHelper.getSignedDistanceFromEdge(centerX, centerZ, seed, sampler);
                    if (forceActive && edgeDist < 48.0) {
                        edgeDist = 48.0;
                    }
                    if (edgeDist < -OUTER_BLEND_DIST) {
                        continue;
                    }

                    double baseH = evaluateBaseTerrainHeight(
                            level, generator, randomState,
                            Mth.floor(centerX), Mth.floor(centerZ), edgeDist, seed
                    );
                    SinkholeFunnelState funnelAtCenter = evaluateSinkholeFunnel(centerX, centerZ, baseH, basin);

                    if (funnelAtCenter.inShaft || funnelAtCenter.funnelPriority > 0.45) {
                        continue;
                    }

                    double edgeScale = Mth.clamp(
                            (edgeDist + OUTER_BLEND_DIST) / (OUTER_BLEND_DIST + INNER_BLEND_DIST * 0.6),
                            0.35, 1.0
                    );
                    double sinkholeAtten = 1.0 - funnelAtCenter.funnelPriority;

                    double sizeRoll = hash2D(cx, cz, pSeed + 23L) * 0.5 + 0.5;
                    double spreadSize = Math.pow(sizeRoll, 1.2);
                    double radius = Mth.lerp(spreadSize, MIN_PRISM_RADIUS, MAX_PRISM_RADIUS)
                            * Mth.lerp(sinkholeAtten, 0.55, 1.0);

                    double liftRoll = hash2D(cx, cz, pSeed + 29L) * 0.5 + 0.5;
                    double prismLift = (4.0 + liftRoll * 14.0) * edgeScale * sinkholeAtten;

                    double slopeAngle = hash2D(cx, cz, pSeed + 31L) * Math.PI * 2.0;
                    double slopeGrade = (hash2D(cx, cz, pSeed + 37L) * 0.5 + 0.5) * 0.24 * edgeScale * sinkholeAtten;
                    double gradX = Math.cos(slopeAngle) * slopeGrade;
                    double gradZ = Math.sin(slopeAngle) * slopeGrade;

                    double rotation = hash2D(cx, cz, pSeed + 41L) * Math.PI * 2.0;

                    double typeRoll = hash2D(cx, cz, pSeed + 53L) * 0.5 + 0.5;
                    PrismType prismType;
                    if (typeRoll < 0.25) {
                        prismType = PrismType.OBSIDIAN;
                    } else if (typeRoll < 0.875) {
                        prismType = PrismType.DEEPSLATE;
                    } else {
                        prismType = PrismType.MINE;
                    }

                    long layerSeed = ((long) cx * 918273L) ^ ((long) cz * 372619L) ^ pSeed;
                    list.add(new EquilateralPrism(
                            centerX, centerZ, radius, rotation,
                            funnelAtCenter.surfaceY + prismLift, gradX, gradZ,
                            prismType, layerSeed
                    ));
                }
            }
        }

        return list;
    }

    // =========================================================================
    // 補助計算（竪穴のすぼみ・スパイク亀裂・地下の海水没空洞・ノイズ）
    // =========================================================================

    private static double computeShaftThroatFactor(int y) {
        double t = Mth.clamp((double) (SINKHOLE_BASIN_FLOOR_Y - y) / (SINKHOLE_BASIN_FLOOR_Y - ABYSS_FLOOR_Y), 0.0, 1.0);
        return 1.0 - 0.34 * Math.sin(t * Math.PI * 0.85);
    }

    private static double computePureSpikeFactor(double angle, long seed) {
        double phase = (seed & 0xFFFFL) * 0.001;
        double w1 = Math.sin(angle * 7.0 + phase);
        double w2 = Math.cos(angle * 11.0 - phase * 1.4);
        double combined = Math.max(0.0, (w1 * 0.6 + w2 * 0.4));
        return Math.pow(combined, 1.8);
    }

    private record WaterBubble(double cx, double cy, double cz, double rx, double ry, double rz) {
        boolean contains(double x, double y, double z) {
            double dx = (x - cx) / rx;
            double dy = (y - cy) / ry;
            double dz = (z - cz) / rz;
            return (dx * dx + dy * dy + dz * dz) <= 1.0;
        }
    }

    private static List<WaterBubble> collectUndergroundSeaCavities(int startX, int startZ, long seed) {
        List<WaterBubble> list = new ArrayList<>(32);

        int cMinX = Math.floorDiv(startX - 44, CHAMBER_GRID_XZ);
        int cMaxX = Math.floorDiv(startX + 60, CHAMBER_GRID_XZ);
        int cMinZ = Math.floorDiv(startZ - 44, CHAMBER_GRID_XZ);
        int cMaxZ = Math.floorDiv(startZ + 60, CHAMBER_GRID_XZ);
        int cMinY = Math.floorDiv(ABYSS_FLOOR_Y, CHAMBER_GRID_Y);
        int cMaxY = Math.floorDiv(UNDERGROUND_SEA_TOP_Y, CHAMBER_GRID_Y);

        for (int gx = cMinX; gx <= cMaxX; gx++) {
            for (int gy = cMinY; gy <= cMaxY; gy++) {
                for (int gz = cMinZ; gz <= cMaxZ; gz++) {
                    if (hash3D(gx, gy, gz, seed + 601L) < -0.15) {
                        continue;
                    }
                    double cx = (gx + 0.5 + hash3D(gx, gy, gz, seed + 607L) * 0.35) * CHAMBER_GRID_XZ;
                    double cy = (gy + 0.5 + hash3D(gx, gy, gz, seed + 613L) * 0.25) * CHAMBER_GRID_Y;
                    double cz = (gz + 0.5 + hash3D(gx, gy, gz, seed + 617L) * 0.35) * CHAMBER_GRID_XZ;
                    double rx = 26.0 + (hash3D(gx, gy, gz, seed + 619L) * 0.5 + 0.5) * 16.0;
                    double ry = 18.0 + (hash3D(gx, gy, gz, seed + 631L) * 0.5 + 0.5) * 12.0;
                    double rz = 26.0 + (hash3D(gx, gy, gz, seed + 641L) * 0.5 + 0.5) * 16.0;
                    list.add(new WaterBubble(cx, cy, cz, rx, ry, rz));
                }
            }
        }

        int bMinX = Math.floorDiv(startX - 24, BUBBLE_GRID_XZ);
        int bMaxX = Math.floorDiv(startX + 40, BUBBLE_GRID_XZ);
        int bMinZ = Math.floorDiv(startZ - 24, BUBBLE_GRID_XZ);
        int bMaxZ = Math.floorDiv(startZ + 40, BUBBLE_GRID_XZ);
        int bMinY = Math.floorDiv(ABYSS_FLOOR_Y, BUBBLE_GRID_Y);
        int bMaxY = Math.floorDiv(UNDERGROUND_SEA_TOP_Y, BUBBLE_GRID_Y);

        for (int gx = bMinX; gx <= bMaxX; gx++) {
            for (int gy = bMinY; gy <= bMaxY; gy++) {
                for (int gz = bMinZ; gz <= bMaxZ; gz++) {
                    if (hash3D(gx, gy, gz, seed + 701L) < 0.0) {
                        continue;
                    }
                    double cx = (gx + 0.5 + hash3D(gx, gy, gz, seed + 709L) * 0.35) * BUBBLE_GRID_XZ;
                    double cy = (gy + 0.5 + hash3D(gx, gy, gz, seed + 719L) * 0.25) * BUBBLE_GRID_Y;
                    double cz = (gz + 0.5 + hash3D(gx, gy, gz, seed + 727L) * 0.35) * BUBBLE_GRID_XZ;
                    double rx = 14.0 + (hash3D(gx, gy, gz, seed + 733L) * 0.5 + 0.5) * 10.0;
                    double ry = 11.0 + (hash3D(gx, gy, gz, seed + 739L) * 0.5 + 0.5) * 8.0;
                    double rz = 14.0 + (hash3D(gx, gy, gz, seed + 743L) * 0.5 + 0.5) * 10.0;
                    list.add(new WaterBubble(cx, cy, cz, rx, ry, rz));
                }
            }
        }

        return list;
    }

    private static boolean isInsideAnyBubble(List<WaterBubble> bubbles, int wx, int y, int wz) {
        double px = wx + 0.5;
        double py = y + 0.5;
        double pz = wz + 0.5;
        for (WaterBubble b : bubbles) {
            if (b.contains(px, py, pz)) {
                return true;
            }
        }
        return false;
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

        return Mth.lerp(v, Mth.lerp(u, n00, n10), Mth.lerp(u, n01, n11));
    }

    private static double hash2D(int x, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x80000000L - 1.0;
    }

    private static double hash3D(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 1103515245L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x80000000L - 1.0;
    }

    private static double hash01(long seed) {
        long h = (seed ^ (seed >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) & 0xFFFFFFFFL) / (double) 0x100000000L;
    }
}