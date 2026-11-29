package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, BenthosBathos.MODID);

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> PALE_AQUA_GLOW =
            PARTICLE_TYPES.register("pale_aqua_glow", () -> new SimpleParticleType(false));

    // 大規模スパークパーティクル（遠距離・大量発生でも制限を受けないよう overrideLimiter = true）
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> ABYSSAL_SPARK =
            PARTICLE_TYPES.register("abyssal_spark", () -> new SimpleParticleType(true));

    public static void register(IEventBus eventBus) {
        PARTICLE_TYPES.register(eventBus);
    }
}