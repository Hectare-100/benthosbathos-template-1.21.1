package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class AbyssalCrescentSlashAttack implements BossAttackAction {
    private static final int TOTAL_TICKS = 40;
    private static final int DASH_START_TICK = 14;
    private static final int SLASH_HIT_TICK = 18;

    private Vec3 lockedDirection = Vec3.ZERO;

    @Override
    public String getId() {
        return "abyssal_crescent_slash";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.ABYSSAL_CRESCENT_SLASH;
    }

    @Override
    public String getAnimationName() {
        return "attack_slash";
    }

    @Override
    public int getWeight(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr) {
        int baseWeight = getSpec().weight();
        return distanceSqr <= 10.0D * 10.0D ? baseWeight + 15 : baseWeight;
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.lockedDirection = computeDirectionTo(boss, target);
        boss.level().playSound(
                null, boss.blockPosition(),
                SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.HOSTILE,
                1.2F, 0.7F
        );
    }

    @Override
    public void tick(InnocentAbyssEntity boss, LivingEntity target, int tick) {
        if (tick < DASH_START_TICK) {
            boss.getLookControl().setLookAt(target, 45.0F, 45.0F);
            this.lockedDirection = computeDirectionTo(boss, target);

            Vec3 pullBack = this.lockedDirection.scale(-0.18D);
            boss.setDeltaMovement(boss.getDeltaMovement().scale(0.6D).add(pullBack.scale(0.4D)));

            if (boss.level() instanceof ServerLevel serverLevel && tick % 3 == 0) {
                serverLevel.sendParticles(
                        ParticleTypes.SOUL_FIRE_FLAME,
                        boss.getX(), boss.getY() + boss.getBbHeight() * 0.5D, boss.getZ(),
                        4, 0.5D, 0.5D, 0.5D, 0.02D
                );
            }
            return;
        }

        if (tick < SLASH_HIT_TICK) {
            float yaw = (float) (Mth.atan2(this.lockedDirection.z, this.lockedDirection.x) * (180.0D / Math.PI)) - 90.0F;
            boss.setYRot(yaw);
            boss.yBodyRot = yaw;
            boss.yHeadRot = yaw;

            double dashSpeed = boss.isGamingMode() ? 1.55D : 1.30D;
            boss.setDeltaMovement(this.lockedDirection.scale(dashSpeed));
            return;
        }

        if (tick == SLASH_HIT_TICK) {
            performSlashHit(boss);
            boss.setDeltaMovement(this.lockedDirection.scale(0.35D));
            return;
        }

        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.80D));
    }

    private void performSlashHit(InnocentAbyssEntity boss) {
        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        Vec3 origin = boss.position().add(0.0D, boss.getBbHeight() * 0.5D, 0.0D);
        Vec3 forward = this.lockedDirection.normalize();
        double reach = 4.8D;

        Vec3 slashCenter = origin.add(forward.scale(2.2D));
        serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, slashCenter.x, slashCenter.y, slashCenter.z, 3, 0.6D, 0.3D, 0.6D, 0.0D);
        serverLevel.sendParticles(ParticleTypes.SCULK_SOUL, slashCenter.x, slashCenter.y, slashCenter.z, 18, 1.2D, 0.6D, 1.2D, 0.08D);
        serverLevel.playSound(null, boss.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.5F, 0.65F);

        float baseDamage = (float) boss.getAttributeValue(Attributes.ATTACK_DAMAGE);
        if (boss.isGamingMode()) {
            baseDamage *= 1.25F;
        }

        AABB hitBox = boss.getBoundingBox().inflate(reach);
        List<LivingEntity> victims = serverLevel.getEntitiesOfClass(
                LivingEntity.class, hitBox,
                e -> e != boss && e.isAlive() && !boss.isAlliedTo(e)
        );

        for (LivingEntity victim : victims) {
            Vec3 toVictim = victim.position().add(0.0D, victim.getBbHeight() * 0.5D, 0.0D).subtract(origin);
            double dist = toVictim.length();
            if (dist > reach || dist < 0.001D) {
                continue;
            }
            double dot = forward.dot(toVictim.normalize());
            if (dot >= 0.55D) {
                victim.hurt(boss.damageSources().mobAttack(boss), baseDamage);
                victim.push(forward.x * 1.1D, 0.35D, forward.z * 1.1D);
                victim.hurtMarked = true;
            }
        }
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick >= TOTAL_TICKS;
    }

    private Vec3 computeDirectionTo(InnocentAbyssEntity boss, LivingEntity target) {
        Vec3 from = boss.position().add(0.0D, boss.getBbHeight() * 0.5D, 0.0D);
        Vec3 to = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        Vec3 diff = to.subtract(from);
        return diff.lengthSqr() > 0.0001D ? diff.normalize() : boss.getLookAngle().normalize();
    }
}