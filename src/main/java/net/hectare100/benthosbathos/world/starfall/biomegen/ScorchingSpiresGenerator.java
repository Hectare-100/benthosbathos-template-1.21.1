package net.hectare100.benthosbathos.world.starfall.biomegen;

import net.hectare100.benthosbathos.world.starfall.StarfallChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * 灼熱の尖壌（scorching_spires）の専用地形生成メカニズム。
 * - 地面はブラックストーン主体で、割れ目のようにマグマブロックが露出する
 * - 鋭利に空へ突き上げる玄武岩の柱（尖塔）をセル判定で生成する
 */
public class ScorchingSpiresGenerator implements StarfallBiomeGenerator {

    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState MAGMA_BLOCK = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState ABYSS_BLOCK = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState BASALT_VERTICAL = Blocks.BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState POLISHED_BASALT_VERTICAL = Blocks.POLISHED_BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);

    // 鋭利な玄武岩の尖塔パラメータ
    /** 1セルの広さ（ブロック単位） */
    private static final int SPIRE_CELL_SIZE = 20;
    /** セルごとの生成確率（0.55 = 高密度で尖塔が林立する） */
    private static final double SPIRE_CELL_CHANCE = 0.55;
    /** 尖塔の高さ範囲（地表からの相対ブロック数） */
    private static final int SPIRE_MIN_HEIGHT = 28;
    private static final int SPIRE_MAX_HEIGHT = 68;
    /** 尖塔の最大根本半径 */
    private static final double SPIRE_MAX_BASE_RADIUS = 4.2;

    @Override
    public boolean allowMegaPillar(int wx, int wz, double pillarMask) {
        // 独自の玄武岩尖塔で空を突き上げるため、共通メガピラーは無効化
        return false;
    }

    @Override
    public int getGroundTopY(int wx, int wz, double macro, double micro) {
        // やや荒々しい岩場（おおよそ Y = -13 ～ +17）
        return (int) Math.round(2.0 + macro * 10.0 + micro * 5.0);
    }

    @Override
    public BlockState getOpenSkyBlock(
            int wx, int y, int wz,
            boolean previousWasAir,
            double macro, double micro,
            SimplexNoise caveNoise,
            BlockState air
    ) {
        return air;
    }

    @Override
    public BlockState getGroundBlock(
            int wx, int y, int wz,
            int groundTopY,
            boolean isSinkhole,
            boolean previousWasAir,
            double macro, double micro,
            BlockState air
    ) {
        if (y > groundTopY) {
            return air;
        }

        // 最表層〜直下1ブロックにマグマブロックが脈状に露出
        if (y >= groundTopY - 1) {
            double crack = Math.abs(micro);
            if (y == groundTopY && (crack < 0.16 || (macro < -0.35 && micro > 0.25))) {
                return MAGMA_BLOCK;
            }
            if (y == groundTopY - 1 && crack < 0.10) {
                return MAGMA_BLOCK;
            }
        }
        return BLACKSTONE;
    }

    @Override
    public BlockState getUndergroundBlock(
            int wx, int y, int wz,
            boolean isSinkhole,
            double macro, double micro,
            SimplexNoise caveNoise,
            SimplexNoise detailNoise,
            BlockState air
    ) {
        // 空洞なしの一括埋め（最下部のみ黒曜石）
        return (y < -48) ? ABYSS_BLOCK : BLACKSTONE;
    }

    @Override
    public void decorateColumn(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            boolean isSinkhole,
            double micro,
            SimplexNoise detailNoise
    ) {
        if (groundTopY >= StarfallChunkGenerator.OPEN_SKY_MIN_Y - 1) {
            return;
        }

        int spireHeight = getSpireHeightAt(wx, wz);
        if (spireHeight <= 0) {
            return;
        }

        // 地表から鋭利な玄武岩の尖塔を垂直に伸ばす（天井の手前で止める）
        int maxAllowedY = Math.min(StarfallChunkGenerator.CEILING_MIN_Y - 4, groundTopY + spireHeight);
        for (int y = groundTopY; y <= maxAllowedY; y++) {
            BlockState state;
            if (y <= groundTopY + 1) {
                // 根元はブラックストーンを混ぜて地面と馴染ませる
                state = (posHash(wx + y, wz - y) & 1) == 0 ? BLACKSTONE : BASALT_VERTICAL;
            } else if (y >= maxAllowedY - 4) {
                // 先端付近は磨かれた玄武岩を混ぜて鋭い質感に
                state = (y == maxAllowedY) ? POLISHED_BASALT_VERTICAL : BASALT_VERTICAL;
            } else {
                state = BASALT_VERTICAL;
            }

            worldPos.set(wx, y, wz);
            chunk.setBlockState(worldPos, state, false);
            oceanFloor.update(lx, y, lz, state);
            worldSurface.update(lx, y, lz, state);
        }
    }

    /**
     * 座標 (wx, wz) に生える玄武岩の尖塔の高さ（地表からの相対値）を返す。
     * 尖塔の範囲外なら 0。
     */
    private static int getSpireHeightAt(int wx, int wz) {
        int baseCellX = Math.floorDiv(wx, SPIRE_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, SPIRE_CELL_SIZE);
        int bestHeight = 0;

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int cellHash = posHash(cx * 41 + 13, cz * 67 + 23);
                double chanceRoll = (cellHash & 0xFFFF) / 65536.0;
                if (chanceRoll >= SPIRE_CELL_CHANCE) {
                    continue;
                }

                int margin = 3;
                int span = SPIRE_CELL_SIZE - margin * 2;
                int coreX = cx * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 8, span);
                int coreZ = cz * SPIRE_CELL_SIZE + margin + Math.floorMod(cellHash >> 16, span);

                double heightRoll = ((cellHash >>> 12) & 0xFFFF) / 65536.0;
                int totalHeight = SPIRE_MIN_HEIGHT + (int) (heightRoll * (SPIRE_MAX_HEIGHT - SPIRE_MIN_HEIGHT));
                double baseRadius = 2.6 + heightRoll * (SPIRE_MAX_BASE_RADIUS - 2.6);

                double dist = Math.hypot(wx - coreX, wz - coreZ);
                if (dist > baseRadius) {
                    continue;
                }

                // 中心に近いほど急角度で高くなる指数カーブ（鋭利な針状シルエット）
                double t = 1.0 - (dist / baseRadius);
                int h = (int) Math.ceil(Math.pow(t, 1.85) * totalHeight);
                if (h > bestHeight) {
                    bestHeight = h;
                }
            }
        }
        return bestHeight;
    }

    @Override
    public String getDebugName() {
        return "Scorching Spires";
    }

    private static int posHash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        return h ^ (h >> 16);
    }
}