package net.hectare100.benthosbathos.util;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

public class ModTags {

    public static class Structures {
        public static final TagKey<Structure> DARKNESS_SINKHOLE = create("darkness_sinkhole");
        public static final TagKey<Structure> ON_ABYSS_EXPLORER_MAPS = create("on_abyss_explorer_maps");
        public static final TagKey<Structure> ABYSSAL_RUINS = create("abyssal_ruins"); // 追加

        private static TagKey<Structure> create(String name) {
            return TagKey.create(
                    Registries.STRUCTURE,
                    ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, name)
            );
        }
    }

}