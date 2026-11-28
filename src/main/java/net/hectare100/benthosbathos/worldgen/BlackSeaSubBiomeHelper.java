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
    // 1. 地上サブバイオーム定義（通常 + 3種 / 互いの間に必ず通常地帯を挟む）
    // =========================================================================
    public enum SurfaceType {
        STANDARD,         // 通常地帯（緩衝帯兼メイン地形）
        SPIRE_HIGHLANDS,  // 1. 尖塔高野（45度以上の急傾斜・雪氷層あり・シンクホール非重複）
        BASIN_TERRACE,    // 2. 溜水層（水平三角柱＋外周1マス高の縁取り椀＋水溜まり）
        MOLTEN_RIFT       // 3. 融解層（狭小スポット・上面に煮える黒曜石/マグマ/ブラックストーンの亀裂）
    }

    // =========================================================================
    // 2. 地下サブバイオーム定義（通常 + 4種 / マクロセル独立配置で相互非干渉）
    // =========================================================================
    public enum AbyssType {
        STANDARD,      // 通常空洞
        SMALL_BUBBLE,  // 1. スモールバブル（半径4〜9の小型連結泡 ＋ 密度半減・高侵食バイオプラント）
        BIG_BUBBLE,    // 2. ビッグバブル（半径32級の巨大泡5個連結 ＋ 壁面の黒曜石亀裂）
        PILLAR_CAVERN, // 3. 柱状地帯（無数の鍾乳石柱 ＋ 天井付近に少数のバイオプラント）
        TETRAPODS      // 4. テトラポッズ（16〜32立方マス級の大型正四面体が壁沿いに群生・プラントなし）
    }

    /**
     * 地上サブバイオーム判定
     * 144x144マスのマクロセル内に最大1つだけ特殊エリアを配置し、外周に必ずSTANDARD緩衝帯を確保する
     */
    public static SurfaceType getSurfaceType(int wx, int wz, double distFromSinkhole, long seed) {
        final int macroCell = 144;
        int gx = Math.floorDiv(wx, macroCell);
        int gz = Math.floorDiv(wz, macroCell);

        long h = hash3(gx, 11, gz, seed ^ 0x53555246L);
        int roll = (int) Math.floorMod(h, 100);

        // 約52%のセルは完全に通常地帯（STANDARD）
        if (roll < 52) {
            return SurfaceType.STANDARD;
        }

        // セル内でのスポット中心位置（端から44マス以上内側に制限し、隣セルの特殊エリアと絶対に接触させない）
        double cx = (gx + 0.32 + 0.36 * unitFloat(h, 0)) * macroCell;
        double cz = (gz + 0.32 + 0.36 * unitFloat(h, 8)) * macroCell;

        SurfaceType candidate;
        double maxRadius;
        if (roll < 74) {
            candidate = SurfaceType.SPIRE_HIGHLANDS;
            maxRadius = 42.0;
        } else if (roll < 91) {
            candidate = SurfaceType.BASIN_TERRACE;
            maxRadius = 40.0;
        } else {
            candidate = SurfaceType.MOLTEN_RIFT;
            maxRadius = 26.0; // 融解層は狭いスポット規模
        }

        // 境界に少し有機的なゆらぎを持たせつつ、安全半径内に収める
        double angle = Math.atan2(wz - cz, wx - cx);
        double wobble = 0.85 + 0.15 * Math.sin(angle * 3.0 + unitFloat(h, 16) * 6.28);
        double effectiveR = maxRadius * wobble;

        double distSq = (wx - cx) * (wx - cx) + (wz - cz) * (wz - cz);
        if (distSq > effectiveR * effectiveR) {
            return SurfaceType.STANDARD;
        }

        // 尖塔高野はシンクホールすり鉢半径＋安全マージン内では生成しない
        if (candidate == SurfaceType.SPIRE_HIGHLANDS && distFromSinkhole <= 140.0) {
            return SurfaceType.STANDARD;
        }

        return candidate;
    }

    /**
     * 地下サブバイオーム判定
     * 176x176マスのマクロセル内に独立配置し、サブバイオーム同士の浸食・巨大泡への混入を防止する
     */
    public static AbyssType getAbyssType(int wx, int wz, long seed) {
        final int macroCell = 176;
        int gx = Math.floorDiv(wx, macroCell);
        int gz = Math.floorDiv(wz, macroCell);

        long h = hash3(gx, 29, gz, seed ^ 0x41425953L);
        int roll = (int) Math.floorMod(h, 100);

        // 約36%のセルは全域デフォルト空洞（STANDARD）
        if (roll < 36) {
            return AbyssType.STANDARD;
        }

        double cx = (gx + 0.35 + 0.30 * unitFloat(h, 0)) * macroCell;
        double cz = (gz + 0.35 + 0.30 * unitFloat(h, 8)) * macroCell;

        AbyssType candidate;
        double maxRadius;
        if (roll < 52) {
            candidate = AbyssType.SMALL_BUBBLE;
            maxRadius = 56.0;
        } else if (roll < 68) {
            // ビッグバブルは半径32級の5連泡が収まる広めの専用領域を確保し、他エリアを一切寄せ付けない
            candidate = AbyssType.BIG_BUBBLE;
            maxRadius = 64.0;
        } else if (roll < 84) {
            candidate = AbyssType.PILLAR_CAVERN;
            maxRadius = 56.0;
        } else {
            candidate = AbyssType.TETRAPODS;
            maxRadius = 56.0;
        }

        double distSq = (wx - cx) * (wx - cx) + (wz - cz) * (wz - cz);
        if (distSq > maxRadius * maxRadius) {
            return AbyssType.STANDARD;
        }

        return candidate;
    }

    // =========================================================================
    // 地上サブバイオーム用：上面変調
    // =========================================================================

    public static BlockState getMoltenRiftCrackBlock(int wx, int wz, long seed) {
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

    public static BlockState getSpireIceCapBlock(int wx, int y, int wz, int topY, long seed) {
        int depthFromTop = topY - y;
        long h = hash3(wx, y, wz, seed);
        if (depthFromTop == 0) {
            return (Math.floorMod(h, 10) < 6)
                    ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : Blocks.PACKED_ICE.defaultBlockState();
        }
        return (Math.floorMod(h, 10) < 4)
                ? Blocks.BLUE_ICE.defaultBlockState()
                : Blocks.PACKED_ICE.defaultBlockState();
    }

    // =========================================================================
    // 地下サブバイオーム用：構造・ギミック生成ロジック
    // =========================================================================

    /**
     * 1. スモールバブル：以前より一回り小さい半径 4.0〜9.0 の小気泡が密に連なる空洞判定
     */
    public static boolean isInsideSmallBubble(int wx, int wy, int wz, long seed) {
        int cellSize = 13;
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
                    if (Math.floorMod(h, 10) >= 7) continue;

                    double bx = (gx + 0.2 + 0.6 * unitFloat(h, 0)) * cellSize;
                    double by = (gy + 0.2 + 0.6 * unitFloat(h, 8)) * cellSize;
                    double bz = (gz + 0.2 + 0.6 * unitFloat(h, 16)) * cellSize;
                    double radius = 4.0 + 5.0 * unitFloat(h, 24); // 半径 4.0〜9.0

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
     * 2. ビッグバブル：マクロセル中心に半径32マス級の巨大泡が5個重なり合う大広間判定
     */
    public static boolean isInsideBigBubbleCluster(int wx, int wy, int wz, long seed) {
        final int macroCell = 176;
        int gx = Math.floorDiv(wx, macroCell);
        int gz = Math.floorDiv(wz, macroCell);

        long h = hash3(gx, 29, gz, seed ^ 0x41425953L);
        double anchorX = (gx + 0.35 + 0.30 * unitFloat(h, 0)) * macroCell;
        double anchorZ = (gz + 0.35 + 0.30 * unitFloat(h, 8)) * macroCell;
        double anchorY = 6.0 + 14.0 * unitFloat(h, 16);

        for (int i = 0; i < 5; i++) {
            long bh = hash3(gx * 7 + i, i * 13, gz * 7 - i, seed ^ 0x42494742L);
            double ox = (unitFloat(bh, 0) - 0.5) * 38.0;
            double oy = (unitFloat(bh, 8) - 0.5) * 24.0;
            double oz = (unitFloat(bh, 16) - 0.5) * 38.0;
            double radius = 28.0 + 6.0 * unitFloat(bh, 24); // 半径 28〜34（約32マス級）

            double ddx = wx - (anchorX + ox);
            double ddy = wy - (anchorY + oy);
            double ddz = wz - (anchorZ + oz);
            if (ddx * ddx + ddy * ddy + ddz * ddz <= radius * radius) {
                return true;
            }
        }
        return false;
    }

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
     * 3. 柱状地帯：無数の鍾乳石状の石柱判定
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
                if (Math.floorMod(h, 100) >= 45) continue;

                double px = (gx + 0.25 + 0.5 * unitFloat(h, 0)) * cell;
                double pz = (gz + 0.25 + 0.5 * unitFloat(h, 8)) * cell;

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
     * 4. テトラポッズ：16〜32立方マス相当の大型正四面体（壁面沿い専用・空間中央は埋めない）
     */
    public static BlockState getTetrapodBlock(int wx, int wy, int wz, long seed) {
        int grid = 10; // 大型化した正四面体が壁面に沿って群生する間隔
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

                    // 壁面に沿って適度な間隔で群生（75%発生）
                    if (Math.floorMod(h, 100) >= 75) continue;

                    double centerX = (gx + 0.25 + 0.5 * unitFloat(h, 0)) * grid;
                    double centerY = (gy + 0.25 + 0.5 * unitFloat(h, 8)) * grid;
                    double centerZ = (gz + 0.25 + 0.5 * unitFloat(h, 16)) * grid;

                    // 体積 約16〜32立方マス（一辺 約5.1〜6.5マス → 外接球半径 R = 3.2〜4.1）
                    double radius = 3.2 + 0.9 * unitFloat(h, 24);

                    double yaw = unitFloat(h, 32) * Math.PI * 2.0;
                    double pitch = (unitFloat(h, 40) - 0.5) * Math.PI;

                    double relX = wx + 0.5 - centerX;
                    double relY = wy + 0.5 - centerY;
                    double relZ = wz + 0.5 - centerZ;

                    if (isPointInsideRegularTetrahedron(relX, relY, relZ, radius, yaw, pitch)) {
                        // 低確率（約12%）の正四面体のみ、中心コアにベントス結晶鉱石を生成
                        boolean hasOreCore = (Math.floorMod(h >>> 8, 100) < 12);
                        if (hasOreCore) {
                            double coreRadius = 0.85 + 0.65 * unitFloat(h, 48);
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

    private static boolean isPointInsideRegularTetrahedron(double x, double y, double z,
                                                           double r, double yaw, double pitch) {
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        double x1 = x * cosY - z * sinY;
        double z1 = x * sinY + z * cosY;

        double cosP = Math.cos(pitch), sinP = Math.sin(pitch);
        double y2 = y * cosP - z1 * sinP;
        double z2 = y * sinP + z1 * cosP;

        double inRadius = r / 3.0;
        final double invSqrt3 = 0.57735026919;

        double d1 = ( x1 + y2 + z2) * invSqrt3;
        double d2 = ( x1 - y2 - z2) * invSqrt3;
        double d3 = (-x1 + y2 - z2) * invSqrt3;
        double d4 = (-x1 - y2 + z2) * invSqrt3;

        return d1 <= inRadius && d2 <= inRadius && d3 <= inRadius && d4 <= inRadius;
    }

    /**
     * バイオプラント生成（侵食率アップ版：周囲半径 3〜4 マス・高密度張り付き）
     */
    public static void placeBioPlant(WorldGenLevel level, BlockPos corePos, BlockState fillFluid, RandomSource random) {
        level.setBlock(corePos, ModBlocks.ABYSS_LAMP.get().defaultBlockState(), 2);
        if (random.nextFloat() < 0.65F) {
            BlockPos second = corePos.relative(Direction.getRandom(random));
            if (level.getBlockState(second).isSolidRender(level, second)) {
                level.setBlock(second, ModBlocks.ABYSS_LAMP.get().defaultBlockState(), 2);
            }
        }

        // 周囲半径 3〜4 マスの固体面にアビスシーウィードを高確率（78%）で侵食配置
        boolean isWater = !fillFluid.getFluidState().isEmpty();
        int spread = 3 + random.nextInt(2);
        for (int dx = -spread; dx <= spread; dx++) {
            for (int dy = -spread; dy <= spread; dy++) {
                for (int dz = -spread; dz <= spread; dz++) {
                    if (dx * dx + dy * dy + dz * dz > spread * spread + 1) continue;
                    if (random.nextFloat() > 0.78F) continue;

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