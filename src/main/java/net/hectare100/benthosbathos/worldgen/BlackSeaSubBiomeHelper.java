package net.hectare100.benthosbathos.worldgen;

import net.hectare100.benthosbathos.block.AbyssSeaweedBlock;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class BlackSeaSubBiomeHelper {

    private BlackSeaSubBiomeHelper() {}

    // =========================================================================
    // 1. 地上サブバイオーム定義（通常 + 3種 / 合計40%以下で分散）
    // =========================================================================
    public enum SurfaceType {
        STANDARD,         // 通常地帯（約60%）
        SPIRE_HIGHLANDS,  // 1. 尖塔高野（約18% / 45度以上の急傾斜・雪氷層あり・シンクホール非重複）
        BASIN_TERRACE,    // 2. 溜水層（約15% / 完全水平三角柱・上面に1〜2マスの水溜まり）
        MOLTEN_RIFT       // 3. 融解層（約7% / 狭小スポット・上面に煮える黒曜石/マグマ/ブラックストーンの亀裂）
    }

    // =========================================================================
    // 2. 地下サブバイオーム定義（通常 + 4種）
    // =========================================================================
    public enum AbyssType {
        STANDARD,      // 通常空洞
        SMALL_BUBBLE,  // 1. スモールバブル（半径6〜16の連結泡 ＋ まばらなバイオプラント）
        BIG_BUBBLE,    // 2. ビッグバブル（半径32級の巨大泡5個連結 ＋ 壁面の黒曜石亀裂）
        PILLAR_CAVERN, // 3. 柱状地帯（無数の鍾乳石柱 ＋ 天井付近に少数のバイオプラント）
        TETRAPODS      // 4. テトラポッズ（5〜8立方マスの正四面体ジオード壁 ＋ 低確率ベントス結晶鉱石コア）
    }

    /**
     * 地上サブバイオーム判定（三角柱の中心座標などで評価）
     */
    public static SurfaceType getSurfaceType(int wx, int wz, double distFromSinkhole, long seed) {
        // 3. 融解層：ごく狭いスポット規模（波長約48m）で局所発生（約7%）
        double moltenNoise = fbm2D(wx * 0.021, wz * 0.021, seed ^ 0x4D4F4C54L, 2);
        if (moltenNoise > 0.62) {
            return SurfaceType.MOLTEN_RIFT;
        }

        // 広域ノイズ（波長約220m）で尖塔高野・溜水層・通常地帯を振り分け
        double regionNoise = fbm2D(wx * 0.0045, wz * 0.0045, seed ^ 0x53555246L, 3);

        // 1. 尖塔高野（シンクホールすり鉢半径112m＋安全マージン内では絶対に生成しない）
        if (regionNoise > 0.36) {
            if (distFromSinkhole > 136.0) {
                return SurfaceType.SPIRE_HIGHLANDS;
            }
            return SurfaceType.STANDARD;
        }

        // 2. 溜水層
        if (regionNoise < -0.40) {
            return SurfaceType.BASIN_TERRACE;
        }

        return SurfaceType.STANDARD;
    }

    /**
     * 地下サブバイオーム判定（地上とは独立した別シードノイズ）
     */
    public static AbyssType getAbyssType(int wx, int wz, long seed) {
        double n1 = fbm2D(wx * 0.0052, wz * 0.0052, seed ^ 0x41425953L, 3);
        double n2 = fbm2D(wx * 0.0068 + 137.5, wz * 0.0068 - 91.2, seed ^ 0x43415645L, 2);

        if (n1 > 0.34) {
            return (n2 > 0.0) ? AbyssType.SMALL_BUBBLE : AbyssType.BIG_BUBBLE;
        }
        if (n1 < -0.34) {
            return (n2 > 0.0) ? AbyssType.PILLAR_CAVERN : AbyssType.TETRAPODS;
        }
        return AbyssType.STANDARD;
    }

    // =========================================================================
    // 地上サブバイオーム用：上面変調（融解層のひび割れ・尖塔の雪氷判定）
    // =========================================================================

    /**
     * 融解層（MOLTEN_RIFT）における三角柱上面のひび割れブロック判定
     * @return ひび割れ対象なら置換ブロック（煮える黒曜石 / マグマブロック / ブラックストーン）、対象外なら null
     */
    public static BlockState getMoltenRiftCrackBlock(int wx, int wz, long seed) {
        // 鋭いリッジノイズで細いひび割れラインを抽出
        double n = fbm2D(wx * 0.095, wz * 0.095, seed ^ 0x52494654L, 2);
        double ridge = 1.0 - Math.abs(n);
        if (ridge < 0.84) {
            return null;
        }
        long h = hash3(wx, 0, wz, seed);
        int roll = (int) Math.floorMod(h, 100);
        if (roll < 42) {
            return ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState();
        } else if (roll < 72) {
            return Blocks.MAGMA_BLOCK.defaultBlockState();
        } else {
            return Blocks.BLACKSTONE.defaultBlockState();
        }
    }

    /**
     * 尖塔高野（SPIRE_HIGHLANDS）の三角柱上層を雪・青氷・氷塊にするか判定
     */
    public static BlockState getSpireIceCapBlock(int wx, int y, int wz, int topY, long seed) {
        int depthFromTop = topY - y;
        if (depthFromTop == 0) {
            long h = hash3(wx, y, wz, seed);
            return (Math.floorMod(h, 10) < 6)
                    ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : Blocks.PACKED_ICE.defaultBlockState();
        }
        long h = hash3(wx, y, wz, seed);
        return (Math.floorMod(h, 10) < 4)
                ? Blocks.BLUE_ICE.defaultBlockState()
                : Blocks.PACKED_ICE.defaultBlockState();
    }

    // =========================================================================
    // 地下サブバイオーム用：構造・ギミック生成ロジック
    // =========================================================================

    /**
     * 1. スモールバブル：半径6〜16の小さな泡が密に連結する空洞判定
     */
    public static boolean isInsideSmallBubble(int wx, int wy, int wz, long seed) {
        int cellSize = 18;
        int cx = Math.floorDiv(wx, cellSize);
        int cy = Math.floorDiv(wy, cellSize);
        int cz = Math.floorDiv(wz, cellSize);

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int gx = cx + dx;
                    int gy = cy + dy;
                    int gz = cz + dz;
                    long h = hash3(gx, gy, gz, seed ^ 0x534D414CL);
                    // セルの約70%に泡を発生させて数珠つなぎに連結
                    if (Math.floorMod(h, 10) >= 7) continue;

                    double bx = (gx + 0.2 + 0.6 * unitFloat(h, 0)) * cellSize;
                    double by = (gy + 0.2 + 0.6 * unitFloat(h, 8)) * cellSize;
                    double bz = (gz + 0.2 + 0.6 * unitFloat(h, 16)) * cellSize;
                    double radius = 6.0 + 10.0 * unitFloat(h, 24); // 半径 6〜16

                    double distSq = (wx - bx) * (wx - bx) + (wy - by) * (wy - by) + (wz - bz) * (wz - bz);
                    if (distSq <= radius * radius) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 2. ビッグバブル：半径32マス級の巨大泡が5個重なり合う大広間判定
     */
    public static boolean isInsideBigBubbleCluster(int wx, int wy, int wz, long seed) {
        int macroCell = 112;
        int mx = Math.floorDiv(wx, macroCell);
        int mz = Math.floorDiv(wz, macroCell);

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = mx + dx;
                int gz = mz + dz;
                long baseHash = hash3(gx, 0, gz, seed ^ 0x42494742L);
                double anchorX = (gx + 0.5) * macroCell;
                double anchorY = 4.0 + 16.0 * unitFloat(baseHash, 0); // Y = 4〜20 付近を中心に上下へ広がる
                double anchorZ = (gz + 0.5) * macroCell;

                // 5つの半径32級バブルを少しずつずらして重ねる
                for (int i = 0; i < 5; i++) {
                    long bh = hash3(gx * 7 + i, i * 13, gz * 7 - i, seed ^ 0x42494742L);
                    double ox = (unitFloat(bh, 0) - 0.5) * 44.0;
                    double oy = (unitFloat(bh, 8) - 0.5) * 26.0;
                    double oz = (unitFloat(bh, 16) - 0.5) * 44.0;
                    double radius = 28.0 + 7.0 * unitFloat(bh, 24); // 半径 28〜35（約32マス級）

                    double ddx = wx - (anchorX + ox);
                    double ddy = wy - (anchorY + oy);
                    double ddz = wz - (anchorZ + oz);
                    if (ddx * ddx + ddy * ddy + ddz * ddz <= radius * radius) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 2. ビッグバブル壁面用：黒曜石（＋一部煮える黒曜石）の亀裂判定
     */
    public static BlockState getBigBubbleWallCrack(int wx, int wy, int wz, long seed) {
        double n = fbm3D(wx * 0.055, wy * 0.055, wz * 0.055, seed ^ 0x42424352L);
        double ridge = 1.0 - Math.abs(n);
        if (ridge > 0.87) {
            long h = hash3(wx, wy, wz, seed);
            return (Math.floorMod(h, 8) == 0)
                    ? ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState()
                    : Blocks.OBSIDIAN.defaultBlockState();
        }
        return null;
    }

    /**
     * 3. 柱状地帯：無数の鍾乳石状の石柱判定（上下から伸びて繋がる太さ変動柱）
     */
    public static boolean isPillarColumn(int wx, int wy, int wz, long seed) {
        int cell = 10;
        int cx = Math.floorDiv(wx, cell);
        int cz = Math.floorDiv(wz, cell);

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int gx = cx + dx;
                int gz = cz + dz;
                long h = hash3(gx, 19, gz, seed ^ 0x50494C4CL);
                // 10x10セルの約45%に石柱を配置
                if (Math.floorMod(h, 100) >= 45) continue;

                double px = (gx + 0.25 + 0.5 * unitFloat(h, 0)) * cell;
                double pz = (gz + 0.25 + 0.5 * unitFloat(h, 8)) * cell;

                // Y座標に応じて中ほどがくびれ、天井・床に向かって太くなる鍾乳石プロファイル
                double wave = Math.sin((wy + unitFloat(h, 16) * 20.0) * 0.14);
                double radius = 1.1 + 1.35 * Math.abs(wave) + 0.6 * unitFloat(h, 24);

                double distSq = (wx - px) * (wx - px) + (wz - pz) * (wz - pz);
                if (distSq <= radius * radius) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 4. テトラポッズ：5〜8立方マス範囲の正四面体ジオード壁と、低確率のベントス結晶鉱石コア判定
     * @return 正四面体の内部であれば配置すべき BlockState（コアなら BENTHOS_CRYSTAL_ORE、殻なら海淵石/深層岩）、外部なら null
     */
    public static BlockState getTetrapodBlock(int wx, int wy, int wz, long seed) {
        int grid = 7; // 5〜8立方マスの範囲に収まるセル間隔
        int cx = Math.floorDiv(wx, grid);
        int cy = Math.floorDiv(wy, grid);
        int cz = Math.floorDiv(wz, grid);

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int gx = cx + dx;
                    int gy = cy + dy;
                    int gz = cz + dz;
                    long h = hash3(gx, gy, gz, seed ^ 0x54455452L);

                    double centerX = (gx + 0.25 + 0.5 * unitFloat(h, 0)) * grid;
                    double centerY = (gy + 0.25 + 0.5 * unitFloat(h, 8)) * grid;
                    double centerZ = (gz + 0.25 + 0.5 * unitFloat(h, 16)) * grid;

                    // 正四面体の外接球半径 R = 2.6〜3.9（一辺 約4.2〜6.4マス → 5〜8立方マス内に収まる）
                    double radius = 2.6 + 1.3 * unitFloat(h, 24);

                    // セルごとの擬似回転角（ヨー・ピッチ）
                    double yaw = unitFloat(h, 32) * Math.PI * 2.0;
                    double pitch = (unitFloat(h, 40) - 0.5) * Math.PI;

                    double relX = wx + 0.5 - centerX;
                    double relY = wy + 0.5 - centerY;
                    double relZ = wz + 0.5 - centerZ;

                    if (isPointInsideRegularTetrahedron(relX, relY, relZ, radius, yaw, pitch)) {
                        // 低確率（約14%）の正四面体のみ、中心コア（1〜9マス相当の半径）にベントス結晶鉱石を生成
                        boolean hasOreCore = (Math.floorMod(h >>> 8, 100) < 14);
                        if (hasOreCore) {
                            double coreRadius = 0.75 + 0.65 * unitFloat(h, 48); // 約1〜9ブロック規模のコア
                            if (relX * relX + relY * relY + relZ * relZ <= coreRadius * coreRadius) {
                                return ModBlocks.BENTHOS_CRYSTAL_ORE.get().defaultBlockState();
                            }
                        }
                        return (Math.floorMod(h, 3) == 0)
                                ? Blocks.DEEPSLATE.defaultBlockState()
                                : ModBlocks.ABYSSAL_STONE.get().defaultBlockState();
                    }
                }
            }
        }
        return null;
    }

    /**
     * 回転した正四面体の4面半空間交差判定
     */
    private static boolean isPointInsideRegularTetrahedron(double x, double y, double z,
                                                           double r, double yaw, double pitch) {
        // Y軸回転（yaw）
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        double x1 = x * cosY - z * sinY;
        double z1 = x * sinY + z * cosY;

        // X軸回転（pitch）
        double cosP = Math.cos(pitch), sinP = Math.sin(pitch);
        double y2 = y * cosP - z1 * sinP;
        double z2 = y * sinP + z1 * cosP;

        // 正四面体の4つの外向き単位法線ベクトル（内接球半径 = r / 3.0）
        double inRadius = r / 3.0;
        final double invSqrt3 = 0.57735026919;

        double d1 = ( x1 + y2 + z2) * invSqrt3;
        double d2 = ( x1 - y2 - z2) * invSqrt3;
        double d3 = (-x1 + y2 - z2) * invSqrt3;
        double d4 = (-x1 - y2 + z2) * invSqrt3;

        return d1 <= inRadius && d2 <= inRadius && d3 <= inRadius && d4 <= inRadius;
    }

    /**
     * バイオプラント生成（アビスランプのコア ＋ 周囲壁面へのアビスシーウィード侵食）
     * ※空洞内の壁・天井に接する流体/空気座標に対して呼び出す
     */
    public static void placeBioPlant(WorldGenLevel level, BlockPos corePos, BlockState fillFluid, RandomSource random) {
        // コアとなるアビスランプを1〜2個配置
        level.setBlock(corePos, ModBlocks.ABYSS_LAMP.get().defaultBlockState(), 2);
        if (random.nextBoolean()) {
            BlockPos second = corePos.relative(Direction.getRandom(random));
            if (level.getBlockState(second).isSolidRender(level, second)) {
                level.setBlock(second, ModBlocks.ABYSS_LAMP.get().defaultBlockState(), 2);
            }
        }

        // 周囲半径 2〜3 マスの固体面にアビスシーウィード（水没対応）を侵食配置
        boolean isWater = !fillFluid.getFluidState().isEmpty();
        int spread = 2 + random.nextInt(2);
        for (int dx = -spread; dx <= spread; dx++) {
            for (int dy = -spread; dy <= spread; dy++) {
                for (int dz = -spread; dz <= spread; dz++) {
                    if (dx * dx + dy * dy + dz * dz > spread * spread + 1) continue;
                    if (random.nextFloat() > 0.55F) continue;

                    BlockPos target = corePos.offset(dx, dy, dz);
                    BlockState current = level.getBlockState(target);
                    if (!current.isAir() && !current.is(Blocks.WATER) && !current.is(fillFluid.getBlock())) {
                        continue;
                    }

                    BlockState weedState = ModBlocks.ABYSS_SEAWEED.get().defaultBlockState()
                            .setValue(AbyssSeaweedBlock.WATERLOGGED, isWater);
                    boolean attached = false;

                    for (Direction dir : Direction.values()) {
                        BlockPos supportPos = target.relative(dir);
                        BlockState supportState = level.getBlockState(supportPos);
                        if (!supportState.is(ModBlocks.ABYSS_LAMP.get())
                                && supportState.isFaceSturdy(level, supportPos, dir.getOpposite())) {
                            weedState = weedState.setValue(AbyssSeaweedBlock.getFaceProperty(dir), true);
                            attached = true;
                        }
                    }

                    if (attached) {
                        level.setBlock(target, weedState, 2);
                    }
                }
            }
        }
    }

    // =========================================================================
    // 軽量ノイズ・ハッシュユーティリティ
    // =========================================================================

    private static double fbm2D(double x, double z, long seed, int octaves) {
        double sum = 0.0;
        double amp = 0.5;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += valueNoise2D(x * freq, z * freq, seed + i * 1013L) * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    private static double valueNoise2D(double x, double z, long seed) {
        int ix = Mth.floor(x);
        int iz = Mth.floor(z);
        double fx = x - ix;
        double fz = z - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uz = fz * fz * (3.0 - 2.0 * fz);

        double n00 = signedUnit(hash3(ix, 0, iz, seed));
        double n10 = signedUnit(hash3(ix + 1, 0, iz, seed));
        double n01 = signedUnit(hash3(ix, 0, iz + 1, seed));
        double n11 = signedUnit(hash3(ix + 1, 0, iz + 1, seed));

        double nx0 = Mth.lerp(ux, n00, n10);
        double nx1 = Mth.lerp(ux, n01, n11);
        return Mth.lerp(uz, nx0, nx1);
    }

    private static double fbm3D(double x, double y, double z, long seed) {
        int ix = Mth.floor(x);
        int iy = Mth.floor(y);
        int iz = Mth.floor(z);
        double fx = x - ix;
        double fy = y - iy;
        double fz = z - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uy = fy * fy * (3.0 - 2.0 * fy);
        double uz = fz * fz * (3.0 - 2.0 * fz);

        double c000 = signedUnit(hash3(ix, iy, iz, seed));
        double c100 = signedUnit(hash3(ix + 1, iy, iz, seed));
        double c010 = signedUnit(hash3(ix, iy + 1, iz, seed));
        double c110 = signedUnit(hash3(ix + 1, iy + 1, iz, seed));
        double c001 = signedUnit(hash3(ix, iy, iz + 1, seed));
        double c101 = signedUnit(hash3(ix + 1, iy, iz + 1, seed));
        double c011 = signedUnit(hash3(ix, iy + 1, iz + 1, seed));
        double c111 = signedUnit(hash3(ix + 1, iy + 1, iz + 1, seed));

        double x00 = Mth.lerp(ux, c000, c100);
        double x10 = Mth.lerp(ux, c010, c110);
        double x01 = Mth.lerp(ux, c001, c101);
        double x11 = Mth.lerp(ux, c011, c111);

        double y0 = Mth.lerp(uy, x00, x10);
        double y1 = Mth.lerp(uy, x01, x11);
        return Mth.lerp(uz, y0, y1);
    }

    private static long hash3(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 668265263L) ^ (z * 2147483647L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return h ^ (h >>> 16);
    }

    private static double signedUnit(long h) {
        return ((h & 0xFFFFL) / 32767.5) - 1.0;
    }

    private static double unitFloat(long h, int shift) {
        return ((h >>> shift) & 0xFFL) / 255.0;
    }
}