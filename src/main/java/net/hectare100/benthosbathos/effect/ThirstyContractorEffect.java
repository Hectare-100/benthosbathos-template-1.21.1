package net.hectare100.benthosbathos.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

public class ThirstyContractorEffect extends MobEffect {
    public ThirstyContractorEffect() {
        // 有益効果・深紅の血色パーティクル
        super(MobEffectCategory.BENEFICIAL, 0x8B0000);
    }
}