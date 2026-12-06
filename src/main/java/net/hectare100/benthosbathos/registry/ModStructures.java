package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.worldgen.structure.AbyssalRuinsStructure;
import net.hectare100.benthosbathos.worldgen.structure.BenthosGeodePiece;
import net.hectare100.benthosbathos.worldgen.structure.BenthosGeodeStructure;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholePiece;
import net.hectare100.benthosbathos.worldgen.structure.DarknessSinkholeStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModStructures {

    public static final DeferredRegister<StructureType<?>> STRUCTURE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, BenthosBathos.MODID);

    public static final DeferredRegister<StructurePieceType> STRUCTURE_PIECE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, BenthosBathos.MODID);

    // 1. ダークネスシンクホール
    public static final ResourceKey<Structure> DARKNESS_SINKHOLE_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "darkness_sinkhole")
    );

    public static final DeferredHolder<StructureType<?>, StructureType<DarknessSinkholeStructure>> DARKNESS_SINKHOLE_TYPE =
            STRUCTURE_TYPES.register("darkness_sinkhole", () -> () -> DarknessSinkholeStructure.CODEC);

    public static final DeferredHolder<StructurePieceType, StructurePieceType> DARKNESS_SINKHOLE_PIECE =
            STRUCTURE_PIECE_TYPES.register("darkness_sinkhole_piece", () -> DarknessSinkholePiece::new);

    // 2. 正四面体ジオード
    public static final ResourceKey<Structure> BENTHOS_GEODE_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "benthos_geode")
    );

    public static final DeferredHolder<StructureType<?>, StructureType<BenthosGeodeStructure>> BENTHOS_GEODE_TYPE =
            STRUCTURE_TYPES.register("benthos_geode", () -> () -> BenthosGeodeStructure.CODEC);

    public static final DeferredHolder<StructurePieceType, StructurePieceType> BENTHOS_GEODE_PIECE =
            STRUCTURE_PIECE_TYPES.register("benthos_geode_piece", () -> BenthosGeodePiece::new);

    // 3. 深淵海底遺跡（Jigsaw構造群）
    public static final ResourceKey<Structure> ABYSSAL_RUINS_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_ruins")
    );

    public static final DeferredHolder<StructureType<?>, StructureType<AbyssalRuinsStructure>> ABYSSAL_RUINS_TYPE =
            STRUCTURE_TYPES.register("abyssal_ruins", () -> () -> AbyssalRuinsStructure.CODEC);

    public static void register(IEventBus eventBus) {
        STRUCTURE_TYPES.register(eventBus);
        STRUCTURE_PIECE_TYPES.register(eventBus);
    }
}