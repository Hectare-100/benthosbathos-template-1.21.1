package net.hectare100.benthosbathos.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

public class EndlessDetonationEffect extends MobEffect {
    public EndlessDetonationEffect() {
        // 有益効果（BENEFICIAL）・鮮やかな紅蓮オレンジのパーティクルカラー（0xE65C19）
        super(MobEffectCategory.BENEFICIAL, 0xE65C19);
    }
}