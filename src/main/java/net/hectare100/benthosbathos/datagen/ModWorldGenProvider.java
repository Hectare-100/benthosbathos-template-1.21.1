package net.hectare100.benthosbathos.datagen;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.hectare100.benthosbathos.worldgen.ModFeatures;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class ModWorldGenProvider extends DatapackBuiltinEntriesProvider {

    public static final ResourceKey<ConfiguredFeature<?, ?>> BLACK_SEA_ABYSS_CONFIGURED =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "black_sea_abyss"));

    public static final ResourceKey<PlacedFeature> BLACK_SEA_ABYSS_PLACED =
            ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "black_sea_abyss"));

    public static final RegistrySetBuilder BUILDER = new RegistrySetBuilder()
            .add(Registries.CONFIGURED_FEATURE, ModWorldGenProvider::bootstrapConfiguredFeatures)
            .add(Registries.PLACED_FEATURE, ModWorldGenProvider::bootstrapPlacedFeatures)
            .add(Registries.BIOME, ModWorldGenProvider::bootstrapBiomes);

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

        // 1. 黒海固有の二層地形＆巨大水中空洞（RAW_GENERATION 段階で生成）
        generationBuilder.addFeature(GenerationStep.Decoration.RAW_GENERATION, placedFeatures.getOrThrow(BLACK_SEA_ABYSS_PLACED));

        // 2. バニラの地下鉱石・化石
        BiomeDefaultFeatures.addDefaultOres(generationBuilder);
        generationBuilder.addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, placedFeatures.getOrThrow(CavePlacements.FOSSIL_UPPER));
        generationBuilder.addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, placedFeatures.getOrThrow(CavePlacements.FOSSIL_LOWER));

        // 3. モブスポーン設定
        MobSpawnSettings.Builder spawnBuilder = new MobSpawnSettings.Builder();
        spawnBuilder.addSpawn(MobCategory.WATER_CREATURE, new MobSpawnSettings.SpawnerData(EntityType.SQUID, 4, 1, 3));
        spawnBuilder.addSpawn(MobCategory.UNDERGROUND_WATER_CREATURE, new MobSpawnSettings.SpawnerData(EntityType.GLOW_SQUID, 6, 2, 4));
        spawnBuilder.addSpawn(MobCategory.MONSTER, new MobSpawnSettings.SpawnerData(EntityType.DROWNED, 15, 1, 2));

        // 4. 空と地上霧はオーバーワールド標準、水の色と水中霧は深みのある水色寄りに調整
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
}