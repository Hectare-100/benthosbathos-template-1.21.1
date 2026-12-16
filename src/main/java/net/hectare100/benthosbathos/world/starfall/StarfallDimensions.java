package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

public final class StarfallDimensions {

    public static final ResourceLocation STARFALL_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall");
    public static final ResourceLocation STARFALL_UPPER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall_upper");
    public static final ResourceLocation STARFALL_LOWER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "starfall_lower");

    /** 中枢星域 (+2層 ～ -2層 / 0層基準) */
    public static final ResourceKey<Level> STARFALL =
            ResourceKey.create(Registries.DIMENSION, STARFALL_ID);

    /** 上部星域 (上端終端 + +6層 ～ +3層) */
    public static final ResourceKey<Level> STARFALL_UPPER =
            ResourceKey.create(Registries.DIMENSION, STARFALL_UPPER_ID);

    /** 深淵星域 (-3層 ～ -6層 + 下端終端) */
    public static final ResourceKey<Level> STARFALL_LOWER =
            ResourceKey.create(Registries.DIMENSION, STARFALL_LOWER_ID);

    /** 3ディメンション共通の次元タイプ */
    public static final ResourceKey<DimensionType> STARFALL_TYPE =
            ResourceKey.create(Registries.DIMENSION_TYPE, STARFALL_ID);

    /** ポータルで最初に到達する0層の基準Y座標 */
    public static final int DEFAULT_SPAWN_Y = 0;

    private StarfallDimensions() {
    }

    /** 星卸しの3ディメンションのいずれかであれば true */
    public static boolean isStarfall(Level level) {
        return level != null && isStarfallDimension(level.dimension());
    }

    public static boolean isStarfallDimension(ResourceKey<Level> dimensionKey) {
        return STARFALL.equals(dimensionKey)
                || STARFALL_UPPER.equals(dimensionKey)
                || STARFALL_LOWER.equals(dimensionKey);
    }
}