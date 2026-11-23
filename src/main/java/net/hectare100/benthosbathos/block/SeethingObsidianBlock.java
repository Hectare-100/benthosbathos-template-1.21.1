package net.hectare100.benthosbathos.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

public class SeethingObsidianBlock extends Block {
    private static final double RADIUS = 5.0;
    private static final int TICK_INTERVAL = 20;

    public SeethingObsidianBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide) {
            level.scheduleTick(pos, this, TICK_INTERVAL);
        }
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!level.getBlockTicks().hasScheduledTick(pos, this)) {
            level.scheduleTick(pos, this, TICK_INTERVAL);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        AABB area = new AABB(pos).inflate(RADIUS);
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class, area, entity -> {
            if (!entity.isInWaterOrBubble() && level.getFluidState(entity.blockPosition()).isEmpty()) {
                return false;
            }
            return entity.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= RADIUS * RADIUS;
        });

        for (LivingEntity entity : entities) {
            entity.hurt(level.damageSources().hotFloor(), 2.0F);
        }

        level.scheduleTick(pos, this, TICK_INTERVAL);
    }

    // クライアント側での環境パーティクル（溶岩の火の粉を低頻度で放出）
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        // 頻度を低く調整（約1/6の確率）
        if (random.nextInt(6) == 0) {
            double x = pos.getX() + random.nextDouble();
            double y = pos.getY() + 1.05;
            double z = pos.getZ() + random.nextDouble();
            level.addParticle(ParticleTypes.LAVA, x, y, z, 0.0, 0.0, 0.0);
        }
    }
}