package net.hectare100.benthosbathos.datagen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.util.ModTags;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.StructureTagsProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

public class ModStructureTagsProvider extends StructureTagsProvider {

    public ModStructureTagsProvider(PackOutput output,
                                    CompletableFuture<HolderLookup.Provider> lookupProvider,
                                    @Nullable ExistingFileHelper existingFileHelper) {
        super(output, lookupProvider, BenthosBathos.MODID, existingFileHelper);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {
        this.tag(ModTags.Structures.DARKNESS_SINKHOLE)
                .add(ModStructures.DARKNESS_SINKHOLE_KEY);

        this.tag(ModTags.Structures.ON_ABYSS_EXPLORER_MAPS)
                .add(ModStructures.DARKNESS_SINKHOLE_KEY);

        this.tag(ModTags.Structures.ABYSSAL_RUINS)
                .add(ModStructures.ABYSSAL_RUINS_KEY);
    }
}