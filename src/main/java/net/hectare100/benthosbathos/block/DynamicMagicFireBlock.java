package net.hectare100.benthosbathos.block;

import com.mojang.serialization.MapCodec;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class DynamicMagicFireBlock extends BaseFireBlock {

    public static final MapCodec<DynamicMagicFireBlock> CODEC = simpleCodec(DynamicMagicFireBlock::new);
    // 付与する効果時間（120 tick = 6秒）
    private static final int EFFECT_DURATION_TICKS = 120;

    public DynamicMagicFireBlock(Properties properties) {
        super(properties, 2.0F);
    }

    @Override
    protected MapCodec<? extends BaseFireBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState();
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && entity instanceof LivingEntity living) {
            // バニラの燃焼状態を消して魔性燃焼で代替する
            if (living.isOnFire()) {
                living.clearFire();
            }

            // 未付与、または残り時間が短いときだけ再付与（毎ティック同期を防ぐ）
            MobEffectInstance current = living.getEffect(ModEffects.MAGIC_BURNING);
            if (current == null || current.getDuration() < 40) {
                living.addEffect(new MobEffectInstance(
                        ModEffects.MAGIC_BURNING,
                        EFFECT_DURATION_TICKS,
                        0,
                        false,
                        true,
                        true
                ));
            }
        }
    }

    @Override
    protected boolean canBurn(BlockState state) {
        return true;
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState neighborState,
            LevelAccessor level,
            BlockPos pos,
            BlockPos neighborPos
    ) {
        return this.canSurvive(state, level, pos) ? this.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }
}