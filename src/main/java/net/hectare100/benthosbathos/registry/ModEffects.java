package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.AbyssalBlessingEffect;
import net.hectare100.benthosbathos.effect.EndlessDetonationEffect;
import net.hectare100.benthosbathos.effect.TrueTurtleMasterEffect;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModEffects {
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, BenthosBathos.MODID);

    // 海淵の祝福
    public static final DeferredHolder<MobEffect, MobEffect> ABYSSAL_BLESSING =
            MOB_EFFECTS.register("abyssal_blessing", AbyssalBlessingEffect::new);

    // 真のタートルマスター
    public static final DeferredHolder<MobEffect, MobEffect> TRUE_TURTLE_MASTER =
            MOB_EFFECTS.register("true_turtle_master", TrueTurtleMasterEffect::new);

    //無尽の起爆
    public static final DeferredHolder<MobEffect, MobEffect> ENDLESS_DETONATION = MOB_EFFECTS.register(
            "endless_detonation",
            EndlessDetonationEffect::new
    );

    public static final DeferredHolder<MobEffect, MobEffect> THIRSTY_CONTRACTOR = MOB_EFFECTS.register(
            "thirsty_contractor",
            net.hectare100.benthosbathos.effect.ThirstyContractorEffect::new
    );

    public static final DeferredHolder<MobEffect, MobEffect> BLOOD_PACT = MOB_EFFECTS.register(
            "blood_pact",
            net.hectare100.benthosbathos.effect.BloodPactEffect::new
    );

    public static final DeferredHolder<MobEffect, MobEffect> SWELLING_BLOOD_TIDE = MOB_EFFECTS.register(
            "swelling_blood_tide",
            net.hectare100.benthosbathos.effect.SwellingBloodTideEffect::new
    );

    public static void register(IEventBus eventBus) {
        MOB_EFFECTS.register(eventBus);
    }
}