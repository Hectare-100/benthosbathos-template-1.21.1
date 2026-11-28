package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.ToxicAbyssBubbleEntity;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import net.minecraft.world.phys.AABB;
import java.util.List;

public class ToxicBubbleBarrageAttack implements BossAttackAction {
    private static final int WINDUP_TICKS = 15;
    // 放射時間を従来の半分（66 tick -> 33 tick）に短縮
    private static final int BARRAGE_END_TICK = 48;
    private static final int TOTAL_TICKS = 64;
    // 片側80度（左右 ±80° = 合計160°の広角スイープ）
    private static final double SWEEP_HALF_ANGLE_DEG = 80.0D;

    private Vec3 lockedCenterDir = new Vec3(0.0D, 0.0D, 1.0D);
    private boolean sweepRightToLeft = true;

    @Override
    public boolean shouldReroll(InnocentAbyssEntity boss) {
        // 盆地内（半径128ブロック以内）に自分が放った泡が1つでも残留していれば他の技へ譲る
        AABB searchBox = boss.getBoundingBox().inflate(128.0D);
        List<ToxicAbyssBubbleEntity> remainingBubbles = boss.level().getEntitiesOfClass(
                ToxicAbyssBubbleEntity.class,
                searchBox,
                bubble -> bubble.isAlive() && bubble.getOwner() == boss
        );
        return !remainingBubbles.isEmpty();
    }

    @Override
    public String getId() {
        return "toxic_bubble_barrage";
    }

    @Override
    public String getAnimationName() {
        return "attack_bubble";
    }

    @Override
    public boolean canUse(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr) {
        return distanceSqr <= 136.0D * 136.0D;
    }

    @Override
    public int getWeight(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr) {
        return 45;
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.sweepRightToLeft = boss.getRandom().nextBoolean();
        this.lockedCenterDir = computeDirectionToTarget(boss, target);

        boss.level().playSound(
                null, boss.blockPosition(),
                SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.HOSTILE,
                1.8F, 0.55F
        );
    }

    @Override
    public void tick(InnocentAbyssEntity boss, LivingEntity target, int tick) {
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.65D));

        // 1. 予備動作（0〜14 tick）：標的を見据えてスイープ開始位置（±80°）へ構える
        if (tick < WINDUP_TICKS) {
            this.lockedCenterDir = computeDirectionToTarget(boss, target);
            double startYawDeg = this.sweepRightToLeft ? SWEEP_HALF_ANGLE_DEG : -SWEEP_HALF_ANGLE_DEG;
            Vec3 aimDir = this.lockedCenterDir.yRot((float) Math.toRadians(startYawDeg));
            aimBossAlongDirection(boss, aimDir);

            if (boss.level() instanceof ServerLevel serverLevel && tick % 3 == 0) {
                Vec3 mouth = computeMouthOrigin(boss, aimDir);
                serverLevel.sendParticles(
                        ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF22B834),
                        mouth.x, mouth.y, mouth.z,
                        14, 0.9D, 0.9D, 0.9D, 0.05D
                );
            }
            return;
        }

        // 2. 吹き付けフェーズ（15〜48 tick）：放射時間半減・放出数半減で広角スイープ噴射
        if (tick <= BARRAGE_END_TICK) {
            float progress = Mth.clamp(
                    (tick - WINDUP_TICKS) / (float) (BARRAGE_END_TICK - WINDUP_TICKS),
                    0.0F, 1.0F
            );
            double startDeg = this.sweepRightToLeft ? SWEEP_HALF_ANGLE_DEG : -SWEEP_HALF_ANGLE_DEG;
            double endDeg = -startDeg;
            double currentSweepDeg = Mth.lerp(progress, startDeg, endDeg);

            Vec3 sweepDir = this.lockedCenterDir.yRot((float) Math.toRadians(currentSweepDeg)).normalize();
            aimBossAlongDirection(boss, sweepDir);

            if (boss.level() instanceof ServerLevel serverLevel) {
                // 1tickあたりの泡の数も従来の半分（通常平均1.5発/tick、第2形態2発/tick）
                int burstCount = boss.isGamingMode() ? 2 : ((tick % 2 == 0) ? 2 : 1);
                spawnBreathBurst(serverLevel, boss, sweepDir, burstCount);

                if ((tick - WINDUP_TICKS) % 3 == 0) {
                    serverLevel.playSound(
                            null, boss.blockPosition(),
                            SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.HOSTILE,
                            1.7F, 0.45F + boss.getRandom().nextFloat() * 0.25F
                    );
                }
            }
        }
    }

    private Vec3 computeDirectionToTarget(InnocentAbyssEntity boss, LivingEntity target) {
        Vec3 from = new Vec3(boss.getX(), boss.getEyeY() + 0.35D, boss.getZ());
        Vec3 to = target.position().add(0.0D, target.getBbHeight() * 0.45D, 0.0D);
        Vec3 diff = to.subtract(from);
        return diff.lengthSqr() > 1.0E-4D ? diff.normalize() : boss.getLookAngle().normalize();
    }

    private void aimBossAlongDirection(InnocentAbyssEntity boss, Vec3 dir) {
        Vec3 lookTarget = new Vec3(boss.getX(), boss.getEyeY(), boss.getZ()).add(dir.scale(10.0D));
        boss.getLookControl().setLookAt(lookTarget.x, lookTarget.y, lookTarget.z, 45.0F, 45.0F);
    }

    private Vec3 computeMouthOrigin(InnocentAbyssEntity boss, Vec3 forwardDir) {
        return new Vec3(boss.getX(), boss.getEyeY() + 0.35D, boss.getZ())
                .add(forwardDir.scale(2.6D));
    }

    private void spawnBreathBurst(ServerLevel level, InnocentAbyssEntity boss, Vec3 sweepDir, int count) {
        RandomSource rand = boss.getRandom();
        Vec3 baseMouthPos = computeMouthOrigin(boss, sweepDir);

        Vec3 right = sweepDir.cross(new Vec3(0.0D, 1.0D, 0.0D));
        if (right.lengthSqr() < 1.0E-4D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(sweepDir).normalize();

        for (int i = 0; i < count; i++) {
            double originOffsetX = (rand.nextDouble() - 0.5D) * 3.6D;
            double originOffsetY = (rand.nextDouble() - 0.5D) * 2.8D;
            Vec3 spawnPos = baseMouthPos
                    .add(right.scale(originOffsetX))
                    .add(up.scale(originOffsetY));

            double yawSpreadRad = Math.toRadians((rand.nextDouble() - 0.5D) * 68.0D);
            double pitchSpreadRad = Math.toRadians((rand.nextDouble() - 0.5D) * 72.0D);

            Vec3 scatteredDir = sweepDir
                    .yRot((float) yawSpreadRad)
                    .add(up.scale(Math.tan(pitchSpreadRad)))
                    .normalize();

            float scale = 5.5F + rand.nextFloat() * 4.8F;
            // 1/2（50%）の確率で泡のサイズがさらに1.65倍に巨大化する
            if (rand.nextBoolean()) {
                scale *= 1.65F;
            }

            double speed = 0.28D + rand.nextDouble() * 0.42D;

            ToxicAbyssBubbleEntity bubble = new ToxicAbyssBubbleEntity(level, boss, scatteredDir, speed, scale);
            bubble.setPos(spawnPos.x, spawnPos.y - bubble.getBbHeight() * 0.5D, spawnPos.z);
            level.addFreshEntity(bubble);
        }
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick >= TOTAL_TICKS;
    }
}