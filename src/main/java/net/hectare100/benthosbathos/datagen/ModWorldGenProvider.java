package net.hectare100.benthosbathos.datagen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.hectare100.benthosbathos.worldgen.ModFeatures;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholeStructure;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.worldgen.BiomeDefaultFeatures;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.data.worldgen.placement.CavePlacements;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.Musics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.AmbientMoodSettings;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class ModWorldGenProvider extends DatapackBuiltinEntriesProvider {

    public static final ResourceKey<ConfiguredFeature<?, ?>> BLACK_SEA_ABYSS_CONFIGURED =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "black_sea_abyss"));

    public static final ResourceKey<PlacedFeature> BLACK_SEA_ABYSS_PLACED =
            ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "black_sea_abyss"));

    public static final ResourceKey<StructureSet> DARKNESS_SINKHOLES_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "darkness_sinkholes"));

    public static final RegistrySetBuilder BUILDER = new RegistrySetBuilder()
            .add(Registries.CONFIGURED_FEATURE, ModWorldGenProvider::bootstrapConfiguredFeatures)
            .add(Registries.PLACED_FEATURE, ModWorldGenProvider::bootstrapPlacedFeatures)
            .add(Registries.BIOME, ModWorldGenProvider::bootstrapBiomes)
            .add(Registries.STRUCTURE, ModWorldGenProvider::bootstrapStructures)
            .add(Registries.STRUCTURE_SET, ModWorldGenProvider::bootstrapStructureSets);

    public ModWorldGenProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries, BUILDER, Set.of(BenthosBathos.MODID));
    }

    private static void bootstrapConfiguredFeatures(BootstrapContext<ConfiguredFeature<?, ?>> context) {
        context.register(
                BLACK_SEA_ABYSS_CONFIGURED,
                new ConfiguredFeature<>(ModFeatures.BLACK_SEA_ABYSS.get(), NoneFeatureConfiguration.INSTANCE)
        );
    }

    private static void bootstrapPlacedFeatures(BootstrapContext<PlacedFeature> context) {
        HolderGetter<ConfiguredFeature<?, ?>> configuredFeatures = context.lookup(Registries.CONFIGURED_FEATURE);
        context.register(
                BLACK_SEA_ABYSS_PLACED,
                new PlacedFeature(configuredFeatures.getOrThrow(BLACK_SEA_ABYSS_CONFIGURED), List.of())
        );
    }

    private static void bootstrapBiomes(BootstrapContext<Biome> context) {
        HolderGetter<PlacedFeature> placedFeatures = context.lookup(Registries.PLACED_FEATURE);
        HolderGetter<ConfiguredWorldCarver<?>> carvers = context.lookup(Registries.CONFIGURED_CARVER);

        BiomeGenerationSettings.Builder generationBuilder = new BiomeGenerationSettings.Builder(placedFeatures, carvers);

        generationBuilder.addFeature(GenerationStep.Decoration.RAW_GENERATION, placedFeatures.getOrThrow(BLACK_SEA_ABYSS_PLACED));

        BiomeDefaultFeatures.addDefaultOres(generationBuilder);
        generationBuilder.addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, placedFeatures.getOrThrow(CavePlacements.FOSSIL_UPPER));
        generationBuilder.addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, placedFeatures.getOrThrow(CavePlacements.FOSSIL_LOWER));

        MobSpawnSettings.Builder spawnBuilder = new MobSpawnSettings.Builder();
        spawnBuilder.addSpawn(MobCategory.WATER_CREATURE, new MobSpawnSettings.SpawnerData(EntityType.SQUID, 4, 1, 3));
        spawnBuilder.addSpawn(MobCategory.UNDERGROUND_WATER_CREATURE, new MobSpawnSettings.SpawnerData(EntityType.GLOW_SQUID, 6, 2, 4));
        spawnBuilder.addSpawn(MobCategory.MONSTER, new MobSpawnSettings.SpawnerData(EntityType.DROWNED, 15, 1, 2));

        BiomeSpecialEffects effects = new BiomeSpecialEffects.Builder()
                .waterColor(0x1A5B8A)
                .waterFogColor(0x0E3554)
                .fogColor(0xC0D8FF)
                .skyColor(0x78A7FF)
                .ambientMoodSound(AmbientMoodSettings.LEGACY_CAVE_SETTINGS)
                .backgroundMusic(Musics.createGameMusic(SoundEvents.MUSIC_UNDER_WATER))
                .build();

        Biome blackSeaBiome = new Biome.BiomeBuilder()
                .hasPrecipitation(true)
                .temperature(0.25F)
                .downfall(0.85F)
                .specialEffects(effects)
                .mobSpawnSettings(spawnBuilder.build())
                .generationSettings(generationBuilder.build())
                .build();

        context.register(ModBiomes.BLACK_SEA, blackSeaBiome);
    }

    private static void bootstrapStructures(BootstrapContext<Structure> context) {
        HolderGetter<Biome> biomes = context.lookup(Registries.BIOME);

        Structure.StructureSettings settings = new Structure.StructureSettings(
                HolderSet.direct(biomes.getOrThrow(ModBiomes.BLACK_SEA)),
                Map.of(),
                GenerationStep.Decoration.SURFACE_STRUCTURES,
                TerrainAdjustment.NONE
        );

        context.register(
                ModStructures.DARKNESS_SINKHOLE_KEY,
                new DarknessSinkholeStructure(settings)
        );
    }

    private static void bootstrapStructureSets(BootstrapContext<StructureSet> context) {
        HolderGetter<Structure> structures = context.lookup(Registries.STRUCTURE);

        context.register(
                DARKNESS_SINKHOLES_SET,
                new StructureSet(
                        structures.getOrThrow(ModStructures.DARKNESS_SINKHOLE_KEY),
                        new RandomSpreadStructurePlacement(1, 0, RandomSpreadType.LINEAR, 14357617)
                )
        );
    }
}