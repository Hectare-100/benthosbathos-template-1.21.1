package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.Codec;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public class BlackSeaAbyssFeature extends Feature<NoneFeatureConfiguration> {

    private static final int SEA_LEVEL = 63;

    // 高台ベース地表高度（Y=124）と広大な地下の海ゾーン（Y=72 ～ Y=-52：縦幅124マス）
    private static final double BASE_SURFACE_Y = 124.0;
    private static final int UNDERGROUND_SEA_TOP_Y = 72;
    private static final int ABYSS_FLOOR_Y = -52;

    // 周辺バイオームとの外縁接続幅（負荷と自然さのバランスを最適化した幅）
    private static final double OUTER_BLEND_DIST = 64.0;
    private static final double INNER_BLEND_DIST = 56.0;

    // 正三角柱の散布設定
    private static final double PRISM_SCATTER_CELL = 26.0;
    private static final int PRISMS_PER_CELL = 2;
    private static final double MIN_PRISM_RADIUS = 12.0;
    private static final double MAX_PRISM_RADIUS = 42.0;

    // ダークネスシンクホール
    private static final double SINKHOLE_FUNNEL_RADIUS = 156.0;
    private static final int SINKHOLE_BASIN_FLOOR_Y = 84;
    private static final int SINKHOLE_WATER_LEVEL_Y = 74;

    // 通常地下空洞（STANDARD）用の水没空洞グリッド
    private static final int CHAMBER_GRID_XZ = 56;
    private static final int CHAMBER_GRID_Y = 38;
    private static final int BUBBLE_GRID_XZ = 30;
    private static final int BUBBLE_GRID_Y = 25;

    private static volatile boolean loggedFirstPlacement = false;

    public BlackSeaAbyssFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        RandomSource random = context.random();
        ChunkAccess chunk = level.getChunk(origin);
        ChunkGenerator generator = context.chunkGenerator();
        BiomeSource biomeSource = generator.getBiomeSource();
        RandomState randomState = level.getLevel().getChunkSource().randomState();
        Climate.Sampler sampler = randomState.sampler();

        long worldSeed = level.getSeed();
        BlackSeaCircleHelper.syncWorldSeed(worldSeed);

        int startX = origin.getX();
        int startZ = origin.getZ();
        int worldMinY = chunk.getMinBuildHeight();
        int worldMaxY = chunk.getMaxBuildHeight() - 1;

        // 4x4 バイオームグリッドを事前キャッシュ
        boolean[] blackSeaGrid = new boolean[16];
        boolean chunkHasBlackSea = false;
        for (int qx = 0; qx < 4; qx++) {
            for (int qz = 0; qz < 4; qz++) {
                boolean isBs = chunk.getNoiseBiome(qx, 16, qz).is(ModBiomes.BLACK_SEA);
                blackSeaGrid[(qx << 2) | qz] = isBs;
                chunkHasBlackSea |= isBs;
            }
        }

        // 5x5 グリッド（4ブロック間隔）で境界距離と必要なバニラ高度を事前キャッシュ
        double[] edgeDistGrid = new double[25];
        double[] vanillaHeightGrid = new double[25];
        boolean anyColumnActive = chunkHasBlackSea;
        boolean needVanillaHeight = false;

        for (int gx = 0; gx < 5; gx++) {
            int wx = startX + (gx << 2);
            for (int gz = 0; gz < 5; gz++) {
                int wz = startZ + (gz << 2);
                int idx = gx * 5 + gz;
                double d = BlackSeaCircleHelper.getSignedDistanceFromEdge(wx + 0.5, wz + 0.5, worldSeed, sampler);
                edgeDistGrid[idx] = d;
                if (d >= -OUTER_BLEND_DIST) {
                    anyColumnActive = true;
                }
                if (d > -OUTER_BLEND_DIST - 48.0 && d < INNER_BLEND_DIST + 48.0) {
                    needVanillaHeight = true;
                }
            }
        }

        if (!anyColumnActive) {
            return false;
        }

        if (needVanillaHeight) {
            for (int gx = 0; gx < 5; gx++) {
                int wx = startX + (gx << 2);
                for (int gz = 0; gz < 5; gz++) {
                    int wz = startZ + (gz << 2);
                    int idx = gx * 5 + gz;
                    vanillaHeightGrid[idx] = generator.getBaseHeight(
                            wx, wz, Heightmap.Types.OCEAN_FLOOR_WG, level, randomState
                    );
                }
            }
        }

        BlackSeaCircleHelper.SinkholeOrigin basin = BlackSeaCircleHelper.findNearestSinkhole(
                startX + 8, startZ + 8, worldSeed, biomeSource, sampler
        );

        EquilateralPrism[] prisms = collectEquilateralPrisms(
                level, generator, randomState, sampler,
                startX, startZ, edgeDistGrid, vanillaHeightGrid, needVanillaHeight,
                basin, chunkHasBlackSea, worldSeed
        );

        WaterBubble[] standardUndergroundCavities = collectUndergroundSeaCavities(startX, startZ, worldSeed);
        WaterBubble[] colBubbles = new WaterBubble[standardUndergroundCavities.length];

        // チャンク内の全 LevelChunkSection を配列キャッシュ（セクション検索をゼロ化）
        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = worldMinY >> 4;

        // 柱状地帯の列キャッシュ用バッファ（最大 3x3 = 9本）
        double[] pillarX = new double[9];
        double[] pillarZ = new double[9];
        double[] pillarPhase = new double[9];
        double[] pillarBaseRad = new double[9];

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

        List<BlockPos> pendingBioPlants = null;
        boolean placedAny = false;

        for (int lx = 0; lx < 16; lx++) {
            int wx = startX + lx;
            double px = wx + 0.5;
            int qxShift = (lx >> 2) << 2;

            for (int lz = 0; lz < 16; lz++) {
                int wz = startZ + lz;
                double pz = wz + 0.5;

                boolean isColBlackSea = blackSeaGrid[qxShift | (lz >> 2)];
                double signedEdgeDist = sampleBilinearGrid(edgeDistGrid, lx, lz);
                if (isColBlackSea && signedEdgeDist < 48.0) {
                    signedEdgeDist = 48.0;
                }

                if (!isColBlackSea && signedEdgeDist < -OUTER_BLEND_DIST) {
                    continue;
                }
                placedAny = true;

                // =============================================================
                // 段階 1: 高台ベース地形高度の生成（Y=124前後・キャッシュ補間使用）
                // =============================================================
                double cachedVanillaY = needVanillaHeight ? sampleBilinearGrid(vanillaHeightGrid, lx, lz) : SEA_LEVEL;
                double baseTerrainY = evaluateBaseTerrainHeightFast(wx, wz, signedEdgeDist, cachedVanillaY, worldSeed);

                // =============================================================
                // 段階 2: すり鉢状のシンクホール生成予定地の形成
                // =============================================================
                SinkholeFunnelState funnel = evaluateSinkholeFunnel(px, pz, baseTerrainY, basin);

                // 地上・地下のサブバイオーム種別を独立取得
                BlackSeaSubBiomeHelper.SurfaceType surfaceSubBiome =
                        BlackSeaSubBiomeHelper.getSurfaceType(wx, wz, funnel.distToCenter, worldSeed);
                BlackSeaSubBiomeHelper.AbyssType abyssSubBiome =
                        BlackSeaSubBiomeHelper.getAbyssType(wx, wz, worldSeed);

                // =============================================================
                // 段階 3: 正三角柱の配置（地上サブバイオーム反映済み）
                // =============================================================
                double prismTopY = funnel.surfaceY;
                EquilateralPrism winningPrism = null;

                if (funnel.funnelPriority < 0.92 && prisms.length > 0) {
                    for (EquilateralPrism prism : prisms) {
                        if (prism.contains(px, pz)) {
                            double candidateTopY = prism.sampleTopY(px, pz);
                            if (candidateTopY > prismTopY) {
                                prismTopY = candidateTopY;
                                winningPrism = prism;
                            }
                        }
                    }
                }

                double finalSurfaceYDouble = Mth.lerp(funnel.funnelPriority, prismTopY, funnel.surfaceY);
                int surfaceY = (int) Math.round(finalSurfaceYDouble);

                BlackSeaSubBiomeHelper.SurfaceType activeSurfaceType =
                        (winningPrism != null) ? winningPrism.surfaceType : surfaceSubBiome;

                // 溜水層（BASIN_TERRACE）の「椀（ボウル）」縁取り判定
                boolean isBasinBowlRim = false;
                if (activeSurfaceType == BlackSeaSubBiomeHelper.SurfaceType.BASIN_TERRACE && funnel.funnelPriority < 0.45) {
                    if (winningPrism != null) {
                        isBasinBowlRim = winningPrism.isRim(px, pz, 2.2);
                    } else {
                        double rimWave = Math.abs(valueNoise2D(wx * 0.085, wz * 0.085, worldSeed + 881L));
                        isBasinBowlRim = (rimWave > 0.58);
                    }
                    if (isBasinBowlRim) {
                        surfaceY += 1;
                    }
                }

                // =============================================================
                // 段階 4: シンクホール中心からの直線ひび割れ判定
                // =============================================================
                SinkholeCrackHelper.CrackResult crack = SinkholeCrackHelper.evaluateCrack(basin, wx, wz);
                if (crack.isCrack()) {
                    surfaceY += crack.depthOffset();
                    isBasinBowlRim = false;
                }

                int localSeaTopY = UNDERGROUND_SEA_TOP_Y;
                if (signedEdgeDist < 36.0) {
                    double edgeClampT = Mth.clamp((signedEdgeDist - 8.0) / 28.0, 0.0, 1.0);
                    localSeaTopY = (int) Math.round(Mth.lerp(edgeClampT, ABYSS_FLOOR_Y + 4.0, UNDERGROUND_SEA_TOP_Y));
                }

                int clearTop = (funnel.inShaft || funnel.funnelPriority > 0.0 || isColBlackSea)
                        ? worldMaxY
                        : Math.min(worldMaxY, Math.max(SEA_LEVEL + 64, surfaceY + 48));

                // =============================================================
                // A. ダークネスシンクホール竪穴（半分から下は側壁がほぼ消滅し地下海へ開放）
                // =============================================================
                if (funnel.inShaft) {
                    clearColumnAirDirect(sections, minSectionY, lx, lz, clearTop, SINKHOLE_BASIN_FLOOR_Y, air);

                    int shaftHeight = SINKHOLE_BASIN_FLOOR_Y - ABYSS_FLOOR_Y;

                    for (int y = SINKHOLE_BASIN_FLOOR_Y; y >= ABYSS_FLOOR_Y; y--) {
                        if (y <= ABYSS_FLOOR_Y + 2) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, (y == ABYSS_FLOOR_Y + 2) ? mud : tuff);
                            continue;
                        }

                        // 0.0（開口部 Y=84） -> 0.5（中間地点） -> 1.0（最深部 Y=-52）
                        double depthRatio = Mth.clamp((double) (SINKHOLE_BASIN_FLOOR_Y - y) / shaftHeight, 0.0, 1.0);
                        double throatFactor = computeShaftThroatFactor(y);
                        double allowedRadius = funnel.effectiveMouthRadius * throatFactor;

                        // 穴の内部空間
                        if (funnel.distToCenter <= allowedRadius) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, (y > SINKHOLE_WATER_LEVEL_Y) ? air : water);
                            continue;
                        }

                        // 開口部の縁（リップ）装飾
                        if (y >= SINKHOLE_BASIN_FLOOR_Y - 3 && funnel.distToCenter <= allowedRadius + 3.5) {
                            double lipMix = hash3D(wx, y, wz, worldSeed + 509L);
                            setBlockDirect(sections, minSectionY, lx, y, lz, (lipMix > 0.0) ? seethingObsidian : cryingObsidian);
                            continue;
                        }

                        // 上半分で壁が急速に薄くなり、半分より下ではごく薄い名残のみになる
                        double wallThickness = (depthRatio < 0.5)
                                ? Mth.lerp(depthRatio * 2.0, 5.0, 1.5)
                                : Mth.lerp((depthRatio - 0.5) * 2.0, 1.5, 0.8);
                        double distFromInnerWall = funnel.distToCenter - allowedRadius;

                        if (distFromInnerWall <= wallThickness) {
                            // 縦方向に引き伸ばしたノイズで、上半分から垂れ下がる岩柱のような名残を作る
                            double macroErosion = hash3D(wx >> 2, y >> 3, wz >> 2, worldSeed + 811L) * 0.5 + 0.5;
                            double microErosion = hash3D(wx >> 1, y >> 1, wz >> 1, worldSeed + 823L) * 0.5 + 0.5;
                            double erosionScore = macroErosion * 0.75 + microErosion * 0.25;

                            // 残存閾値（erosionScore <= intactThreshold の部分だけ壁が残る）
                            // ・depthRatio = 0.0（最上部）: 0.95（95%残存）
                            // ・depthRatio = 0.5（中間）  : 0.14（14%残存＝ほぼ崩落）
                            // ・depthRatio = 1.0（最深部）: 0.02（2%残存＝ほぼ完全に壁なし）
                            double intactThreshold;
                            if (depthRatio < 0.5) {
                                double t = depthRatio * 2.0;
                                intactThreshold = Mth.lerp(t * t, 0.95, 0.14);
                            } else {
                                double t = (depthRatio - 0.5) * 2.0;
                                intactThreshold = Mth.lerp(t, 0.14, 0.02);
                            }

                            if (erosionScore > intactThreshold) {
                                // 壁が消滅した箇所：水面以下なら水、水面より上なら空気
                                setBlockDirect(sections, minSectionY, lx, y, lz, (y > SINKHOLE_WATER_LEVEL_Y) ? air : water);
                            } else {
                                double wallMix = hash3D(wx >> 1, y >> 1, wz >> 1, worldSeed + 71L);
                                BlockState wallBlock = (wallMix > 0.25)
                                        ? obsidian
                                        : ((wallMix > -0.2) ? deepslate : abyssalStone);
                                setBlockDirect(sections, minSectionY, lx, y, lz, wallBlock);
                            }
                        } else {
                            // 側壁の外側（半分より下では地下海とシームレスに連通させる）
                            double outerMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                            if (y <= UNDERGROUND_SEA_TOP_Y && (depthRatio >= 0.45 || outerMix < -0.15)) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, water);
                            } else {
                                setBlockDirect(sections, minSectionY, lx, y, lz, (outerMix > 0.35) ? abyssalStone : deepslate);
                            }
                        }
                    }
                    continue;
                }

                // =============================================================
                // B. 上部地殻層（surfaceY ～ localSeaTopY + 1）＋ 地上サブバイオーム装飾
                // =============================================================
                clearColumnAirDirect(sections, minSectionY, lx, lz, clearTop, surfaceY, air);

                for (int y = surfaceY; y > localSeaTopY; y--) {
                    int depthFromTop = surfaceY - y;

                    if (crack.isCrack() && depthFromTop <= 2) {
                        setBlockDirect(sections, minSectionY, lx, y, lz, (depthFromTop == 0) ? crack.blockState() : obsidian);
                        continue;
                    }

                    if (funnel.funnelPriority >= 0.45) {
                        setBlockDirect(sections, minSectionY, lx, y, lz, pickFunnelBlock(
                                funnel, wx, y, wz, depthFromTop, worldSeed,
                                obsidian, cryingObsidian, seethingObsidian, smoothBasalt, abyssalStone, deepslate
                        ));
                        continue;
                    }

                    // 地上サブバイオーム固有の表層上書き
                    if (activeSurfaceType == BlackSeaSubBiomeHelper.SurfaceType.SPIRE_HIGHLANDS && depthFromTop <= 3) {
                        BlockState iceCap = BlackSeaSubBiomeHelper.getSpireIceCapBlock(wx, y, wz, surfaceY, worldSeed);
                        if (iceCap != null) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, iceCap);
                            continue;
                        }
                    } else if (activeSurfaceType == BlackSeaSubBiomeHelper.SurfaceType.BASIN_TERRACE) {
                        if (isBasinBowlRim) {
                            if (depthFromTop <= 2) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, (depthFromTop == 0) ? smoothBasalt : deepslate);
                                continue;
                            }
                        } else if (depthFromTop <= 1) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, water);
                            continue;
                        }
                    } else if (activeSurfaceType == BlackSeaSubBiomeHelper.SurfaceType.MOLTEN_RIFT && depthFromTop == 0) {
                        BlockState moltenBlock = BlackSeaSubBiomeHelper.getMoltenRiftCrackBlock(wx, wz, worldSeed);
                        if (moltenBlock != null) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, moltenBlock);
                            continue;
                        }
                    }

                    if (winningPrism != null) {
                        setBlockDirect(sections, minSectionY, lx, y, lz, winningPrism.sampleLayerBlock(
                                wx, y, wz, depthFromTop, worldSeed,
                                obsidian, cryingObsidian, seethingObsidian,
                                smoothBasalt, deepslate, abyssalStone,
                                coalOre, ironOre, redstoneOre, lapisOre
                        ));
                    } else {
                        if (depthFromTop <= 1) {
                            double n = valueNoise2D(wx * 0.14, wz * 0.14, worldSeed + 101L);
                            setBlockDirect(sections, minSectionY, lx, y, lz, (n > 0.05) ? smoothBasalt : deepslate);
                        } else if (depthFromTop <= 8) {
                            setBlockDirect(sections, minSectionY, lx, y, lz, abyssalStone);
                        } else {
                            setBlockDirect(sections, minSectionY, lx, y, lz, deepslate);
                        }
                    }
                }

                // =============================================================
                // C. 広大な地下の海ゾーン（localSeaTopY ～ ABYSS_FLOOR_Y）＋ 地下サブバイオーム
                // =============================================================
                int colBubbleCount = 0;
                if (signedEdgeDist >= 8.0 && abyssSubBiome == BlackSeaSubBiomeHelper.AbyssType.STANDARD) {
                    for (WaterBubble b : standardUndergroundCavities) {
                        if (b.containsXZ(px, pz)) {
                            colBubbles[colBubbleCount++] = b;
                        }
                    }
                }

                int pillarCount = 0;
                if (signedEdgeDist >= 8.0 && abyssSubBiome == BlackSeaSubBiomeHelper.AbyssType.PILLAR_CAVERN) {
                    pillarCount = collectColumnPillars(wx, wz, worldSeed, pillarX, pillarZ, pillarPhase, pillarBaseRad);
                }

                boolean prevInSmallBubble = false;

                for (int y = localSeaTopY; y >= ABYSS_FLOOR_Y; y--) {
                    if (y <= ABYSS_FLOOR_Y + 2) {
                        setBlockDirect(sections, minSectionY, lx, y, lz, (y == ABYSS_FLOOR_Y + 2) ? mud : tuff);
                        continue;
                    }

                    if (signedEdgeDist < 8.0) {
                        double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                        setBlockDirect(sections, minSectionY, lx, y, lz, (deepMix > 0.35) ? abyssalStone : deepslate);
                        continue;
                    }

                    switch (abyssSubBiome) {
                        case STANDARD -> {
                            if (isInsideColumnBubbles(colBubbles, colBubbleCount, px, y + 0.5, pz)) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, water);
                            } else {
                                double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                                setBlockDirect(sections, minSectionY, lx, y, lz, (deepMix > 0.35) ? abyssalStone : deepslate);
                            }
                        }

                        case SMALL_BUBBLE -> {
                            boolean inBubble = BlackSeaSubBiomeHelper.isInsideSmallBubble(wx, y, wz, worldSeed);
                            if (inBubble) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, water);
                            } else {
                                // 1マス上が水で現在が岩盤なら、y+1 が気泡の床面（隣接5方向再計算なしで高速判定）
                                if (prevInSmallBubble && hash01(hashSeed(wx, y + 1, wz, worldSeed + 901L)) < 0.08) {
                                    if (pendingBioPlants == null) pendingBioPlants = new ArrayList<>(16);
                                    pendingBioPlants.add(new BlockPos(wx, y + 1, wz));
                                }
                                double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                                setBlockDirect(sections, minSectionY, lx, y, lz, (deepMix > 0.35) ? abyssalStone : deepslate);
                            }
                            prevInSmallBubble = inBubble;
                        }

                        case BIG_BUBBLE -> {
                            boolean inBigBubble = BlackSeaSubBiomeHelper.isInsideBigBubbleCluster(wx, y, wz, worldSeed);
                            if (inBigBubble) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, water);
                            } else {
                                BlockState wallCrack = BlackSeaSubBiomeHelper.getBigBubbleWallCrack(wx, y, wz, worldSeed);
                                if (wallCrack != null) {
                                    setBlockDirect(sections, minSectionY, lx, y, lz, wallCrack);
                                } else {
                                    double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 89L);
                                    setBlockDirect(sections, minSectionY, lx, y, lz, (deepMix > 0.35) ? abyssalStone : deepslate);
                                }
                            }
                        }

                        case PILLAR_CAVERN -> {
                            boolean isCeilingOrFloor = (y >= localSeaTopY - 2) || (y <= ABYSS_FLOOR_Y + 4);
                            boolean isPillar = !isCeilingOrFloor && isInsideColumnPillars(
                                    wx, y, wz, pillarCount, pillarX, pillarZ, pillarPhase, pillarBaseRad
                            );
                            if (!isCeilingOrFloor && !isPillar) {
                                setBlockDirect(sections, minSectionY, lx, y, lz, water);
                                if (y == localSeaTopY - 3 && hash01(hashSeed(wx, y, wz, worldSeed + 907L)) < 0.03) {
                                    if (pendingBioPlants == null) pendingBioPlants = new ArrayList<>(16);
                                    pendingBioPlants.add(new BlockPos(wx, y, wz));
                                }
                            } else {
                                double deepMix = hash3D(wx >> 2, y >> 1, wz >> 2, worldSeed + 131L);
                                setBlockDirect(sections, minSectionY, lx, y, lz, (deepMix > 0.20) ? abyssalStone : deepslate);
                            }
                        }
                    }
                }
            }
        }

        if (placedAny) {
            // セクション直接書き込み後にハイトマップを一括再構築
            Heightmap.primeHeightmaps(chunk, EnumSet.of(
                    Heightmap.Types.OCEAN_FLOOR_WG,
                    Heightmap.Types.WORLD_SURFACE_WG,
                    Heightmap.Types.MOTION_BLOCKING,
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
            ));
        }

        if (pendingBioPlants != null) {
            for (BlockPos plantPos : pendingBioPlants) {
                BlackSeaSubBiomeHelper.placeBioPlant(level, plantPos, water, random);
            }
        }

        if (placedAny && !loggedFirstPlacement) {
            loggedFirstPlacement = true;
            BenthosBathos.LOGGER.info("[BenthosBathos] BlackSeaAbyssFeature (FastSection) generated at ({}, {}), sinkhole={}",
                    startX, startZ, (basin != null) ? (basin.centerX() + "," + basin.centerZ()) : "none");
        }

        return placedAny;
    }

    private static void setBlockDirect(LevelChunkSection[] sections, int minSectionY,
                                       int lx, int y, int lz, BlockState state) {
        int secIdx = (y >> 4) - minSectionY;
        if (secIdx >= 0 && secIdx < sections.length) {
            sections[secIdx].setBlockState(lx, y & 15, lz, state, false);
        }
    }

    private static void clearColumnAirDirect(LevelChunkSection[] sections, int minSectionY,
                                             int lx, int lz, int topY, int stopExclusiveY, BlockState air) {
        int y = topY;
        while (y > stopExclusiveY) {
            int secY = y >> 4;
            int secIdx = secY - minSectionY;
            if (secIdx < 0 || secIdx >= sections.length) {
                y = (secY << 4) - 1;
                continue;
            }
            LevelChunkSection section = sections[secIdx];
            int sectionMinY = secY << 4;
            int batchEndY = Math.max(stopExclusiveY, sectionMinY - 1);

            if (section.hasOnlyAir()) {
                y = batchEndY;
                continue;
            }

            for (; y > batchEndY; y--) {
                if (!section.getBlockState(lx, y & 15, lz).isAir()) {
                    section.setBlockState(lx, y & 15, lz, air, false);
                }
            }
        }
    }

    private static double sampleBilinearGrid(double[] grid25, int lx, int lz) {
        int gx = Math.min(3, lx >> 2);
        int gz = Math.min(3, lz >> 2);
        double tx = (lx - (gx << 2)) * 0.25;
        double tz = (lz - (gz << 2)) * 0.25;

        int i00 = gx * 5 + gz;
        double v00 = grid25[i00];
        double v10 = grid25[i00 + 5];
        double v01 = grid25[i00 + 1];
        double v11 = grid25[i00 + 6];

        return Mth.lerp(tz, Mth.lerp(tx, v00, v10), Mth.lerp(tx, v01, v11));
    }

    // =========================================================================
    // 段階 1: 高台ベース地形高度の生成（BASE_SURFACE_Y = 124.0）
    // =========================================================================

    private static double evaluateBaseTerrainHeightFast(int wx, int wz, double signedEdgeDist,
                                                        double cachedVanillaY, long seed) {
        if (signedEdgeDist <= -OUTER_BLEND_DIST) {
            return cachedVanillaY;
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
        return Mth.lerp(smoothAlpha, cachedVanillaY, baseY);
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
        double distSq = dx * dx + dz * dz;

        if (distSq >= SINKHOLE_FUNNEL_RADIUS * SINKHOLE_FUNNEL_RADIUS) {
            return new SinkholeFunnelState(baseTerrainY, 0.0, false, 0.0, Math.sqrt(distSq), 0.0);
        }

        double dist = Math.sqrt(distSq);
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

        if (rimDist < 3.5) {
            if (depthFromTop <= 2) {
                return (detail > 0.0) ? seethingObsidian : cryingObsidian;
            }
            return (n > 0.0) ? obsidian : smoothBasalt;
        }

        if (rimDist < 12.0 || (funnel.spikeRay > 0.50 && rimDist < 30.0)) {
            if (depthFromTop <= 2) {
                return obsidian;
            }
            return (n > 0.12) ? obsidian : smoothBasalt;
        }

        if (depthFromTop <= 2) {
            return (n > 0.25) ? smoothBasalt : deepslate;
        } else if (depthFromTop <= 8) {
            return (n > 0.0) ? abyssalStone : deepslate;
        }
        return deepslate;
    }

    // =========================================================================
    // 段階 3: 正三角柱（地上サブバイオーム対応・椀縁取り判定つき）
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
        final double radius;
        final double minX, maxX, minZ, maxZ;
        final double invDet;
        final PrismType prismType;
        final BlackSeaSubBiomeHelper.SurfaceType surfaceType;
        final int[] layerIds;
        final int[] layerEndDepths;

        EquilateralPrism(double centerX, double centerZ, double radius, double rotation,
                         double centerTopY, double gradX, double gradZ,
                         PrismType prismType, BlackSeaSubBiomeHelper.SurfaceType surfaceType,
                         long layerSeed) {
            this.radius = radius;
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
            this.surfaceType = surfaceType;

            int[] tempIds = new int[56];
            int[] tempEnds = new int[56];
            int count = 0;
            int depth = 0;
            int prevLayer = -1;

            while (depth < 100 && count < tempIds.length) {
                long stepSeed = layerSeed + count * 104729L;
                int chosenLayer = (count == 0)
                        ? pickTopSurfaceLayer(prismType, stepSeed)
                        : pickNextLayerWithIntrusion(prismType, prevLayer, stepSeed);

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

        boolean intersectsChunk(double cMinX, double cMaxX, double cMinZ, double cMaxZ) {
            return maxX >= cMinX && minX <= cMaxX && maxZ >= cMinZ && minZ <= cMaxZ && invDet != 0.0;
        }

        boolean contains(double px, double pz) {
            if (px < minX || px > maxX || pz < minZ || pz > maxZ) {
                return false;
            }
            double w1 = ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) * invDet;
            if (w1 < 0.0) return false;
            double w2 = ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) * invDet;
            if (w2 < 0.0) return false;
            return (1.0 - w1 - w2) >= 0.0;
        }

        boolean isRim(double px, double pz, double borderBlocks) {
            if (invDet == 0.0) return false;
            double w1 = ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) * invDet;
            double w2 = ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) * invDet;
            double w3 = 1.0 - w1 - w2;
            double minW = Math.min(w1, Math.min(w2, w3));
            double rimThreshold = borderBlocks / Math.max(6.0, 1.5 * radius);
            return minW >= 0.0 && minW < rimThreshold;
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

    private EquilateralPrism[] collectEquilateralPrisms(WorldGenLevel level, ChunkGenerator generator,
                                                        RandomState randomState, Climate.Sampler sampler,
                                                        int startX, int startZ,
                                                        double[] edgeDistGrid, double[] vanillaHeightGrid,
                                                        boolean hasVanillaCache,
                                                        @Nullable BlackSeaCircleHelper.SinkholeOrigin basin,
                                                        boolean forceActive, long seed) {
        int searchPad = (int) Math.ceil(MAX_PRISM_RADIUS + 4.0);
        int cMinX = Mth.floor((startX - searchPad) / PRISM_SCATTER_CELL);
        int cMaxX = Mth.floor((startX + 16 + searchPad) / PRISM_SCATTER_CELL);
        int cMinZ = Mth.floor((startZ - searchPad) / PRISM_SCATTER_CELL);
        int cMaxZ = Mth.floor((startZ + 16 + searchPad) / PRISM_SCATTER_CELL);

        double chunkMinX = startX;
        double chunkMaxX = startX + 16.0;
        double chunkMinZ = startZ;
        double chunkMaxZ = startZ + 16.0;

        List<EquilateralPrism> list = new ArrayList<>(16);

        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                for (int k = 0; k < PRISMS_PER_CELL; k++) {
                    long pSeed = seed + k * 7919L;

                    double centerX = (cx + 0.5 + hash2D(cx, cz, pSeed + 11L) * 0.48) * PRISM_SCATTER_CELL;
                    double centerZ = (cz + 0.5 + hash2D(cx, cz, pSeed + 17L) * 0.48) * PRISM_SCATTER_CELL;

                    double sizeRoll = hash2D(cx, cz, pSeed + 23L) * 0.5 + 0.5;
                    double spreadSize = Math.pow(sizeRoll, 1.2);
                    double rawRadius = Mth.lerp(spreadSize, MIN_PRISM_RADIUS, MAX_PRISM_RADIUS);

                    // チャンクに絶対に届かないプリズムを先に除外
                    if (centerX + rawRadius < chunkMinX || centerX - rawRadius > chunkMaxX
                            || centerZ + rawRadius < chunkMinZ || centerZ - rawRadius > chunkMaxZ) {
                        continue;
                    }

                    int relLx = Mth.clamp(Mth.floor(centerX) - startX, 0, 15);
                    int relLz = Mth.clamp(Mth.floor(centerZ) - startZ, 0, 15);
                    double edgeDist = (centerX >= chunkMinX && centerX < chunkMaxX && centerZ >= chunkMinZ && centerZ < chunkMaxZ)
                            ? sampleBilinearGrid(edgeDistGrid, relLx, relLz)
                            : BlackSeaCircleHelper.getSignedDistanceFromEdge(centerX, centerZ, seed, sampler);

                    if (forceActive && edgeDist < 48.0) {
                        edgeDist = 48.0;
                    }
                    if (edgeDist < -OUTER_BLEND_DIST) {
                        continue;
                    }

                    double vanillaY = SEA_LEVEL;
                    if (edgeDist < INNER_BLEND_DIST) {
                        if (hasVanillaCache && centerX >= chunkMinX && centerX < chunkMaxX
                                && centerZ >= chunkMinZ && centerZ < chunkMaxZ) {
                            vanillaY = sampleBilinearGrid(vanillaHeightGrid, relLx, relLz);
                        } else {
                            vanillaY = generator.getBaseHeight(
                                    Mth.floor(centerX), Mth.floor(centerZ),
                                    Heightmap.Types.OCEAN_FLOOR_WG, level, randomState
                            );
                        }
                    }

                    double baseH = evaluateBaseTerrainHeightFast(
                            Mth.floor(centerX), Mth.floor(centerZ), edgeDist, vanillaY, seed
                    );
                    SinkholeFunnelState funnelAtCenter = evaluateSinkholeFunnel(centerX, centerZ, baseH, basin);

                    if (funnelAtCenter.inShaft || funnelAtCenter.funnelPriority > 0.45) {
                        continue;
                    }

                    double distFromSinkhole = (basin != null)
                            ? Math.hypot(centerX - basin.centerX(), centerZ - basin.centerZ())
                            : Double.MAX_VALUE;
                    BlackSeaSubBiomeHelper.SurfaceType surfaceType =
                            BlackSeaSubBiomeHelper.getSurfaceType(
                                    Mth.floor(centerX), Mth.floor(centerZ), distFromSinkhole, seed
                            );

                    double edgeScale = Mth.clamp(
                            (edgeDist + OUTER_BLEND_DIST) / (OUTER_BLEND_DIST + INNER_BLEND_DIST * 0.6),
                            0.35, 1.0
                    );
                    double sinkholeAtten = 1.0 - funnelAtCenter.funnelPriority;
                    double radius = rawRadius * Mth.lerp(sinkholeAtten, 0.55, 1.0);

                    double liftRoll = hash2D(cx, cz, pSeed + 29L) * 0.5 + 0.5;
                    double prismLift = (4.0 + liftRoll * 14.0) * edgeScale * sinkholeAtten;

                    double slopeAngle = hash2D(cx, cz, pSeed + 31L) * Math.PI * 2.0;
                    double slopeGrade = (hash2D(cx, cz, pSeed + 37L) * 0.5 + 0.5) * 0.24 * edgeScale * sinkholeAtten;

                    switch (surfaceType) {
                        case STANDARD -> {}
                        case SPIRE_HIGHLANDS -> {
                            prismLift += (6.0 + liftRoll * 8.0) * edgeScale * sinkholeAtten;
                            slopeGrade = (1.02 + (hash2D(cx, cz, pSeed + 37L) * 0.5 + 0.5) * 0.35) * edgeScale * sinkholeAtten;
                        }
                        case BASIN_TERRACE -> {
                            slopeGrade = 0.0;
                        }
                        case MOLTEN_RIFT -> {
                            prismLift *= 0.75;
                        }
                    }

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
                    EquilateralPrism prism = new EquilateralPrism(
                            centerX, centerZ, radius, rotation,
                            funnelAtCenter.surfaceY + prismLift, gradX, gradZ,
                            prismType, surfaceType, layerSeed
                    );
                    if (prism.intersectsChunk(chunkMinX, chunkMaxX, chunkMinZ, chunkMaxZ)) {
                        list.add(prism);
                    }
                }
            }
        }

        return list.toArray(new EquilateralPrism[0]);
    }

    // =========================================================================
    // 補助計算（竪穴のすぼみ・スパイク亀裂・通常地下空洞・石柱・ノイズ）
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

    private static final class WaterBubble {
        final double cx, cy, cz;
        final double rx, ry, rz;
        final double invRx, invRy, invRz;

        WaterBubble(double cx, double cy, double cz, double rx, double ry, double rz) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.invRx = 1.0 / rx;
            this.invRy = 1.0 / ry;
            this.invRz = 1.0 / rz;
        }

        boolean containsXZ(double x, double z) {
            double dx = (x - cx) * invRx;
            double dz = (z - cz) * invRz;
            return (dx * dx + dz * dz) <= 1.0;
        }

        boolean contains(double x, double y, double z) {
            double dx = (x - cx) * invRx;
            double dy = (y - cy) * invRy;
            double dz = (z - cz) * invRz;
            return (dx * dx + dy * dy + dz * dz) <= 1.0;
        }
    }

    private static WaterBubble[] collectUndergroundSeaCavities(int startX, int startZ, long seed) {
        List<WaterBubble> list = new ArrayList<>(24);

        double chunkMinX = startX;
        double chunkMaxX = startX + 16.0;
        double chunkMinZ = startZ;
        double chunkMaxZ = startZ + 16.0;

        int cMinX = Math.floorDiv(startX - 76, CHAMBER_GRID_XZ);
        int cMaxX = Math.floorDiv(startX + 92, CHAMBER_GRID_XZ);
        int cMinZ = Math.floorDiv(startZ - 76, CHAMBER_GRID_XZ);
        int cMaxZ = Math.floorDiv(startZ + 92, CHAMBER_GRID_XZ);
        int cMinY = Math.floorDiv(ABYSS_FLOOR_Y - 36, CHAMBER_GRID_Y);
        int cMaxY = Math.floorDiv(UNDERGROUND_SEA_TOP_Y + 36, CHAMBER_GRID_Y);

        for (int gx = cMinX; gx <= cMaxX; gx++) {
            for (int gy = cMinY; gy <= cMaxY; gy++) {
                for (int gz = cMinZ; gz <= cMaxZ; gz++) {
                    if (hash3D(gx, gy, gz, seed + 601L) < -0.06) {
                        continue;
                    }
                    double cx = (gx + 0.5 + hash3D(gx, gy, gz, seed + 607L) * 0.35) * CHAMBER_GRID_XZ;
                    double cy = (gy + 0.5 + hash3D(gx, gy, gz, seed + 613L) * 0.25) * CHAMBER_GRID_Y;
                    double cz = (gz + 0.5 + hash3D(gx, gy, gz, seed + 617L) * 0.35) * CHAMBER_GRID_XZ;

                    double sizeMult = (hash01(hashSeed(gx, gy, gz, seed + 653L)) < 0.35) ? 2.0 : 1.0;
                    double rx = (22.0 + (hash3D(gx, gy, gz, seed + 619L) * 0.5 + 0.5) * 14.0) * sizeMult;
                    double ry = (15.0 + (hash3D(gx, gy, gz, seed + 631L) * 0.5 + 0.5) * 10.0) * sizeMult;
                    double rz = (22.0 + (hash3D(gx, gy, gz, seed + 641L) * 0.5 + 0.5) * 14.0) * sizeMult;

                    if (cx + rx >= chunkMinX && cx - rx <= chunkMaxX
                            && cz + rz >= chunkMinZ && cz - rz <= chunkMaxZ
                            && cy + ry >= ABYSS_FLOOR_Y && cy - ry <= UNDERGROUND_SEA_TOP_Y) {
                        list.add(new WaterBubble(cx, cy, cz, rx, ry, rz));
                    }
                }
            }
        }

        int bMinX = Math.floorDiv(startX - 44, BUBBLE_GRID_XZ);
        int bMaxX = Math.floorDiv(startX + 60, BUBBLE_GRID_XZ);
        int bMinZ = Math.floorDiv(startZ - 44, BUBBLE_GRID_XZ);
        int bMaxZ = Math.floorDiv(startZ + 60, BUBBLE_GRID_XZ);
        int bMinY = Math.floorDiv(ABYSS_FLOOR_Y - 24, BUBBLE_GRID_Y);
        int bMaxY = Math.floorDiv(UNDERGROUND_SEA_TOP_Y + 24, BUBBLE_GRID_Y);

        for (int gx = bMinX; gx <= bMaxX; gx++) {
            for (int gy = bMinY; gy <= bMaxY; gy++) {
                for (int gz = bMinZ; gz <= bMaxZ; gz++) {
                    if (hash3D(gx, gy, gz, seed + 701L) < 0.06) {
                        continue;
                    }
                    double cx = (gx + 0.5 + hash3D(gx, gy, gz, seed + 709L) * 0.35) * BUBBLE_GRID_XZ;
                    double cy = (gy + 0.5 + hash3D(gx, gy, gz, seed + 719L) * 0.25) * BUBBLE_GRID_Y;
                    double cz = (gz + 0.5 + hash3D(gx, gy, gz, seed + 727L) * 0.35) * BUBBLE_GRID_XZ;

                    double sizeMult = (hash01(hashSeed(gx, gy, gz, seed + 757L)) < 0.35) ? 2.0 : 1.0;
                    double rx = (12.0 + (hash3D(gx, gy, gz, seed + 733L) * 0.5 + 0.5) * 8.0) * sizeMult;
                    double ry = (9.0 + (hash3D(gx, gy, gz, seed + 739L) * 0.5 + 0.5) * 7.0) * sizeMult;
                    double rz = (12.0 + (hash3D(gx, gy, gz, seed + 743L) * 0.5 + 0.5) * 8.0) * sizeMult;

                    if (cx + rx >= chunkMinX && cx - rx <= chunkMaxX
                            && cz + rz >= chunkMinZ && cz - rz <= chunkMaxZ
                            && cy + ry >= ABYSS_FLOOR_Y && cy - ry <= UNDERGROUND_SEA_TOP_Y) {
                        list.add(new WaterBubble(cx, cy, cz, rx, ry, rz));
                    }
                }
            }
        }

        return list.toArray(new WaterBubble[0]);
    }

    private static boolean isInsideColumnBubbles(WaterBubble[] bubbles, int count, double px, double py, double pz) {
        for (int i = 0; i < count; i++) {
            if (bubbles[i].contains(px, py, pz)) {
                return true;
            }
        }
        return false;
    }

    private static int collectColumnPillars(int wx, int wz, long seed,
                                            double[] outPx, double[] outPz,
                                            double[] outPhase, double[] outBaseRad) {
        final int cell = 10;
        final double maxRadius = 3.05;
        final double maxRadiusSq = maxRadius * maxRadius;
        int cx = Math.floorDiv(wx, cell);
        int cz = Math.floorDiv(wz, cell);
        long pillarSeed = seed ^ 0x50494C4CL;
        int count = 0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx;
                int gz = cz + dz;
                long h = (pillarSeed ^ (gx * 374761393L) ^ (19 * 668265263L) ^ (gz * 2147483647L));
                h = (h ^ (h >>> 13)) * 1274126177L;
                h = h ^ (h >>> 16);

                if (Math.floorMod(h, 100) >= 45) continue;

                double px = (gx + 0.25 + 0.5 * ((h & 0xFFL) / 255.0)) * cell;
                double pz = (gz + 0.25 + 0.5 * (((h >>> 8) & 0xFFL) / 255.0)) * cell;
                double distSq = (wx - px) * (wx - px) + (wz - pz) * (wz - pz);
                if (distSq > maxRadiusSq) continue;

                outPx[count] = px;
                outPz[count] = pz;
                outPhase[count] = (((h >>> 16) & 0xFFL) / 255.0) * 20.0;
                outBaseRad[count] = 1.1 + 0.6 * (((h >>> 24) & 0xFFL) / 255.0);
                count++;
            }
        }
        return count;
    }

    private static boolean isInsideColumnPillars(int wx, int wy, int wz, int count,
                                                 double[] pillarX, double[] pillarZ,
                                                 double[] pillarPhase, double[] pillarBaseRad) {
        for (int i = 0; i < count; i++) {
            double distSq = (wx - pillarX[i]) * (wx - pillarX[i]) + (wz - pillarZ[i]) * (wz - pillarZ[i]);
            double wave = Math.sin((wy + pillarPhase[i]) * 0.14);
            double radius = pillarBaseRad[i] + 1.35 * Math.abs(wave);
            if (distSq <= radius * radius) {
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

    private static long hashSeed(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 1103515245L) ^ (z * 668265263L);
        return (h ^ (h >>> 13)) * 1274126177L;
    }

    private static double hash01(long seed) {
        long h = (seed ^ (seed >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) & 0xFFFFFFFFL) / (double) 0x100000000L;
    }
}