package net.hectare100.benthosbathos.datagen;

import com.mojang.datafixers.util.Pair;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.hectare100.benthosbathos.worldgen.ModFeatures;
import net.hectare100.benthosbathos.worldgen.structure.AbyssalRuinsStructure;
import net.hectare100.benthosbathos.worldgen.structure.BenthosGeodeStructure;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholeStructure;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.worldgen.BiomeDefaultFeatures;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.data.worldgen.Pools;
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
import net.minecraft.world.level.block.Blocks;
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
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule;
import net.minecraft.world.level.levelgen.structure.templatesystem.RandomBlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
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

    public static final ResourceKey<StructureProcessorList> ABYSSAL_RUINS_PROCESSOR_LIST =
            ResourceKey.create(Registries.PROCESSOR_LIST, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_ruins_processors"));

    public static final ResourceKey<StructureTemplatePool> ABYSSAL_RUINS_START_POOL =
            ResourceKey.create(Registries.TEMPLATE_POOL, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_ruins/start_pool"));

    public static final ResourceKey<StructureSet> DARKNESS_SINKHOLES_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "darkness_sinkholes"));

    public static final ResourceKey<StructureSet> BENTHOS_GEODES_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "benthos_geodes"));

    public static final ResourceKey<StructureSet> ABYSSAL_RUINS_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_ruins"));

    public static final RegistrySetBuilder BUILDER = new RegistrySetBuilder()
            .add(Registries.CONFIGURED_FEATURE, ModWorldGenProvider::bootstrapConfiguredFeatures)
            .add(Registries.PLACED_FEATURE, ModWorldGenProvider::bootstrapPlacedFeatures)
            .add(Registries.PROCESSOR_LIST, ModWorldGenProvider::bootstrapProcessorLists)
            .add(Registries.TEMPLATE_POOL, ModWorldGenProvider::bootstrapTemplatePools)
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

    private static void bootstrapProcessorLists(BootstrapContext<StructureProcessorList> context) {
        RuleProcessor deepslateRule = new RuleProcessor(List.of(
                // テンプレート内の空気を水に置換
                new ProcessorRule(new BlockMatchTest(Blocks.AIR), AlwaysTrueTest.INSTANCE, Blocks.WATER.defaultBlockState()),

                // 石レンガ系 → 深層岩レンガ・ひび割れ深層岩レンガ・深層岩
                new ProcessorRule(new BlockMatchTest(Blocks.STONE_BRICKS), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_BRICKS.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.CRACKED_STONE_BRICKS), AlwaysTrueTest.INSTANCE, Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState()),
                new ProcessorRule(new RandomBlockMatchTest(Blocks.MOSSY_STONE_BRICKS, 0.65F), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.MOSSY_STONE_BRICKS), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_TILES.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.CHISELED_STONE_BRICKS), AlwaysTrueTest.INSTANCE, Blocks.CHISELED_DEEPSLATE.defaultBlockState()),

                // 階段・ハーフブロック・塀 → 深層岩系
                new ProcessorRule(new BlockMatchTest(Blocks.STONE_BRICK_STAIRS), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.MOSSY_STONE_BRICK_STAIRS), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.COBBLESTONE_STAIRS), AlwaysTrueTest.INSTANCE, Blocks.COBBLED_DEEPSLATE_STAIRS.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.STONE_BRICK_SLAB), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.MOSSY_STONE_BRICK_SLAB), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.COBBLESTONE_SLAB), AlwaysTrueTest.INSTANCE, Blocks.COBBLED_DEEPSLATE_SLAB.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.STONE_BRICK_WALL), AlwaysTrueTest.INSTANCE, Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.COBBLESTONE_WALL), AlwaysTrueTest.INSTANCE, Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState()),

                // 丸石・安山岩・砂利・砂系 → 深層岩丸石・泥
                new ProcessorRule(new BlockMatchTest(Blocks.COBBLESTONE), AlwaysTrueTest.INSTANCE, Blocks.COBBLED_DEEPSLATE.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.MOSSY_COBBLESTONE), AlwaysTrueTest.INSTANCE, Blocks.COBBLED_DEEPSLATE.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.POLISHED_ANDESITE), AlwaysTrueTest.INSTANCE, Blocks.POLISHED_DEEPSLATE.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.GRAVEL), AlwaysTrueTest.INSTANCE, Blocks.MUD.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.SUSPICIOUS_GRAVEL), AlwaysTrueTest.INSTANCE, Blocks.MUD.defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.SAND), AlwaysTrueTest.INSTANCE, Blocks.MUD.defaultBlockState()),

                // 光源・熱源系 → アビスランプ・絶えたマグマブロック
                new ProcessorRule(new BlockMatchTest(Blocks.SEA_LANTERN), AlwaysTrueTest.INSTANCE, ModBlocks.ABYSS_LAMP.get().defaultBlockState()),
                new ProcessorRule(new BlockMatchTest(Blocks.MAGMA_BLOCK), AlwaysTrueTest.INSTANCE, ModBlocks.EXTINCT_MAGMA_BLOCK.get().defaultBlockState())
        ));

        context.register(
                ABYSSAL_RUINS_PROCESSOR_LIST,
                new StructureProcessorList(List.of(
                        deepslateRule,
                        new BlockRotProcessor(0.88F),
                        BlockIgnoreProcessor.STRUCTURE_AND_AIR
                ))
        );
    }

    private static void bootstrapTemplatePools(BootstrapContext<StructureTemplatePool> context) {
        HolderGetter<StructureTemplatePool> pools = context.lookup(Registries.TEMPLATE_POOL);
        HolderGetter<StructureProcessorList> processors = context.lookup(Registries.PROCESSOR_LIST);

        Holder<StructureTemplatePool> emptyPool = pools.getOrThrow(Pools.EMPTY);
        Holder<StructureProcessorList> ruinProcessor = processors.getOrThrow(ABYSSAL_RUINS_PROCESSOR_LIST);

        context.register(
                ABYSSAL_RUINS_START_POOL,
                new StructureTemplatePool(
                        emptyPool,
                        List.of(
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/mossy_1", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/mossy_2", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/mossy_3", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/mossy_4", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/cracked_1", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/cracked_2", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/cracked_3", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/brick_1", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/brick_2", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/brick_3", ruinProcessor), 2),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/big_brick_1", ruinProcessor), 1),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/big_mossy_1", ruinProcessor), 1),
                                Pair.of(StructurePoolElement.single("minecraft:underwater_ruin/big_cracked_1", ruinProcessor), 1)
                        ),
                        StructureTemplatePool.Projection.RIGID
                )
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
        HolderGetter<StructureTemplatePool> templatePools = context.lookup(Registries.TEMPLATE_POOL);
        HolderSet<Biome> blackSeaBiomes = HolderSet.direct(biomes.getOrThrow(ModBiomes.BLACK_SEA));

        Structure.StructureSettings sinkholeSettings = new Structure.StructureSettings(
                blackSeaBiomes,
                Map.of(),
                GenerationStep.Decoration.SURFACE_STRUCTURES,
                TerrainAdjustment.NONE
        );

        context.register(
                ModStructures.DARKNESS_SINKHOLE_KEY,
                new DarknessSinkholeStructure(sinkholeSettings)
        );

        Structure.StructureSettings geodeSettings = new Structure.StructureSettings(
                blackSeaBiomes,
                Map.of(),
                GenerationStep.Decoration.UNDERGROUND_STRUCTURES,
                TerrainAdjustment.NONE
        );

        context.register(
                ModStructures.BENTHOS_GEODE_KEY,
                new BenthosGeodeStructure(geodeSettings)
        );

        Structure.StructureSettings ruinsSettings = new Structure.StructureSettings(
                blackSeaBiomes,
                Map.of(),
                GenerationStep.Decoration.UNDERGROUND_STRUCTURES,
                TerrainAdjustment.NONE
        );

        context.register(
                ModStructures.ABYSSAL_RUINS_KEY,
                new AbyssalRuinsStructure(
                        ruinsSettings,
                        templatePools.getOrThrow(ABYSSAL_RUINS_START_POOL),
                        0, // 現在: クラスター遺跡モード（自作Jigsaw連結時に 6〜7 へ引き上げ）
                        64
                )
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

        context.register(
                BENTHOS_GEODES_SET,
                new StructureSet(
                        structures.getOrThrow(ModStructures.BENTHOS_GEODE_KEY),
                        new RandomSpreadStructurePlacement(14, 6, RandomSpreadType.LINEAR, 28945103)
                )
        );

        context.register(
                ABYSSAL_RUINS_SET,
                new StructureSet(
                        structures.getOrThrow(ModStructures.ABYSSAL_RUINS_KEY),
                        new RandomSpreadStructurePlacement(1, 0, RandomSpreadType.LINEAR, 51928374)
                )
        );
    }
}