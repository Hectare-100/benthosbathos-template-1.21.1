package net.hectare100.benthosbathos.worldgen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.lang.reflect.Field;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public final class BlackSeaBiomeInjector {

    private BlackSeaBiomeInjector() {}

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (serverLevel.dimension() != Level.OVERWORLD) {
            return;
        }

        BlackSeaCircleHelper.syncWorldSeed(serverLevel.getSeed());

        Holder<Biome> blackSeaHolder = serverLevel.registryAccess()
                .registryOrThrow(Registries.BIOME)
                .getHolder(ModBiomes.BLACK_SEA)
                .orElse(null);

        if (blackSeaHolder == null) {
            BenthosBathos.LOGGER.error("[BenthosBathos] ModBiomes.BLACK_SEA is missing from biome registry!");
            return;
        }

        ChunkGenerator generator = serverLevel.getChunkSource().getGenerator();
        BiomeSource currentSource = generator.getBiomeSource();
        if (currentSource instanceof BlackSeaBiomeSource) {
            return;
        }

        BlackSeaBiomeSource wrappedSource = new BlackSeaBiomeSource(currentSource, blackSeaHolder);
        boolean replacedGen = replaceBiomeSourceField(generator, wrappedSource);

        ChunkGeneratorStructureState structureState = serverLevel.getChunkSource().getGeneratorState();
        boolean replacedState = replaceBiomeSourceField(structureState, wrappedSource);

        BenthosBathos.LOGGER.info(
                "[BenthosBathos] BlackSeaBiomeSource injected! generator={}, structureState={}",
                replacedGen, replacedState
        );
    }

    private static boolean replaceBiomeSourceField(Object target, BiomeSource replacement) {
        if (target == null) {
            return false;
        }
        boolean replaced = false;
        Class<?> clazz = target.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (BiomeSource.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        Object oldVal = field.get(target);
                        if (oldVal != null && !(oldVal instanceof BlackSeaBiomeSource)) {
                            field.set(target, replacement);
                            replaced = true;
                        }
                    } catch (Exception e) {
                        BenthosBathos.LOGGER.warn("[BenthosBathos] Failed to replace BiomeSource field {}: {}", field.getName(), e.getMessage());
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return replaced;
    }
}