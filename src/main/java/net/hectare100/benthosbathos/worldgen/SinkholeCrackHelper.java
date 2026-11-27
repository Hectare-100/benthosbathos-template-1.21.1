package net.hectare100.benthosbathos.worldgen;

import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class SinkholeCrackHelper {

    // シンクホール中心からの最大到達距離
    private static final double MAX_CRACK_REACH = 172.0;

    // 減衰率設定（値が小さいほど1区間ごとに急速に細くなる）
    private static final double MAIN_WIDTH_RETENTION = 0.62;
    private static final double BRANCH_WIDTH_RETENTION = 0.52;

    // シンクホール最内縁の幅（BlackSeaAbyssFeature の rimDist < 3.5 と一致）
    private static final double INNER_RIM_BAND_WIDTH = 3.5;

    // 根元がホールの輪郭へ滑らかに扇状拡幅（フレア）する範囲と最大拡幅量
    private static final double RIM_FLARE_SPAN = 18.0;
    private static final double RIM_FLARE_MAX_EXTRA_WIDTH = 7.5;

    public record CrackSegment(
            double x1, double z1,
            double x2, double z2,
            double startHalfWidth,
            double endHalfWidth
    ) {}

    public record CrackResult(
            boolean isCrack,
            boolean isCore,
            int depthOffset,
            BlockState blockState
    ) {
        public static final CrackResult NONE = new CrackResult(false, false, 0, null);
    }

    private static final Map<Long, List<CrackSegment>> CRACK_CACHE = new ConcurrentHashMap<>();

    private SinkholeCrackHelper() {}

    /**
     * 指定ワールド座標 (wx, wz) がシンクホール中心からの直線ひび割れ上にあるか判定します。
     */
    public static CrackResult evaluateCrack(@Nullable BlackSeaCircleHelper.SinkholeOrigin origin, int wx, int wz) {
        if (origin == null) {
            return CrackResult.NONE;
        }

        double px = wx + 0.5;
        double pz = wz + 0.5;
        double dx = px - origin.centerX();
        double dz = pz - origin.centerZ();
        double distFromCenter = Math.hypot(dx, dz);

        if (distFromCenter > MAX_CRACK_REACH) {
            return CrackResult.NONE;
        }

        // その方位におけるシンクホール開口輪郭の正確な半径を取得
        double angle = Math.atan2(dz, dx);
        double localRimRadius = computeMouthRadiusAtAngle(origin, angle);
        double distFromRim = distFromCenter - localRimRadius;

        // 竪穴の完全内部はスキップ（最内縁バンド内から外向きに連続させる）
        if (distFromRim < -1.0) {
            return CrackResult.NONE;
        }

        List<CrackSegment> segments = CRACK_CACHE.computeIfAbsent(
                origin.seed(),
                s -> buildCrackNetwork(origin)
        );

        // 最内縁バンド（distFromRim <= 3.5）に近づくほど 0.0 -> 1.0 へ立ち上がるフレア係数
        double flareT = 1.0 - Mth.clamp(
                (distFromRim - INNER_RIM_BAND_WIDTH) / (RIM_FLARE_SPAN - INNER_RIM_BAND_WIDTH),
                0.0, 1.0
        );
        double flareCurve = flareT * flareT * (3.0 - 2.0 * flareT);
        double extraFlareWidth = flareCurve * RIM_FLARE_MAX_EXTRA_WIDTH;

        double minNormalizedDist = Double.MAX_VALUE;
        double matchedHalfWidth = 0.0;

        for (CrackSegment seg : segments) {
            double pad = Math.max(seg.startHalfWidth(), seg.endHalfWidth()) + extraFlareWidth + 1.0;
            if (px < Math.min(seg.x1(), seg.x2()) - pad || px > Math.max(seg.x1(), seg.x2()) + pad ||
                    pz < Math.min(seg.z1(), seg.z2()) - pad || pz > Math.max(seg.z1(), seg.z2()) + pad) {
                continue;
            }

            double vx = seg.x2() - seg.x1();
            double vz = seg.z2() - seg.z1();
            double lenSq = vx * vx + vz * vz;
            if (lenSq < 1e-6) {
                continue;
            }

            double t = Mth.clamp(((px - seg.x1()) * vx + (pz - seg.z1()) * vz) / lenSq, 0.0, 1.0);
            double projX = seg.x1() + t * vx;
            double projZ = seg.z1() + t * vz;
            double dist = Math.hypot(px - projX, pz - projZ);

            double halfWidth = Mth.lerp(t, seg.startHalfWidth(), seg.endHalfWidth()) + extraFlareWidth;
            if (halfWidth <= 0.2) {
                continue;
            }

            double norm = dist / halfWidth;
            if (norm < minNormalizedDist) {
                minNormalizedDist = norm;
                matchedHalfWidth = halfWidth;
            }
        }

        if (minNormalizedDist > 1.0) {
            return CrackResult.NONE;
        }

        // 最内縁バンド（distFromRim <= 3.5）に達する地点では芯の割合を 1.0（100%）にし、
        // 外側の通常黒曜石が穴の縁の「泣く黒曜石＋煮える黒曜石」を分断しないようにする
        double coreRatioThreshold = Mth.lerp(flareCurve, 0.38, 1.0);
        boolean isCore = (minNormalizedDist <= coreRatioThreshold)
                && (matchedHalfWidth >= 0.95 || flareCurve > 0.25);

        if (isCore) {
            double roll = hash2D(wx, wz, origin.seed() ^ 0x5A17C3L);
            BlockState coreBlock = (roll < 0.45)
                    ? ModBlocks.SEETHING_OBSIDIAN.get().defaultBlockState()
                    : Blocks.CRYING_OBSIDIAN.defaultBlockState();
            int depthOffset = (distFromRim <= INNER_RIM_BAND_WIDTH + 1.0) ? 0 : -1;
            return new CrackResult(true, true, depthOffset, coreBlock);
        } else {
            return new CrackResult(true, false, 0, Blocks.OBSIDIAN.defaultBlockState());
        }
    }

    /**
     * BlackSeaAbyssFeature の evaluateSinkholeFunnel と同一の開口輪郭半径を計算します。
     */
    private static double computeMouthRadiusAtAngle(BlackSeaCircleHelper.SinkholeOrigin origin, double angle) {
        double phase = (origin.seed() & 0xFFFFL) * 0.001;
        double w1 = Math.sin(angle * 7.0 + phase);
        double w2 = Math.cos(angle * 11.0 - phase * 1.4);
        double spikeRay = Math.pow(Math.max(0.0, (w1 * 0.6 + w2 * 0.4)), 1.8);
        double spikeOffset = -1.5 + spikeRay * 16.0;
        return origin.sinkholeRadius() + spikeOffset;
    }

    /**
     * シンクホール開口縁から放射状に伸びる「直線の連続（折れ線）」ネットワークを構築します。
     */
    private static List<CrackSegment> buildCrackNetwork(BlackSeaCircleHelper.SinkholeOrigin origin) {
        List<CrackSegment> list = new ArrayList<>();
        long seed = origin.seed();

        // 主亀裂の本数（11〜14本）
        int rayCount = 11 + (int) Math.floor(hash2D(1, 2, seed) * 4.0);

        for (int i = 0; i < rayCount; i++) {
            double baseAngle = (Math.PI * 2.0 * i) / rayCount
                    + (hash2D(i, 11, seed) - 0.5) * 0.38;

            // 発射方位におけるホールの実際の輪郭位置を基準に、縁の内側から開始
            double exactRimR = computeMouthRadiusAtAngle(origin, baseAngle);
            double startR = Math.max(4.0, exactRimR - 2.0);

            double curX = origin.centerX() + Math.cos(baseAngle) * startR;
            double curZ = origin.centerZ() + Math.sin(baseAngle) * startR;
            double curAngle = baseAngle;
            double curWidth = 3.2 + hash2D(i, 23, seed) * 0.8;

            int stepCount = 6;
            for (int step = 0; step < stepCount; step++) {
                double segLen = (step == 0)
                        ? (22.0 + hash2D(i, 37, seed) * 10.0)
                        : (20.0 + hash2D(i * 17 + step, 37, seed) * 16.0);
                double nextX = curX + Math.cos(curAngle) * segLen;
                double nextZ = curZ + Math.sin(curAngle) * segLen;

                if (Math.hypot(nextX - origin.centerX(), nextZ - origin.centerZ()) > MAX_CRACK_REACH) {
                    break;
                }

                double nextWidth = Math.max(0.45, curWidth * MAIN_WIDTH_RETENTION);
                list.add(new CrackSegment(curX, curZ, nextX, nextZ, curWidth, nextWidth));

                // 分岐率2倍：1〜3節目から左右両側（2方向）へ鋭い角度で枝分かれ亀裂を派生
                if (step >= 1 && step <= 3 && nextWidth >= 0.45) {
                    // 1本目の枝（右側・左側いずれか）
                    double primarySign = (hash2D(i, step * 53, seed) >= 0.5) ? 1.0 : -1.0;
                    double angle1 = curAngle + primarySign * (0.55 + hash2D(step, i * 31, seed) * 0.45);
                    addBranchChain(list, nextX, nextZ, angle1, nextWidth * 0.85, origin, seed ^ (i * 997L + step), true);

                    // 2本目の枝（反対側へ非対称角度で派生）
                    double angle2 = curAngle - primarySign * (0.52 + hash2D(step * 7, i * 59, seed) * 0.48);
                    addBranchChain(list, nextX, nextZ, angle2, nextWidth * 0.78, origin, seed ^ (i * 1301L + step * 17L), false);
                }

                // 次の直線区間へ大きく鋭く折れ曲がる（±24°〜50°）
                double turn = (hash2D(step * 19, i * 41, seed) - 0.5) * 1.75;
                if (Math.abs(turn) < 0.42) {
                    turn = Math.copySign(0.45, turn == 0.0 ? 1.0 : turn);
                }
                curAngle += turn;
                curX = nextX;
                curZ = nextZ;
                curWidth = nextWidth;
            }
        }

        return list;
    }

    private static void addBranchChain(
            List<CrackSegment> list,
            double startX, double startZ,
            double startAngle,
            double startWidth,
            BlackSeaCircleHelper.SinkholeOrigin origin,
            long branchSeed,
            boolean allowSubBranch
    ) {
        double curX = startX;
        double curZ = startZ;
        double curAngle = startAngle;
        double curWidth = startWidth;

        for (int b = 0; b < 3; b++) {
            double len = 13.0 + hash2D(b, 71, branchSeed) * 11.0;
            double nextX = curX + Math.cos(curAngle) * len;
            double nextZ = curZ + Math.sin(curAngle) * len;

            if (Math.hypot(nextX - origin.centerX(), nextZ - origin.centerZ()) > MAX_CRACK_REACH) {
                break;
            }

            double nextWidth = Math.max(0.40, curWidth * BRANCH_WIDTH_RETENTION);
            list.add(new CrackSegment(curX, curZ, nextX, nextZ, curWidth, nextWidth));

            // 太い枝の1節目からは確率で孫枝（二次分岐）も派生
            if (allowSubBranch && b == 0 && nextWidth >= 0.55 && hash2D(b, 97, branchSeed) > 0.45) {
                double subSign = (hash2D(b, 103, branchSeed) >= 0.5) ? 1.0 : -1.0;
                double subAngle = curAngle + subSign * (0.55 + hash2D(b, 109, branchSeed) * 0.40);
                addBranchChain(list, nextX, nextZ, subAngle, nextWidth * 0.80, origin, branchSeed ^ 0x3F91L, false);
            }

            double branchTurn = (hash2D(b, 89, branchSeed) - 0.5) * 1.45;
            if (Math.abs(branchTurn) < 0.35) {
                branchTurn = Math.copySign(0.38, branchTurn == 0.0 ? 1.0 : branchTurn);
            }
            curAngle += branchTurn;
            curX = nextX;
            curZ = nextZ;
            curWidth = nextWidth;
        }
    }

    private static double hash2D(int x, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / (double) 0x100000000L;
    }
}