package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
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

    // 構造物データパックキー（/locate structure benthosbathos:darkness_sinkhole で参照可能）
    public static final ResourceKey<Structure> DARKNESS_SINKHOLE_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "darkness_sinkhole")
    );

    public static final DeferredHolder<StructureType<?>, StructureType<DarknessSinkholeStructure>> DARKNESS_SINKHOLE_TYPE =
            STRUCTURE_TYPES.register("darkness_sinkhole", () -> () -> DarknessSinkholeStructure.CODEC);

    public static final DeferredHolder<StructurePieceType, StructurePieceType> DARKNESS_SINKHOLE_PIECE =
            STRUCTURE_PIECE_TYPES.register("darkness_sinkhole_piece", () -> DarknessSinkholePiece::new);

    public static void register(IEventBus eventBus) {
        STRUCTURE_TYPES.register(eventBus);
        STRUCTURE_PIECE_TYPES.register(eventBus);
    }
}