package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

public final class StarfallDimensions {
    public static final ResourceKey<Level> STARFALL_0 = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall_0")
    );
    public static final ResourceKey<Level> STARFALL_P1 = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall_p1")
    );

    // 0層 (Y=288..320) と +1層 (Y=-64..-32) の座標オフセット差 (288 - (-64) = 352)
    public static final double OFFSET_0_TO_P1 = 352.0;

    // 転移トリガー高度（ヒステリシス16ブロック確保）
    public static final double TRIGGER_0_TO_P1_Y = 312.0; // +1層の Y=-40.0 に着地
    public static final double TRIGGER_P1_TO_0_Y = -56.0; // 0層の Y=296.0 に着地

    public record TransitionTarget(ResourceKey<Level> targetDim, double targetY, boolean isAscending) {}

    /**
     * 指定したディメンションが星卸し（Starfall）のいずれかの層であるかを判定する
     */
    public static boolean isStarfallDimension(ResourceKey<Level> dim) {
        return dim.equals(STARFALL_0) || dim.equals(STARFALL_P1);
    }

    /**
     * 現在のディメンションとY座標から、隣接層へ転移すべきかを判定する
     */
    @Nullable
    public static TransitionTarget checkTransition(ResourceKey<Level> currentDim, double currentY) {
        if (currentDim.equals(STARFALL_0) && currentY >= TRIGGER_0_TO_P1_Y) {
            return new TransitionTarget(STARFALL_P1, currentY - OFFSET_0_TO_P1, true);
        }
        if (currentDim.equals(STARFALL_P1) && currentY <= TRIGGER_P1_TO_0_Y) {
            return new TransitionTarget(STARFALL_0, currentY + OFFSET_0_TO_P1, false);
        }
        return null;
    }

    /**
     * 各層のローカルY座標を「0層基準の連続Y座標」へ変換（地形ノイズ共有用）
     */
    public static int toGlobalY(ResourceKey<Level> dim, int localY) {
        if (dim.equals(STARFALL_P1)) {
            return localY + (int) OFFSET_0_TO_P1;
        }
        return localY;
    }
}