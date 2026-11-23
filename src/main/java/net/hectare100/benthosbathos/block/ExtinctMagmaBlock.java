package net.hectare100.benthosbathos.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

public class ExtinctMagmaBlock extends Block {
    // 噴出中かどうか、および経過ステップ（0〜15 × 4tick ＝ 60tick ＝ 3秒）
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public static final IntegerProperty STEP = IntegerProperty.create("step", 0, 15);
    private static final int TICK_STEP = 4; // 0.2秒ごとに更新

    public ExtinctMagmaBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(ACTIVE, false)
                .setValue(STEP, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE, STEP);
    }

    // 噴出中はプレイヤーが掘り壊してしまわないようにロック
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (state.getValue(ACTIVE)) {
            return 0.0F;
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    protected void attack(BlockState state, Level level, BlockPos pos, Player player) {
        if (!level.isClientSide && !state.getValue(ACTIVE)) {
            // プレイヤーの空気ゲージを回復
            int currentAir = player.getAirSupply();
            int maxAir = player.getMaxAirSupply();
            player.setAirSupply(Math.min(maxAir, currentAir + 105));

            // 噴出開始サウンド
            level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 1.3F);

            // 噴出状態へ移行し、最初のティックを予約
            level.setBlock(pos, state.setValue(ACTIVE, true).setValue(STEP, 0), 3);
            level.scheduleTick(pos, this, TICK_STEP);
        }
        super.attack(state, level, pos, player);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(ACTIVE)) {
            return;
        }

        int step = state.getValue(STEP);
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 1.0;
        double cz = pos.getZ() + 0.5;

        // 蒸気と泡を噴き出す演出
        level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP, cx, cy, cz, 8, 0.3, 0.4, 0.3, 0.15);
        level.sendParticles(ParticleTypes.CLOUD, cx, cy + 0.1, cz, 4, 0.25, 0.2, 0.25, 0.06);

        if (step % 3 == 0) {
            level.playSound(null, pos, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.BLOCKS, 0.7F, 1.1F + (step * 0.02F));
        }

        // 15ステップ（60tick ＝ 3.0秒）経過したら黒曜石へ変化
        if (step >= 15) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, 10, 0.3, 0.3, 0.3, 0.05);
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 0.9F);
            level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 3);
        } else {
            level.setBlock(pos, state.setValue(STEP, step + 1), 2);
            level.scheduleTick(pos, this, TICK_STEP);
        }
    }
}