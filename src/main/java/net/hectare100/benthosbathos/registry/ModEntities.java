package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.*;
import net.hectare100.benthosbathos.entity.innocent_abyss.WitheringLightningEntity;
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

    public static final DeferredHolder<EntityType<?>, EntityType<InnocentAbyssEntity>> INNOCENT_ABYSS =
            ENTITY_TYPES.register("innocent_abyss", () ->
                    EntityType.Builder.of(InnocentAbyssEntity::new, MobCategory.MONSTER)
                            .sized(2.0F, 46.0F)
                            .clientTrackingRange(160)
                            .updateInterval(2)
                            .build("innocent_abyss")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ToxicAbyssBubbleEntity>> TOXIC_ABYSS_BUBBLE =
            ENTITY_TYPES.register("toxic_abyss_bubble", () -> EntityType.Builder.<ToxicAbyssBubbleEntity>of(
                            ToxicAbyssBubbleEntity::new, MobCategory.MISC)
                    .sized(1.4F, 1.4F)
                    .clientTrackingRange(64)
                    .updateInterval(2)
                    .build("toxic_abyss_bubble"));

    public static final DeferredHolder<EntityType<?>, EntityType<StarlightProjectileEntity>> STARLIGHT_PROJECTILE =
            ENTITY_TYPES.register("starlight_projectile", () -> EntityType.Builder.<StarlightProjectileEntity>of(
                            StarlightProjectileEntity::new, MobCategory.MISC)
                    .sized(4.5F, 4.5F)
                    .clientTrackingRange(128)
                    .updateInterval(2)
                    .build("starlight_projectile"));

    public static final DeferredHolder<EntityType<?>, EntityType<StarlightShardEntity>> STARLIGHT_SHARD =
            ENTITY_TYPES.register("starlight_shard", () -> EntityType.Builder.<StarlightShardEntity>of(
                            StarlightShardEntity::new, MobCategory.MISC)
                    .sized(0.45F, 0.45F)
                    .clientTrackingRange(96)
                    .updateInterval(2)
                    .build("starlight_shard"));

    public static final DeferredHolder<EntityType<?>, EntityType<StarlightShockwaveEntity>> STARLIGHT_SHOCKWAVE =
            ENTITY_TYPES.register("starlight_shockwave", () -> EntityType.Builder.<StarlightShockwaveEntity>of(
                            StarlightShockwaveEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.0F)
                    .clientTrackingRange(160)
                    .updateInterval(1)
                    .build("starlight_shockwave"));

    public static final DeferredHolder<EntityType<?>, EntityType<AbyssalImplosionBubbleEntity>> ABYSSAL_IMPLOSION_BUBBLE =
            ENTITY_TYPES.register("abyssal_implosion_bubble", () ->
                    EntityType.Builder.<AbyssalImplosionBubbleEntity>of(AbyssalImplosionBubbleEntity::new, MobCategory.MISC)
                            .sized(1.0F, 1.0F)
                            .clientTrackingRange(128)
                            .updateInterval(1)
                            .noSave()
                            .build("abyssal_implosion_bubble")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<DismantlingRayEntity>> DISMANTLING_RAY =
            ENTITY_TYPES.register("dismantling_ray", () ->
                    EntityType.Builder.<DismantlingRayEntity>of(DismantlingRayEntity::new, MobCategory.MISC)
                            .sized(0.5F, 0.5F)
                            .clientTrackingRange(384)
                            .updateInterval(1)
                            .noSave()
                            .build("dismantling_ray")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<BlazeLeapExplosionEntity>> BLAZE_LEAP_EXPLOSION =
            ENTITY_TYPES.register("blaze_leap_explosion", () -> EntityType.Builder.<BlazeLeapExplosionEntity>of(
                            BlazeLeapExplosionEntity::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F)
                    .clientTrackingRange(128)
                    .updateInterval(1)
                    .build("blaze_leap_explosion"));

    public static void register(IEventBus eventBus) {
        ENTITY_TYPES.register(eventBus);
    }

    public static final DeferredHolder<EntityType<?>, EntityType<WitheringLightningEntity>> WITHERING_LIGHTNING =
            ENTITY_TYPES.register("withering_lightning", () ->
                    EntityType.Builder.<WitheringLightningEntity>of(
                                    WitheringLightningEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .noSave()
                            .build("withering_lightning")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<net.hectare100.benthosbathos.entity.ConceiterProjectileEntity>> CONCEITER_PROJECTILE =
            ENTITY_TYPES.register("conceiter_projectile", () ->
                    EntityType.Builder.<net.hectare100.benthosbathos.entity.ConceiterProjectileEntity>of(
                                    net.hectare100.benthosbathos.entity.ConceiterProjectileEntity::new, MobCategory.MISC)
                            .sized(0.3F, 0.3F) // 切っ先の鋭さに合わせたコンパクトな当たり判定
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("conceiter_projectile")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<net.hectare100.benthosbathos.entity.WitheringLightningEntity>> SPELL_WITHERING_LIGHTNING =
            ENTITY_TYPES.register("spell_withering_lightning", () ->
                    EntityType.Builder.<net.hectare100.benthosbathos.entity.WitheringLightningEntity>of(
                                    net.hectare100.benthosbathos.entity.WitheringLightningEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .noSave()
                            .build("spell_withering_lightning")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<net.hectare100.benthosbathos.entity.SinkholeRitualEntity>> SINKHOLE_RITUAL =
            ENTITY_TYPES.register("sinkhole_ritual", () ->
                    EntityType.Builder.<net.hectare100.benthosbathos.entity.SinkholeRitualEntity>of(
                                    net.hectare100.benthosbathos.entity.SinkholeRitualEntity::new,
                                    MobCategory.MISC
                            )
                            .sized(0.5f, 0.5f)
                            .clientTrackingRange(128)
                            .updateInterval(5)
                            .build("sinkhole_ritual")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<AbyssalGroundWaveBlockEntity>> ABYSSAL_GROUND_WAVE_BLOCK =
            ENTITY_TYPES.register("abyssal_ground_wave_block", () ->
                    EntityType.Builder.<AbyssalGroundWaveBlockEntity>of(AbyssalGroundWaveBlockEntity::new, MobCategory.MISC)
                            .sized(0.98F, 0.98F)
                            .clientTrackingRange(96)
                            .updateInterval(1)
                            .noSave()
                            .build("abyssal_ground_wave_block")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<net.hectare100.benthosbathos.entity.GateRitualEntity>> GATE_RITUAL =
            ENTITY_TYPES.register("gate_ritual", () ->
                    EntityType.Builder.<net.hectare100.benthosbathos.entity.GateRitualEntity>of(
                                    net.hectare100.benthosbathos.entity.GateRitualEntity::new,
                                    MobCategory.MISC
                            )
                            .sized(0.6F, 0.6F)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .noSave()
                            .build("gate_ritual")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity>> ABYSSAL_FALL_ANCHOR =
            ENTITY_TYPES.register("abyssal_fall_anchor", () ->
                    EntityType.Builder.<net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity>of(
                                    net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity::new,
                                    MobCategory.MISC
                            )
                            .sized(0.2F, 0.2F)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .noSave()
                            .build("abyssal_fall_anchor")
            );

}