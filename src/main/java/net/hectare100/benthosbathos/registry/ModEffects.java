package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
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

    // 魔結晶化（定義上はバフ）
    public static final DeferredHolder<MobEffect, MobEffect> MAGIC_CRYSTALLIZATION =
            MOB_EFFECTS.register("magic_crystallization", () -> new MagicCrystallizationEffect()
                    // 純粋な移動速度 -15%
                    .addAttributeModifier(
                            Attributes.MOVEMENT_SPEED,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_crystallization_speed"),
                            -0.15,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    // 魔法威力の減衰（-25%）
                    .addAttributeModifier(
                            AttributeRegistry.SPELL_POWER,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_crystallization_spell_power"),
                            -0.25,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    // 魔法のクールダウン延長（短縮率 -25%）
                    .addAttributeModifier(
                            AttributeRegistry.COOLDOWN_REDUCTION,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_crystallization_cooldown"),
                            -0.25,
                            AttributeModifier.Operation.ADD_VALUE
                    )
                    // 副次効果：被魔法ダメージ 20% カット（魔法耐性 +20%）
                    .addAttributeModifier(
                            AttributeRegistry.SPELL_RESIST,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_crystallization_spell_resist"),
                            0.20,
                            AttributeModifier.Operation.ADD_VALUE
                    )
            );

    public static void register(IEventBus eventBus) {
        MOB_EFFECTS.register(eventBus);
    }

    // 魔性燃焼（バニラ炎上の代替・マナ回復強化・魔法威力+20%）
    public static final DeferredHolder<MobEffect, MobEffect> MAGIC_BURNING =
            MOB_EFFECTS.register("magic_burning", () -> new MagicBurningEffect()
                    // マナ回復強化（例: +50%）
                    .addAttributeModifier(
                            AttributeRegistry.MANA_REGEN,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_burning_mana_regen"),
                            0.50,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    // 魔法威力 +20%
                    .addAttributeModifier(
                            AttributeRegistry.SPELL_POWER,
                            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_burning_spell_power"),
                            0.20,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
            );
}