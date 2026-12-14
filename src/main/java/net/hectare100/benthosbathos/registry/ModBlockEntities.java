package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, BenthosBathos.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StarfallPortalBlockEntity>> STARFALL_PORTAL =
            BLOCK_ENTITY_TYPES.register("starfall_portal", () ->
                    BlockEntityType.Builder.of(
                            StarfallPortalBlockEntity::new,
                            ModBlocks.STARFALL_PORTAL.get()
                    ).build(null)
            );

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITY_TYPES.register(eventBus);
    }
}