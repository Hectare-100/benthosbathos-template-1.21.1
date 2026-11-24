package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.ImplosionBubbleEntity;
import net.hectare100.benthosbathos.entity.NullShockwaveEntity;
import net.hectare100.benthosbathos.entity.PhantasmalJellyfishEntity;
import net.hectare100.benthosbathos.entity.SmallFishProjectile;
import net.hectare100.benthosbathos.entity.SwordfishDuelistEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, BenthosBathos.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<SmallFishProjectile>> SMALL_FISH =
            ENTITY_TYPES.register("small_fish", () ->
                    EntityType.Builder.<SmallFishProjectile>of(SmallFishProjectile::new, MobCategory.MISC)
                            .sized(1.35f, 0.30f)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("small_fish")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<SwordfishDuelistEntity>> SWORDFISH_DUELIST =
            ENTITY_TYPES.register("swordfish_duelist", () ->
                    EntityType.Builder.<SwordfishDuelistEntity>of(SwordfishDuelistEntity::new, MobCategory.MISC)
                            .sized(1.1f, 0.7f)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("swordfish_duelist")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<PhantasmalJellyfishEntity>> PHANTASMAL_JELLYFISH =
            ENTITY_TYPES.register("phantasmal_jellyfish", () ->
                    EntityType.Builder.<PhantasmalJellyfishEntity>of(PhantasmalJellyfishEntity::new, MobCategory.CREATURE)
                            .sized(2.4f, 2.7f)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("phantasmal_jellyfish")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ImplosionBubbleEntity>> IMPLOSION_BUBBLE =
            ENTITY_TYPES.register("implosion_bubble", () ->
                    EntityType.Builder.<ImplosionBubbleEntity>of(ImplosionBubbleEntity::new, MobCategory.MISC)
                            .sized(1.3f, 1.3f)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("implosion_bubble")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<NullShockwaveEntity>> NULL_SHOCKWAVE =
            ENTITY_TYPES.register("null_shockwave", () ->
                    EntityType.Builder.<NullShockwaveEntity>of(NullShockwaveEntity::new, MobCategory.MISC)
                            .sized(0.1f, 0.1f)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .noSave()
                            .build("null_shockwave")
            );

    public static void register(IEventBus eventBus) {
        ENTITY_TYPES.register(eventBus);
    }
}