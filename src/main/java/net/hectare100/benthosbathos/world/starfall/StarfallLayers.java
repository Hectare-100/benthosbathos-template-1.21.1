package net.hectare100.benthosbathos.world.starfall;

import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * 星卸し（Starfall）3ゾーン・13層構造（軽量版）
 * 各ディメンション共通高さ: 320ブロック (Y = -160 ～ +159) / 1区画 = 64ブロック (4セクション)
 */
public final class StarfallLayers {

    public static final int MIN_Y = -160;
    public static final int MAX_Y = 159;
    public static final int TOTAL_HEIGHT = 320;

    /** 1層あたりの高さ（4チャンクセクション = 64ブロック） */
    public static final int LAYER_HEIGHT = 64;

    public static final int MIN_LAYER = -6;
    public static final int MAX_LAYER = 6;
    public static final int BOTTOM_TERMINAL_ID = -7;
    public static final int TOP_TERMINAL_ID = 7;

    /** 隣接層との境界が溶け合う遷移領域の片側幅（ブロック数） */
    public static final int TRANSITION_HALF_WIDTH = 12;

    private StarfallLayers() {
    }

    public static int getLayerIndex(ResourceKey<Level> dimension, int y) {
        int clampedY = Mth.clamp(y, MIN_Y, MAX_Y);
        int slot = Math.floorDiv(clampedY - MIN_Y, LAYER_HEIGHT);

        if (StarfallDimensions.STARFALL_UPPER.equals(dimension)) {
            return 3 + slot;
        }
        if (StarfallDimensions.STARFALL_LOWER.equals(dimension)) {
            return -7 + slot;
        }
        return -2 + slot;
    }

    public static int getLayerIndex(Level level, int y) {
        return getLayerIndex(level.dimension(), y);
    }

    public static ResourceKey<Level> getDimensionForLayer(int layerIndex) {
        if (layerIndex >= 3) {
            return StarfallDimensions.STARFALL_UPPER;
        }
        if (layerIndex <= -3) {
            return StarfallDimensions.STARFALL_LOWER;
        }
        return StarfallDimensions.STARFALL;
    }

    public static int getLayerMinY(int layerIndex) {
        int slot;
        if (layerIndex >= 3) {
            slot = Mth.clamp(layerIndex - 3, 0, 4);
        } else if (layerIndex <= -3) {
            slot = Mth.clamp(layerIndex + 7, 0, 4);
        } else {
            slot = Mth.clamp(layerIndex + 2, 0, 4);
        }
        return MIN_Y + (slot * LAYER_HEIGHT);
    }

    public static int getLayerMaxY(int layerIndex) {
        return getLayerMinY(layerIndex) + LAYER_HEIGHT - 1;
    }

    public static int getLayerCenterY(int layerIndex) {
        return getLayerMinY(layerIndex) + (LAYER_HEIGHT / 2);
    }

    public static boolean isBottomTerminal(ResourceKey<Level> dimension, int y) {
        return getLayerIndex(dimension, y) == BOTTOM_TERMINAL_ID;
    }

    public static boolean isTopTerminal(ResourceKey<Level> dimension, int y) {
        return getLayerIndex(dimension, y) == TOP_TERMINAL_ID;
    }

    public static double getBoundaryBlendFactor(ResourceKey<Level> dimension, int y) {
        int layer = getLayerIndex(dimension, y);
        int minY = getLayerMinY(layer);
        int maxY = getLayerMaxY(layer);
        int distToEdge = Math.min(y - minY, maxY - y);

        if (distToEdge >= TRANSITION_HALF_WIDTH) {
            return 0.0;
        }
        return 0.5 * (1.0 - (double) distToEdge / TRANSITION_HALF_WIDTH);
    }
}