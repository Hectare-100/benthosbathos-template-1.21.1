package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.AbyssalImplosionBubbleEntity;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.registry.ModParticles;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class AbyssalImplosionCollapseAttack implements BossAttackAction {

    private static final int BUBBLE_COUNT = 5;
    private static final int SPAWN_INTERVAL_TICKS = 10;
    private static final int LAST_SPAWN_TICK = (BUBBLE_COUNT - 1) * SPAWN_INTERVAL_TICKS;

    private static final int CHARGE_SOUND_START_TICK = AbyssalImplosionBubbleEntity.IMPLOSION_SHRINK_START_TICK;
    private static final int EXPLOSION_TICK = LAST_SPAWN_TICK + AbyssalImplosionBubbleEntity.IMPLOSION_TOTAL_TICKS;
    private static final int TOTAL_TICKS = EXPLOSION_TICK + 18;

    // チャージ中の16マス放電スパーク＆継続ダメージ設定
    private static final double CHARGE_SPARK_RADIUS = 16.0D;
    private static final int CHARGE_DAMAGE_INTERVAL_TICKS = 4;
    private static final float CHARGE_SPARK_BASE_DAMAGE = 4.0F;

    private static final float IMPLOSION_MAX_RADIUS = 96.0F;
    private static final float IMPLOSION_PULL_STRENGTH = 1.15F;
    private static final double IMPLOSION_SPAWN_HEIGHT_RATIO = 0.82D;
    private static final double EXPLOSION_SPAWN_HEIGHT_RATIO = 0.72D;

    private static final float EXPLOSION_MAX_RADIUS = 96.0F;
    private static final float EXPLOSION_BASE_DAMAGE = 20.0F;

    private double baseAngleRad = 0.0D;
    @Nullable
    private Vec3 lockedPos = null;

    @Override
    public String getId() {
        return "abyssal_implosion_collapse";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.ABYSSAL_IMPLOSION_COLLAPSE;
    }

    @Override
    public String getAnimationName() {
        return "attack_implosion";
    }

    @Override
    public void onTelegraphStart(InnocentAbyssEntity boss, LivingEntity target) {
        this.lockedPos = boss.position();
        lockBossPosition(boss);
    }

    @Override
    public void onTelegraphTick(InnocentAbyssEntity boss, LivingEntity target, int telegraphTick, int maxTelegraphTicks) {
        if (this.lockedPos == null) {
            this.lockedPos = boss.position();
        }
        lockBossPosition(boss);
        if (target != null && target.isAlive()) {
            boss.getLookControl().setLookAt(target, 20.0F, 20.0F);
        }
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        if (this.lockedPos == null) {
            this.lockedPos = boss.position();
        }
        lockBossPosition(boss);

        this.baseAngleRad = boss.getRandom().nextDouble() * Math.PI * 2.0D;
        boss.level().playSound(
                null, boss.blockPosition(),
                SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE,
                2.8F, 0.55F
        );
    }

    @Override
    public void tick(InnocentAbyssEntity boss, LivingEntity target, int tick) {
        lockBossPosition(boss);

        if (target != null && target.isAlive()) {
            boss.getLookControl().setLookAt(target, 20.0F, 20.0F);
        }

        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        if (tick <= LAST_SPAWN_TICK && tick % SPAWN_INTERVAL_TICKS == 0) {
            int index = tick / SPAWN_INTERVAL_TICKS;
            spawnImplosionBubble(serverLevel, boss, index);
        }

        // 泡の収縮開始〜最終大爆発までの間：チャージ音 ＋ 16マス範囲の放電スパーク＆継続ダメージ
        if (tick >= CHARGE_SOUND_START_TICK && tick < EXPLOSION_TICK) {
            int chargeElapsed = tick - CHARGE_SOUND_START_TICK;
            int chargeSpan = Math.max(1, EXPLOSION_TICK - CHARGE_SOUND_START_TICK);
            float progress = Mth.clamp(chargeElapsed / (float) chargeSpan, 0.0F, 1.0F);

            if (chargeElapsed == 0) {
                serverLevel.playSound(
                        null, boss.getX(), boss.getY(), boss.getZ(),
                        SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE,
                        6.5F, 0.85F
                );
            }
            if (chargeElapsed % 8 == 0) {
                float risingPitch = Mth.lerp(progress, 0.65F, 1.75F);
                serverLevel.playSound(
                        null, boss.getX(), boss.getY(), boss.getZ(),
                        SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE,
                        6.0F, risingPitch
                );
                serverLevel.playSound(
                        null, boss.getX(), boss.getY(), boss.getZ(),
                        SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE,
                        5.0F, risingPitch * 0.90F
                );
            }

            tickChargeSparkField(serverLevel, boss, chargeElapsed, progress);
        }

        if (tick == EXPLOSION_TICK) {
            triggerFinalExplosion(serverLevel, boss);
        }
    }

    private void tickChargeSparkField(ServerLevel level, InnocentAbyssEntity boss, int chargeElapsed, float progress) {
        Vec3 center = (this.lockedPos != null ? this.lockedPos : boss.position())
                .add(0.0D, boss.getBbHeight() * EXPLOSION_SPAWN_HEIGHT_RATIO, 0.0D);

        RandomSource random = level.getRandom();
        // チャージ中も密度を抑えつつ16mの球状空間全体に散らす（毎tick 8〜16個）
        int sparkCount = 8 + Math.round(progress * 8.0F);
        for (int i = 0; i < sparkCount; i++) {
            double u = random.nextDouble() * 2.0D - 1.0D;
            double theta = random.nextDouble() * Mth.TWO_PI;
            double sqrtOneMinusU2 = Math.sqrt(Math.max(0.0D, 1.0D - u * u));

            double dirX = sqrtOneMinusU2 * Math.cos(theta);
            double dirY = u;
            double dirZ = sqrtOneMinusU2 * Math.sin(theta);

            // 半径 3m〜16m の球状空間に均等に散らして発生させる
            double spawnDist = 3.0D + Math.cbrt(random.nextDouble()) * (CHARGE_SPARK_RADIUS - 3.0D);
            double speed = (i % 2 == 0)
                    ? (0.35D + random.nextDouble() * 0.45D)
                    : -(0.35D + progress * 0.45D);

            level.sendParticles(
                    ModParticles.ABYSSAL_SPARK.get(),
                    center.x + dirX * spawnDist,
                    center.y + dirY * spawnDist,
                    center.z + dirZ * spawnDist,
                    0,
                    dirX * speed,
                    dirY * speed,
                    dirZ * speed,
                    1.0D
            );
        }

        // 4 tickごとに半径16m以内の敵へスパークダメージを与える
        if (chargeElapsed % CHARGE_DAMAGE_INTERVAL_TICKS == 0) {
            float damage = boss.isGamingMode() ? CHARGE_SPARK_BASE_DAMAGE * 1.25F : CHARGE_SPARK_BASE_DAMAGE;
            AABB box = new AABB(center, center).inflate(CHARGE_SPARK_RADIUS);
            List<LivingEntity> victims = level.getEntitiesOfClass(
                    LivingEntity.class, box,
                    e -> isValidChargeVictim(boss, e)
                            && e.getBoundingBox().getCenter().distanceToSqr(center) <= CHARGE_SPARK_RADIUS * CHARGE_SPARK_RADIUS
            );

            for (LivingEntity victim : victims) {
                victim.invulnerableTime = 0;
                victim.hurt(boss.damageSources().indirectMagic(boss, boss), damage);
                victim.invulnerableTime = 0;

                level.sendParticles(
                        ModParticles.ABYSSAL_SPARK.get(),
                        victim.getX(), victim.getY() + victim.getBbHeight() * 0.5D, victim.getZ(),
                        5, 0.45D, 0.55D, 0.45D, 0.22D
                );
            }
        }
    }

    private boolean isValidChargeVictim(InnocentAbyssEntity boss, LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isRemoved() || !candidate.isAttackable()) {
            return false;
        }
        if (candidate == boss || candidate instanceof InnocentAbyssEntity) {
            return false;
        }
        if (candidate instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        return boss.getHateManager().isValidCombatTarget(candidate);
    }

    @Override
    public void onStunTick(InnocentAbyssEntity boss, int stunTick, int maxStunTicks) {
        lockBossPosition(boss);
    }

    @Override
    public void stop(InnocentAbyssEntity boss) {
        this.lockedPos = null;
        boss.setDeltaMovement(Vec3.ZERO);
        boss.setAttackAnimation("");
    }

    private void lockBossPosition(InnocentAbyssEntity boss) {
        boss.setDeltaMovement(Vec3.ZERO);
        if (this.lockedPos != null) {
            boss.setPos(this.lockedPos.x, this.lockedPos.y, this.lockedPos.z);
        }
    }

    private void spawnImplosionBubble(ServerLevel level, InnocentAbyssEntity boss, int index) {
        Vec3 baseAnchor = (this.lockedPos != null ? this.lockedPos : boss.position())
                .add(0.0D, boss.getBbHeight() * IMPLOSION_SPAWN_HEIGHT_RATIO, 0.0D);

        double angle = this.baseAngleRad + (2.0D * Math.PI * index / BUBBLE_COUNT);
        double horizontalOffset = 6.5D;
        double verticalOffset = (index % 3) * 1.8D;

        Vec3 spawnPos = baseAnchor.add(
                Math.cos(angle) * horizontalOffset,
                verticalOffset,
                Math.sin(angle) * horizontalOffset
        );

        float pull = boss.isGamingMode() ? IMPLOSION_PULL_STRENGTH * 1.15F : IMPLOSION_PULL_STRENGTH;
        AbyssalImplosionBubbleEntity bubble = AbyssalImplosionBubbleEntity.createImplosionBubble(
                level, boss, spawnPos, IMPLOSION_MAX_RADIUS, pull
        );
        level.addFreshEntity(bubble);

        level.playSound(
                null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.HOSTILE,
                2.4F, 0.70F + index * 0.08F
        );
    }

    private void triggerFinalExplosion(ServerLevel level, InnocentAbyssEntity boss) {
        Vec3 explosionAnchor = (this.lockedPos != null ? this.lockedPos : boss.position())
                .add(0.0D, boss.getBbHeight() * EXPLOSION_SPAWN_HEIGHT_RATIO, 0.0D);

        float damage = boss.isGamingMode() ? EXPLOSION_BASE_DAMAGE * 1.25F : EXPLOSION_BASE_DAMAGE;
        AbyssalImplosionBubbleEntity explosionBubble = AbyssalImplosionBubbleEntity.createExplosionBubble(
                level, boss, explosionAnchor, EXPLOSION_MAX_RADIUS, damage
        );
        level.addFreshEntity(explosionBubble);

        level.playSound(
                null, explosionAnchor.x, explosionAnchor.y, explosionAnchor.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                6.0F, 0.50F
        );
        level.playSound(
                null, explosionAnchor.x, explosionAnchor.y, explosionAnchor.z,
                SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE,
                5.5F, 0.62F
        );

        level.sendParticles(
                ParticleTypes.EXPLOSION_EMITTER,
                explosionAnchor.x, explosionAnchor.y, explosionAnchor.z,
                6, 4.0D, 4.0D, 4.0D, 0.0D
        );
        level.sendParticles(
                ParticleTypes.FLASH,
                explosionAnchor.x, explosionAnchor.y, explosionAnchor.z,
                2, 0.5D, 0.5D, 0.5D, 0.0D
        );

        // 一点集中ではなく、密度を抑えた広い球状（半径 4m〜26m）にスパークを発生させる
        spawnSphericalSparkField(level, explosionAnchor, 140, 4.0D, 26.0D);
    }

    private void spawnSphericalSparkField(ServerLevel level, Vec3 center, int count, double minRadius, double maxRadius) {
        RandomSource random = level.getRandom();
        double goldenAngle = Math.PI * (3.0D - Math.sqrt(5.0D));
        double angleOffset = random.nextDouble() * Mth.TWO_PI;

        for (int i = 0; i < count; i++) {
            // フィボナッチ球面配置で全方位にムラなく・過密にならない間隔で配置
            double y = 1.0D - ((i + 0.5D) / (double) count) * 2.0D;
            double rAtY = Math.sqrt(Math.max(0.0D, 1.0D - y * y));
            double theta = goldenAngle * i + angleOffset;

            double dirX = Math.cos(theta) * rAtY;
            double dirY = y;
            double dirZ = Math.sin(theta) * rAtY;

            // 半径 minRadius〜maxRadius の球状ボリューム内に分散させる
            double radiusT = Math.cbrt(random.nextDouble());
            double spawnRadius = Mth.lerp(radiusT, minRadius, maxRadius);
            double outwardSpeed = 0.75D + random.nextDouble() * 1.15D;

            level.sendParticles(
                    ModParticles.ABYSSAL_SPARK.get(),
                    center.x + dirX * spawnRadius,
                    center.y + dirY * spawnRadius,
                    center.z + dirZ * spawnRadius,
                    0,
                    dirX * outwardSpeed,
                    dirY * outwardSpeed,
                    dirZ * outwardSpeed,
                    1.0D
            );
        }
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick >= TOTAL_TICKS;
    }
}