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

    public static final ResourceKey<Level> STARFALL =
            ResourceKey.create(Registries.DIMENSION, STARFALL_ID);

    public static final ResourceKey<DimensionType> STARFALL_TYPE =
            ResourceKey.create(Registries.DIMENSION_TYPE, STARFALL_ID);

    public static final int MIN_Y = -256;
    public static final int MAX_Y = 255;
    public static final int HEIGHT = 512;
    public static final int DEFAULT_SPAWN_Y = 0;

    private StarfallDimensions() {
    }

    public static boolean isStarfall(Level level) {
        return level != null && STARFALL.equals(level.dimension());
    }

    public static boolean isStarfallDimension(ResourceKey<Level> key) {
        return STARFALL.equals(key);
    }
}