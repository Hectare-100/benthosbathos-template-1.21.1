package net.hectare100.benthosbathos.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

public class BloodPactEffect extends MobEffect {
    public BloodPactEffect() {
        // 有害効果・鮮血色のパーティクル
        super(MobEffectCategory.HARMFUL, 0xB22222);
    }
}