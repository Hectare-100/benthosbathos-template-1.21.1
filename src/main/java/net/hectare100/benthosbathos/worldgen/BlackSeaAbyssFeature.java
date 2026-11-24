package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.Codec;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public class BlackSeaAbyssFeature extends Feature<NoneFeatureConfiguration> {

    private static final int SEA_LEVEL = 63;
    private static final int BASE_CRUST_TOP_Y = 25;
    private static final int CRUST_BOTTOM_Y = 20;
    private static final int ABYSS_FLOOR_Y = -46;

    // 島〜海底斜面の連続ノイズ閾値
    private static final double ISLAND_SLOPE_START = 0.24; // 海底(Y=25)から斜面が立ち上がり始める閾値
    private static final double ISLAND_SHORE_LINE = 0.50;  // 海面(Y=63)を突破して陸地(島)になる閾値

    public BlackSeaAbyssFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        long seed = level.getSeed();

        ChunkAccess chunk = level.getChunk(origin);
        int startX = origin.getX();
        int startZ = origin.getZ();
        int maxBuildY = level.getMaxBuildHeight() - 1;

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState blackWater = ModFluids.BLACK_WATER_BLOCK.get().defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState sand = Blocks.SAND.defaultBlockState();
        BlockState gravel = Blocks.GRAVEL.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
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

                pos.set(wx, BASE_CRUST_TOP_Y, wz);
                if (!level.getBiome(pos).is(ModBiomes.BLACK_SEA)) {
                    continue;
                }

                // =============================================================
                // 1. 島 ＆ 海底面(Y=25)までなだらかに続く海底斜面（石＋砂利＋砂）
                // =============================================================
                double slopeWarpX = fbm2D(wx * 0.012, wz * 0.012, seed + 13L, 2) * 14.0;
                double slopeWarpZ = fbm2D(wx * 0.012, wz * 0.012, seed + 19L, 2) * 14.0;
                double islandCore = fbm2D((wx + slopeWarpX) * 0.0068, (wz + slopeWarpZ) * 0.0068, seed + 17L, 3);
                double islandDetail = valueNoise2D(wx * 0.045, wz * 0.045, seed + 23L) * 0.045;
                double islandSignal = islandCore + islandDetail;

                // ベース海底の高さゆらぎ（Y = 23 〜 27）
                double floorJitter = fbm2D(wx * 0.032, wz * 0.032, seed + 11L, 3);
                int baseFloorY = BASE_CRUST_TOP_Y + (int) Math.round(floorJitter * 2.5);

                boolean hasIslandSlope = islandSignal > ISLAND_SLOPE_START;
                boolean isAboveSeaIsland = islandSignal > ISLAND_SHORE_LINE;

                int terrainTopY = baseFloorY;
                if (hasIslandSlope) {
                    if (isAboveSeaIsland) {
                        // 陸上部分（Y = 63 〜 70 のなだらかな島）
                        double landRatio = Mth.clamp((islandSignal - ISLAND_SHORE_LINE) / 0.22, 0.0, 1.0);
                        double smoothLand = landRatio * landRatio * (3.0 - 2.0 * landRatio);
                        terrainTopY = SEA_LEVEL + (int) Math.round(smoothLand * 7.0);
                    } else {
                        // 海底(baseFloorY)から海面(SEA_LEVEL)までなだらかに繋がるS字スロープ
                        double t = Mth.clamp((islandSignal - ISLAND_SLOPE_START) / (ISLAND_SHORE_LINE - ISLAND_SLOPE_START), 0.0, 1.0);
                        double smoothSlope = t * t * (3.0 - 2.0 * t);
                        terrainTopY = baseFloorY + (int) Math.round(smoothSlope * (SEA_LEVEL - baseFloorY));
                    }
                }

                // 海面より上の大陸残りかす除去（島の陸上部分のみ残す）
                int airStartY = Math.max(SEA_LEVEL, terrainTopY + 1);
                for (int y = maxBuildY; y >= airStartY; y--) {
                    pos.set(wx, y, wz);
                    if (!chunk.getBlockState(pos).isAir()) {
                        chunk.setBlockState(pos, air, false);
                    }
                }

                // =============================================================
                // 2. 砕けた層の開口部（縦穴）判定：前回の3倍の大きさに拡大
                // =============================================================
                // 波長を約3倍（スケール 0.021 -> 0.0072）にして巨大な開口部を形成
                double shaftWarpX = fbm2D(wx * 0.015, wz * 0.015, seed + 97L, 2) * 18.0;
                double shaftWarpZ = fbm2D(wx * 0.015, wz * 0.015, seed + 99L, 2) * 18.0;
                double shaftBase = fbm2D((wx + shaftWarpX) * 0.0072, (wz + shaftWarpZ) * 0.0072, seed + 101L, 3);
                // 縁の不完全さ・崩れディテール
                double shaftRagged = valueNoise2D(wx * 0.065, wz * 0.065, seed + 107L) * 0.26
                        + valueNoise2D(wx * 0.16, wz * 0.16, seed + 113L) * 0.15;
                // 島および海底斜面の領域では開口部を発生させない
                boolean isBrokenShaft = !hasIslandSlope && ((shaftBase + shaftRagged) > 0.54);

                // 海面（Y=62）から地形頂上（terrainTopY + 1）までは空気も含め100%通常の海水で満たす
                for (int y = SEA_LEVEL - 1; y > terrainTopY; y--) {
                    pos.set(wx, y, wz);
                    if (!chunk.getBlockState(pos).is(Blocks.WATER)) {
                        chunk.setBlockState(pos, water, false);
                    }
                }

                // =============================================================
                // 3. 地形の構築：
                //    A) 島〜なだらかな海底斜面（石と砂利メイン ＋ 島付近＆表面パッチの砂）
                //    B) 通常の砕けた海底クラスト層（深層岩+黒曜石 → ホットスポット → 巨大枝分かれ亀裂）
                // =============================================================
                if (hasIslandSlope) {
                    // 島の近く（水深14ブロック以内・islandSignal > 0.40）かどうか
                    boolean isNearIsland = islandSignal > 0.40;
                    // 表面を部分的に覆う砂パッチノイズ
                    double surfaceSandPatch = fbm2D(wx * 0.055, wz * 0.055, seed + 41L, 3)
                            + valueNoise2D(wx * 0.18, wz * 0.18, seed + 43L) * 0.25;
                    boolean hasSurfaceSand = isNearIsland || (surfaceSandPatch > 0.18);

                    // 表層堆積（砂または砂利）の厚み（2〜4ブロック）
                    int topSedimentDepth = 2 + Math.abs((int) Math.round(valueNoise2D(wx * 0.12, wz * 0.12, seed + 47L) * 2.0));

                    for (int y = terrainTopY; y >= CRUST_BOTTOM_Y; y--) {
                        pos.set(wx, y, wz);
                        int depthFromTop = terrainTopY - y;

                        if (depthFromTop < topSedimentDepth) {
                            if (hasSurfaceSand) {
                                // 島の近く、または表面砂パッチ部分は砂（最表層以外は一部砂利・石へ遷移）
                                chunk.setBlockState(pos, (depthFromTop <= 1 || isNearIsland) ? sand : gravel, false);
                            } else {
                                // 沖合の斜面表層は砂利と石が混ざる
                                double gravelMix = valueNoise3D(wx * 0.22, y * 0.22, wz * 0.22, seed + 53L);
                                chunk.setBlockState(pos, (gravelMix > -0.25) ? gravel : stone, false);
                            }
                        } else if (y >= CRUST_BOTTOM_Y + 3) {
                            // 斜面の本体（中層）：石メイン（一部に砂利ポケット）
                            double stoneMix = valueNoise3D(wx * 0.16, y * 0.16, wz * 0.16, seed + 59L);
                            chunk.setBlockState(pos, (stoneMix > 0.42) ? gravel : stone, false);
                        } else {
                            // 最下部（Y = 20〜22）は石と深層岩が噛み合う基盤層
                            double baseMix = valueNoise3D(wx * 0.25, y * 0.25, wz * 0.25, seed + 61L);
                            chunk.setBlockState(pos, (baseMix > 0.0) ? stone : deepslate, false);
                        }
                    }

                    // 島の周囲の浅瀬（水深2〜12ブロックの砂地・砂利地）にも点在する昆布を生やす
                    if (!isAboveSeaIsland && terrainTopY >= SEA_LEVEL - 14 && terrainTopY <= SEA_LEVEL - 3) {
                        double islandKelp = hash2D(wx, wz, seed + 67L);
                        if (islandKelp > 0.86) {
                            int maxK = Math.min(terrainTopY + 3, SEA_LEVEL - 2);
                            for (int ky = terrainTopY + 1; ky <= maxK; ky++) {
                                pos.set(wx, ky, wz);
                                if (ky == maxK) {
                                    chunk.setBlockState(pos, Blocks.KELP.defaultBlockState().setValue(KelpBlock.AGE, 20), false);
                                } else {
                                    chunk.setBlockState(pos, kelpPlant, false);
                                }
                            }
                        }
                    }
                } else {
                    // 通常の砕けた海底クラスト層（Y = baseFloorY 〜 CRUST_BOTTOM_Y）
                    for (int y = baseFloorY; y >= CRUST_BOTTOM_Y; y--) {
                        pos.set(wx, y, wz);

                        if (isBrokenShaft) {
                            chunk.setBlockState(pos, (y >= baseFloorY - 1) ? water : blackWater, false);
                            continue;
                        }

                        BlockState chosen = selectCrustBlock(
                                wx, y, wz, seed,
                                deepslate, obsidian, smoothBasalt, abyssalStone, extinctMagma, seethingObsidian
                        );
                        chunk.setBlockState(pos, chosen, false);
                    }

                    // 砕けた層の上の「マーブル状砂利（約20%）」と「部分的な昆布」
                    if (!isBrokenShaft) {
                        double gravelWarpX = fbm2D(wx * 0.035, wz * 0.035, seed + 451L, 2) * 8.0;
                        double gravelWarpZ = fbm2D(wx * 0.035, wz * 0.035, seed + 457L, 2) * 8.0;
                        double marbleWave = Math.abs(fbm2D((wx + gravelWarpX) * 0.038, (wz + gravelWarpZ) * 0.038, seed + 461L, 3));
                        boolean isMarbleGravel = marbleWave < 0.088;

                        if (isMarbleGravel) {
                            pos.set(wx, baseFloorY, wz);
                            chunk.setBlockState(pos, gravel, false);
                            if (marbleWave < 0.042 && baseFloorY - 1 >= CRUST_BOTTOM_Y) {
                                pos.set(wx, baseFloorY - 1, wz);
                                chunk.setBlockState(pos, gravel, false);
                            }

                            double kelpPatch = fbm2D(wx * 0.055, wz * 0.055, seed + 479L, 2);
                            double kelpSpot = hash2D(wx, wz, seed + 487L);
                            if (kelpPatch > 0.15 && kelpSpot > 0.25) {
                                int kelpHeight = 2 + (int) Math.floor(((kelpSpot - 0.25) / 0.75) * 7.0);
                                int topKelpY = Math.min(baseFloorY + kelpHeight, SEA_LEVEL - 2);
                                for (int ky = baseFloorY + 1; ky <= topKelpY; ky++) {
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

                // =============================================================
                // 4. 第2層：巨大スポンジ状水中空洞（黒い水100%充填・空気なし）
                //    ＋ 深く乱れた侵食境界の海淵石 ＆ 泥・凝灰岩堆積層
                // =============================================================
                int heightSpan = (CRUST_BOTTOM_Y - 1) - ABYSS_FLOOR_Y + 1;
                boolean[] isCavityColumn = new boolean[heightSpan];

                for (int idx = 0; idx < heightSpan; idx++) {
                    int y = (CRUST_BOTTOM_Y - 1) - idx;
                    isCavityColumn[idx] = isGiantSpongeCavity(wx, y, wz, seed, isBrokenShaft, hasIslandSlope);
                }

                double sedimentPatch = fbm2D(wx * 0.032, wz * 0.032, seed + 503L, 3);
                int sedimentThickness = (sedimentPatch > 0.05)
                        ? Mth.clamp((int) Math.round((sedimentPatch - 0.05) * 14.0) + 2, 2, 10)
                        : 0;
                int mudSurfaceLayers = (sedimentThickness >= 5) ? 2 : 1;

                for (int idx = 0; idx < heightSpan; idx++) {
                    int y = (CRUST_BOTTOM_Y - 1) - idx;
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

    /**
     * 砕けた層のブロック選定：
     * 1) ベース：深層岩(65%) + 黒曜石(35%) の混合
     * 2) ホットスポット塊：滑らかな玄武岩＋絶えたマグマの岩塊
     * 3) 大型化・枝分かれ強化された「煮える黒曜石」の派手なひび割れネットワーク ＋ 縁取り侵食する「海淵石」
     */
    private BlockState selectCrustBlock(int x, int y, int z, long seed,
                                        BlockState deepslate, BlockState obsidian,
                                        BlockState smoothBasalt, BlockState abyssalStone,
                                        BlockState extinctMagma, BlockState seethingObsidian) {
        // ホットスポット岩塊のサイズを広げ、大きな地熱地帯を形成
        double blobWarpX = fbm3D(x * 0.045, y * 0.06, z * 0.045, seed + 201L, 2) * 6.5;
        double blobWarpZ = fbm3D(x * 0.045, y * 0.06, z * 0.045, seed + 207L, 2) * 6.5;
        double blobDistance = cellularBlobDistance3D((x + blobWarpX) * 0.030, y * 0.050, (z + blobWarpZ) * 0.030, seed + 211L);
        double blobEdgeNoise = valueNoise3D(x * 0.18, y * 0.22, z * 0.18, seed + 223L) * 0.14;
        boolean isHotspotBlob = (blobDistance + blobEdgeNoise) < 0.48;

        if (isHotspotBlob) {
            // 大きなうねりワープを掛けて、ダイナミックに折れ曲がる亀裂ネットワークを生成
            double cWarpX = fbm3D(x * 0.08, y * 0.08, z * 0.08, seed + 301L, 2) * 5.0;
            double cWarpZ = fbm3D(x * 0.08, y * 0.08, z * 0.08, seed + 307L, 2) * 5.0;
            double wx = x + cWarpX;
            double wz = z + cWarpZ;

            // 1. 太い主幹マグマ亀裂（幅4〜6ブロック級の大割れ目）
            double mainCrack = Math.abs(fbm3D(wx * 0.045, y * 0.03, wz * 0.045, seed + 311L, 2));
            // 2. 主幹から角度を変えて枝分かれする中規模サブ亀裂
            double branchCrack = Math.abs(fbm3D((wx - wz * 0.65) * 0.085, y * 0.04, (wz + wx * 0.65) * 0.085, seed + 319L, 2));
            // 3. さらに細かく広がる第2枝分かれ亀裂
            double subBranchCrack = Math.abs(valueNoise3D((wx + wz * 0.5) * 0.15, y * 0.05, (wz - wx * 0.5) * 0.15, seed + 323L));

            // 最も近い亀裂までの統合距離（小さいほど亀裂の中心）
            double unifiedCrackDist = Math.min(mainCrack, Math.min(branchCrack * 1.15, subBranchCrack * 1.45));

            // 亀裂を縁取り侵食する海淵石用の激しいギザギザ侵食ノイズ
            double erosionFinger = Math.abs(valueNoise3D(x * 0.28, y * 0.28, z * 0.28, seed + 317L)) * 0.095
                    + Math.abs(valueNoise3D(x * 0.58, y * 0.58, z * 0.58, seed + 331L)) * 0.055;

            boolean insideCore = (blobDistance + blobEdgeNoise) < 0.41;

            if (insideCore && unifiedCrackDist < 0.072) {
                // 派手に枝分かれする煮える黒曜石のひび割れ本体
                return seethingObsidian;
            } else if (unifiedCrackDist < (0.175 + erosionFinger)) {
                // ひび割れと枝分かれを広く縁取り侵食する海淵石
                return abyssalStone;
            } else {
                // ホットスポット塊の本体：滑らかな玄武岩 ＋ 絶えたマグマブロック
                double magmaMix = fbm3D(x * 0.13, y * 0.16, z * 0.13, seed + 347L, 2)
                        + valueNoise3D(x * 0.32, y * 0.32, z * 0.32, seed + 353L) * 0.3;
                return (magmaMix > 0.20) ? extinctMagma : smoothBasalt;
            }
        }

        // ベース層：深層岩 65% ＋ 黒曜石 35% の混合
        double baseNoise = fbm3D(x * 0.09, y * 0.14, z * 0.09, seed + 401L, 2)
                + valueNoise3D(x * 0.30, y * 0.30, z * 0.30, seed + 409L) * 0.32;
        double normalized = baseNoise * 0.5 + 0.5;
        return (normalized < 0.65) ? deepslate : obsidian;
    }

    /**
     * 砕けた層より下での海淵石・深層岩の壁面選定（深く乱れた侵食境界線）
     */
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

    /**
     * 超巨大スポンジ状水中空洞の判定
     */
    private boolean isGiantSpongeCavity(int x, int y, int z, long seed, boolean isBrokenShaft, boolean hasIslandSlope) {
        if (isBrokenShaft && y >= 10) {
            return true;
        }

        double bottomSeal = 0.0;
        if (y < -38) {
            bottomSeal = (-38 - y) * 0.14;
        }
        double topSeal = 0.0;
        if (y > 16 && !isBrokenShaft) {
            // 島・海底斜面の直下は天井岩盤をさらに厚く保ち、斜面が崩落しないようにする
            topSeal = (y - 16) * (hasIslandSlope ? 0.24 : 0.12);
        }

        double warpX = fbm3D(x * 0.022, y * 0.025, z * 0.022, seed + 701L, 2) * 10.0;
        double warpY = fbm3D(x * 0.022, y * 0.025, z * 0.022, seed + 709L, 2) * 6.0;
        double warpZ = fbm3D(x * 0.022, y * 0.025, z * 0.022, seed + 719L, 2) * 10.0;

        double wx = x + warpX;
        double wy = y + warpY;
        double wz = z + warpZ;

        double megaChamber = fbm3D(wx * 0.021, wy * 0.028, wz * 0.021, seed + 809L, 2);

        double tunnelA = Math.abs(fbm3D(wx * 0.026, wy * 0.032, wz * 0.026, seed + 821L, 2));
        double tunnelB = Math.abs(fbm3D(wx * 0.026, wy * 0.032, wz * 0.026, seed + 829L, 2));
        boolean isGiantTunnel = (tunnelA < 0.095 && tunnelB < 0.14);

        double effectiveValue = megaChamber - bottomSeal - topSeal;
        return effectiveValue > -0.06 || (isGiantTunnel && bottomSeal < 0.45 && topSeal < 0.25);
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

    private static double cellularBlobDistance3D(double x, double y, double z, long seed) {
        int xi = Mth.floor(x);
        int yi = Mth.floor(y);
        int zi = Mth.floor(z);
        double minDistSq = 100.0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int cx = xi + dx;
                    int cy = yi + dy;
                    int cz = zi + dz;

                    double px = cx + 0.15 + (hash3D(cx, cy, cz, seed) * 0.5 + 0.5) * 0.70;
                    double py = cy + 0.15 + (hash3D(cx, cy, cz, seed + 31L) * 0.5 + 0.5) * 0.70;
                    double pz = cz + 0.15 + (hash3D(cx, cy, cz, seed + 67L) * 0.5 + 0.5) * 0.70;

                    double distSq = (x - px) * (x - px) + (y - py) * (y - py) + (z - pz) * (z - pz);
                    if (distSq < minDistSq) {
                        minDistSq = distSq;
                    }
                }
            }
        }
        return Math.sqrt(minDistSq);
    }

    // =========================================================================
    // 高速・決定論的ノイズ関数群
    // =========================================================================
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