package net.hectare100.benthosbathos.world;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.world.starfall.StarfallBiomeSource;
import net.hectare100.benthosbathos.world.starfall.StarfallChunkGenerator;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModChunkGenerators {

    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, BenthosBathos.MODID);

    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<StarfallChunkGenerator>> STARFALL =
            CHUNK_GENERATORS.register("starfall", () -> StarfallChunkGenerator.CODEC);

    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, BenthosBathos.MODID);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<StarfallBiomeSource>> STARFALL_BIOME_SOURCE =
            BIOME_SOURCES.register("starfall", () -> StarfallBiomeSource.CODEC);

    private ModChunkGenerators() {
    }

    public static void register(IEventBus eventBus) {
        CHUNK_GENERATORS.register(eventBus);
        BIOME_SOURCES.register(eventBus);
    }

}