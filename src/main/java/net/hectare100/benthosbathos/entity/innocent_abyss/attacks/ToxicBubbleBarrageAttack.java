package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.ToxicAbyssBubbleEntity;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class ToxicBubbleBarrageAttack implements BossAttackAction {
    private static final int WINDUP_TICKS = 15;
    private static final int BARRAGE_END_TICK = 78;
    private static final int TOTAL_TICKS = 95;

    // 拡散・飛距離ブレの設定（手前側を狭く、遠方側を広く設定）
    private static final double YAW_SPREAD_DEG = 96.0D;       // 左右の総拡散角（±48度）
    private static final double PITCH_NEAR_DEG = -10.0D;      // 手前（下向き）への最大ブレ角
    private static final double PITCH_FAR_DEG = 32.0D;        // 遠方（上向き）への最大ブレ角

    private static final double BASE_SPEED = 0.42D;
    private static final double SPEED_NEAR_JITTER = 0.06D;    // 手前側への減速ブレ幅（控えめ）
    private static final double SPEED_FAR_JITTER = 0.38D;     // 遠方側への加速ブレ幅（大きめ）

    @Override
    public String getId() {
        return "toxic_bubble_barrage";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.TOXIC_BUBBLE_BARRAGE;
    }

    @Override
    public String getAnimationName() {
        return "attack_bubble";
    }

    @Override
    public boolean shouldReroll(InnocentAbyssEntity boss) {
        AABB searchBox = boss.getBoundingBox().inflate(128.0D);
        List<ToxicAbyssBubbleEntity> remainingBubbles = boss.level().getEntitiesOfClass(
                ToxicAbyssBubbleEntity.class,
                searchBox,
                bubble -> bubble.isAlive() && bubble.getOwner() == boss
        );
        return !remainingBubbles.isEmpty();
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        boss.level().playSound(
                null, boss.blockPosition(),
                SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.HOSTILE,
                1.8F, 0.55F
        );
    }

    @Override
    public void tick(InnocentAbyssEntity boss, LivingEntity target, int tick) {
        boss.getLookControl().setLookAt(target, 30.0F, 30.0F);
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.65D));

        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        if (tick < WINDUP_TICKS) {
            if (tick % 3 == 0) {
                Vec3 mouth = computeMouthOrigin(boss);
                serverLevel.sendParticles(
                        ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF22B834),
                        mouth.x, mouth.y, mouth.z,
                        12, 0.8D, 0.8D, 0.8D, 0.05D
                );
            }
            return;
        }

        int interval = boss.isGamingMode() ? 2 : 3;
        if (tick <= BARRAGE_END_TICK && (tick - WINDUP_TICKS) % interval == 0) {
            spawnScatteredBubble(serverLevel, boss, target);
        }
    }

    private Vec3 computeMouthOrigin(InnocentAbyssEntity boss) {
        Vec3 look = boss.getLookAngle().normalize();
        return new Vec3(boss.getX(), boss.getEyeY() + 0.35D, boss.getZ())
                .add(look.scale(2.6D));
    }

    private void spawnScatteredBubble(ServerLevel level, InnocentAbyssEntity boss, LivingEntity target) {
        RandomSource rand = boss.getRandom();

        Vec3 mouthPos = computeMouthOrigin(boss);
        Vec3 targetPos = target.position().add(0.0D, target.getBbHeight() * 0.45D, 0.0D);

        Vec3 baseDir = targetPos.subtract(mouthPos);
        baseDir = baseDir.lengthSqr() > 1.0E-4D ? baseDir.normalize() : boss.getLookAngle().normalize();

        // 左右の広範囲拡散（±48度）
        double yawSpreadRad = Math.toRadians((rand.nextDouble() - 0.5D) * YAW_SPREAD_DEG);

        // 上下角度：手前（-10度）より遠方（+32度）のブレを大きく取る
        double pitchDeg = PITCH_NEAR_DEG + rand.nextDouble() * (PITCH_FAR_DEG - PITCH_NEAR_DEG);
        double pitchSpreadRad = Math.toRadians(pitchDeg);

        Vec3 scatteredDir = baseDir
                .yRot((float) yawSpreadRad)
                .add(0.0D, Math.sin(pitchSpreadRad), 0.0D)
                .normalize();

        // 初速：減速ブレ（最大-0.06）より加速ブレ（最大+0.38）を大きくして奥側へ飛ばす
        double speed = BASE_SPEED
                - (rand.nextDouble() * SPEED_NEAR_JITTER)
                + (rand.nextDouble() * SPEED_FAR_JITTER);

        float randomScale = 5.75F + rand.nextFloat() * 5.0F;

        ToxicAbyssBubbleEntity bubble = new ToxicAbyssBubbleEntity(level, boss, scatteredDir, speed, randomScale);
        bubble.setPos(mouthPos.x, mouthPos.y - bubble.getBbHeight() * 0.5D, mouthPos.z);
        level.addFreshEntity(bubble);

        level.playSound(
                null, boss.blockPosition(),
                SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.HOSTILE,
                1.6F, 0.45F + rand.nextFloat() * 0.25F
        );
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick >= TOTAL_TICKS;
    }
}