package net.hectare100.benthosbathos.world.starfall.biomegen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Starfall ディメンションのバイオーム別地形生成メカニズム共通インターフェース。
 * 天井層は別ルートで形成されるため、ここでは地上層〜吹き抜け帯〜地下層の挙動を定義します。
 */
public interface StarfallBiomeGenerator {

    /**
     * このバイオームで「地上⇄天井を貫く巨柱（メガピラー）」の生成を許可するか。
     */
    boolean allowMegaPillar(int wx, int wz, double pillarMask);

    /**
     * このバイオームの地表基準高度（Y）を計算する。
     */
    int getGroundTopY(int wx, int wz, double macro, double micro);

    /**
     * 吹き抜け帯（OPEN_SKY_MIN_Y ～ CEILING_MIN_Y - 1）のブロックを返す。
     * 浮き島を出さないバイオームではそのまま air を返す。
     */
    BlockState getOpenSkyBlock(
            int wx, int y, int wz,
            boolean previousWasAir,
            double macro, double micro,
            SimplexNoise caveNoise,
            BlockState air
    );

    /**
     * 地上層（GROUND_MIN_Y ～ OPEN_SKY_MIN_Y - 1）のブロックを返す。
     */
    BlockState getGroundBlock(
            int wx, int y, int wz,
            int groundTopY,
            boolean isSinkhole,
            boolean previousWasAir,
            double macro, double micro,
            BlockState air
    );

    /**
     * 地下層（MIN_Y ～ GROUND_MIN_Y - 1）のブロックを返す。
     */
    BlockState getUndergroundBlock(
            int wx, int y, int wz,
            boolean isSinkhole,
            double macro, double micro,
            SimplexNoise caveNoise,
            SimplexNoise detailNoise,
            BlockState air
    );

    /**
     * 列（wx, wz）のブロック配置後に呼ばれる地表・結晶などの装飾処理。
     */
    void decorateColumn(
            ChunkAccess chunk,
            BlockPos.MutableBlockPos worldPos,
            Heightmap oceanFloor,
            Heightmap worldSurface,
            int lx, int lz, int wx, int wz,
            int groundTopY,
            boolean isSinkhole,
            double micro,
            SimplexNoise detailNoise
    );

    /**
     * デバッグ画面（F3）に表示するバイオーム生成名。
     */
    String getDebugName();
}