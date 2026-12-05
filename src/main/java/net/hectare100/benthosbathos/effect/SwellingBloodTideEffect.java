package net.hectare100.benthosbathos.effect;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

public class SwellingBloodTideEffect extends MobEffect {
    public SwellingBloodTideEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xDC143C);

        // 段階ごとに移動速度 +15%（最大3段階で +45%）
        this.addAttributeModifier(
                Attributes.MOVEMENT_SPEED,
                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "swelling_blood_tide_speed"),
                0.15D,
                AttributeModifier.Operation.ADD_MULTIPLIED_BASE
        );

        // 段階ごとに攻撃速度 +15%（最大3段階で +45%）
        this.addAttributeModifier(
                Attributes.ATTACK_SPEED,
                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "swelling_blood_tide_attack_speed"),
                0.15D,
                AttributeModifier.Operation.ADD_MULTIPLIED_BASE
        );
    }
}