package net.hectare100.benthosbathos.world;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.world.starfall.StarfallTestChunkGenerator;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModChunkGenerators {
    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, BenthosBathos.MODID);

    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<StarfallTestChunkGenerator>> STARFALL_TEST =
            CHUNK_GENERATORS.register("starfall_test", () -> StarfallTestChunkGenerator.CODEC);

    public static void register(IEventBus modEventBus) {
        CHUNK_GENERATORS.register(modEventBus);
    }
}