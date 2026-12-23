package net.hectare100.benthosbathos.block;

import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

public class StaticMagicSedimentBlock extends SnowLayerBlock {

    // 付与する効果時間（100 tick = 5秒）
    private static final int EFFECT_DURATION_TICKS = 100;

    public StaticMagicSedimentBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // 光源で溶けないようにする
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && entity instanceof LivingEntity living) {
            tryApplyMagicCrystallization(living);
        }
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!level.isClientSide && entity instanceof LivingEntity living) {
            tryApplyMagicCrystallization(living);
        }
    }

    /**
     * すでに「魔結晶化」が付与されている場合は何もしない（負荷・同期を最小限に抑える）。
     */
    private static void tryApplyMagicCrystallization(LivingEntity living) {
        if (!living.hasEffect(ModEffects.MAGIC_CRYSTALLIZATION)) {
            living.addEffect(new MobEffectInstance(
                    ModEffects.MAGIC_CRYSTALLIZATION,
                    EFFECT_DURATION_TICKS,
                    0,
                    false,
                    true,
                    true
            ));
        }
    }
}