package net.hectare100.benthosbathos.effect;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

public class MagicBurningEffect extends MobEffect {

    public static final ResourceKey<DamageType> MAGIC_BURNING_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "magic_burning")
    );

    private static final float FIRE_DAMAGE_PER_SECOND = 1.0f;

    public MagicBurningEffect() {
        // 魔結晶化と同様にバフ扱い（BENEFICIAL）。色はピンク系
        super(MobEffectCategory.BENEFICIAL, 0xFF55B8);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        // 1秒（20 tick）に1回だけ処理を実行
        return duration % 20 == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        if (entity.level().isClientSide) {
            return true;
        }

        // バニラの燃焼状態を解除し、魔性燃焼で完全に代替する
        if (entity.isOnFire()) {
            entity.clearFire();
        }

        // 独自の防具貫通・魔法ダメージを与える（耐火でも防げない）
        DamageSource source = new DamageSource(
                entity.level().registryAccess()
                        .registryOrThrow(Registries.DAMAGE_TYPE)
                        .getHolderOrThrow(MAGIC_BURNING_DAMAGE)
        );
        entity.hurt(source, FIRE_DAMAGE_PER_SECOND);

        return true;
    }
}