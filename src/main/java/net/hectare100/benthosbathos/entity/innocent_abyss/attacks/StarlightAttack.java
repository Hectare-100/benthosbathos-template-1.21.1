package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.StarlightProjectileEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class StarlightAttack implements BossAttackAction {
    private static final int TOTAL_SHOTS = 6;
    private static final int SUMMON_INTERVAL_TICKS = 6;
    private static final int DROP_START_TICK = 48;
    private static final int DROP_INTERVAL_TICKS = 20;

    // 通常6発の召喚空域（ボス中心・上空32マス・81x81）
    private static final double SKY_HEIGHT_ABOVE_BOSS = 32.0D;
    private static final double SKY_AREA_SIZE = 81.0D;

    // フィナーレ巨大星の召喚高度（頭上45マス）と超巨大スケール
    private static final double FINALE_HEIGHT_ABOVE_HEAD = 45.0D;
    private static final float FINALE_STAR_SCALE = 14.0F;

    private final List<LivingEntity> assignedTargets = new ArrayList<>(TOTAL_SHOTS);
    private final List<StarlightProjectileEntity> summonedStars = new ArrayList<>(TOTAL_SHOTS);
    private int starsSummoned = 0;
    private int starsLaunched = 0;

    private boolean finaleSummoned = false;
    @Nullable
    private StarlightProjectileEntity finaleStar = null;

    @Override
    public String getId() {
        return "starlight";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.STARLIGHT;
    }

    @Override
    public String getAnimationName() {
        return "attack_starlight";
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.starsSummoned = 0;
        this.starsLaunched = 0;
        this.summonedStars.clear();
        this.finaleSummoned = false;
        this.finaleStar = null;

        buildBiasedTargetList(boss, target);

        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE,
                10.0F, 0.65F
        );
        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE,
                10.0F, 1.25F
        );
        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE,
                10.0F, 1.50F
        );
    }

    private void buildBiasedTargetList(InnocentAbyssEntity boss, @Nullable LivingEntity fallbackTarget) {
        this.assignedTargets.clear();
        List<LivingEntity> rankedTargets = boss.getHateManager().getTargetsSortedByThreat();

        if (rankedTargets.isEmpty()) {
            if (fallbackTarget != null && fallbackTarget.isAlive()) {
                addRepeated(fallbackTarget, TOTAL_SHOTS);
            }
            return;
        }

        int count = rankedTargets.size();
        if (count == 1) {
            addRepeated(rankedTargets.get(0), TOTAL_SHOTS);
        } else if (count == 2) {
            addRepeated(rankedTargets.get(0), 4);
            addRepeated(rankedTargets.get(1), 2);
        } else if (count == 3) {
            addRepeated(rankedTargets.get(0), 3);
            addRepeated(rankedTargets.get(1), 2);
            addRepeated(rankedTargets.get(2), 1);
        } else {
            addRepeated(rankedTargets.get(0), 3);
            for (int i = 0; i < TOTAL_SHOTS - 3; i++) {
                this.assignedTargets.add(rankedTargets.get(1 + (i % (count - 1))));
            }
        }

        if (count > 1) {
            Collections.shuffle(this.assignedTargets);
        }
    }

    private void addRepeated(LivingEntity entity, int times) {
        for (int i = 0; i < times; i++) {
            this.assignedTargets.add(entity);
        }
    }

    @Nullable
    private LivingEntity resolveAliveTargetOrNearest(InnocentAbyssEntity boss, @Nullable LivingEntity preferred, @Nullable LivingEntity fallback) {
        if (preferred != null && preferred.isAlive() && !preferred.isRemoved()) {
            return preferred;
        }
        if (fallback != null && fallback.isAlive() && !fallback.isRemoved()) {
            return fallback;
        }
        AABB basinBox = boss.getBoundingBox().inflate(144.0D);
        List<LivingEntity> nearbyTargets = boss.level().getEntitiesOfClass(
                LivingEntity.class, basinBox,
                e -> boss.getHateManager().isValidCombatTarget(e)
        );
        return nearbyTargets.stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(boss)))
                .orElse(null);
    }

    @Override
    public void tick(InnocentAbyssEntity boss, @Nullable LivingEntity target, int tick) {
        LivingEntity activeLookTarget = resolveAliveTargetOrNearest(boss, target, null);
        if (activeLookTarget != null) {
            boss.getLookControl().setLookAt(activeLookTarget, 25.0F, 25.0F);
        }
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.65D));

        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        // 1. 通常6発の召喚フェーズ
        if (this.starsSummoned < TOTAL_SHOTS && tick % SUMMON_INTERVAL_TICKS == 0) {
            LivingEntity preferred = this.starsSummoned < this.assignedTargets.size()
                    ? this.assignedTargets.get(this.starsSummoned)
                    : null;
            LivingEntity resolvedTarget = resolveAliveTargetOrNearest(boss, preferred, activeLookTarget);

            StarlightProjectileEntity star = summonHoveringStar(serverLevel, boss, resolvedTarget, this.starsSummoned);
            this.summonedStars.add(star);
            this.starsSummoned++;
        }

        // 2. 通常6発の1秒おき直線落下フェーズ
        if (tick >= DROP_START_TICK && this.starsLaunched < this.summonedStars.size()) {
            int dropElapsed = tick - DROP_START_TICK;
            if (dropElapsed % DROP_INTERVAL_TICKS == 0) {
                StarlightProjectileEntity star = this.summonedStars.get(this.starsLaunched);
                if (!star.hasFinishedDescent()) {
                    LivingEntity fallback = resolveAliveTargetOrNearest(boss, activeLookTarget, null);
                    star.launchStraightAtTarget(fallback);
                }
                this.starsLaunched++;
            }
        }

        // 3. 6発すべてが撃ち終わり、完全に落ちきった後にフィナーレ巨大星を頭上45マスへ召喚
        if (!this.finaleSummoned && areAllInitialStarsFinished()) {
            this.finaleSummoned = true;
            this.finaleStar = summonFinaleGiantStar(serverLevel, boss);
        }
    }

    private boolean areAllInitialStarsFinished() {
        if (this.starsLaunched < TOTAL_SHOTS || this.summonedStars.size() < TOTAL_SHOTS) {
            return false;
        }
        for (StarlightProjectileEntity star : this.summonedStars) {
            if (!star.hasFinishedDescent()) {
                return false;
            }
        }
        return true;
    }

    private StarlightProjectileEntity summonHoveringStar(ServerLevel level, InnocentAbyssEntity boss,
                                                         @Nullable LivingEntity assignedTarget, int index) {
        RandomSource rand = boss.getRandom();

        double skyY = boss.getBoundingBox().maxY + SKY_HEIGHT_ABOVE_BOSS;
        double offsetX = (rand.nextDouble() - 0.5D) * SKY_AREA_SIZE;
        double offsetZ = (rand.nextDouble() - 0.5D) * SKY_AREA_SIZE;

        Vec3 spawnPos = new Vec3(boss.getX() + offsetX, skyY, boss.getZ() + offsetZ);

        Vec3 fallbackDir;
        if (assignedTarget != null && assignedTarget.isAlive()) {
            Vec3 targetPos = assignedTarget.position().add(0.0D, assignedTarget.getBbHeight() * 0.35D, 0.0D);
            Vec3 toTarget = targetPos.subtract(spawnPos);
            fallbackDir = toTarget.lengthSqr() > 1.0E-4D ? toTarget.normalize() : new Vec3(0.0D, -1.0D, 0.0D);
        } else {
            fallbackDir = new Vec3(0.0D, -1.0D, 0.0D);
        }

        float orbScale = 4.0F + rand.nextFloat() * 1.0F;
        double fiveTimesSpeed = 2.90D + rand.nextDouble() * 0.90D;

        StarlightProjectileEntity orb = new StarlightProjectileEntity(
                level, boss, assignedTarget, fallbackDir, fiveTimesSpeed, orbScale, false
        );
        orb.setPos(spawnPos.x, spawnPos.y - orb.getBbHeight() * 0.5D, spawnPos.z);
        level.addFreshEntity(orb);

        level.playSound(
                null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE,
                4.5F, 0.80F + index * 0.12F
        );
        return orb;
    }

    /**
     * フィナーレ：無垢なる深淵の頭上45マスに超巨大な星を召喚（3秒後に低速・定速で降下）
     */
    private StarlightProjectileEntity summonFinaleGiantStar(ServerLevel level, InnocentAbyssEntity boss) {
        double finaleY = boss.getBoundingBox().maxY + FINALE_HEIGHT_ABOVE_HEAD;
        Vec3 spawnPos = new Vec3(boss.getX(), finaleY, boss.getZ());

        StarlightProjectileEntity giantStar = new StarlightProjectileEntity(
                level, boss, null,
                new Vec3(0.0D, -1.0D, 0.0D),
                StarlightProjectileEntity.FINALE_DESCENT_SPEED,
                FINALE_STAR_SCALE,
                true
        );
        giantStar.setPos(spawnPos.x, spawnPos.y - giantStar.getBbHeight() * 0.5D, spawnPos.z);
        level.addFreshEntity(giantStar);

        // フィナーレ星出現の重厚な予兆音
        level.playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.END_PORTAL_SPAWN, SoundSource.HOSTILE,
                10.0F, 0.75F
        );
        level.playSound(
                null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE,
                10.0F, 0.60F
        );

        return giantStar;
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        // 1. まず通常6発がすべて撃ち終わり、落ちきるまでは終わらない
        if (!areAllInitialStarsFinished()) {
            return false;
        }
        // 2. フィナーレ巨大星が召喚され、着弾（および多段階バースト）を終えるまで次の攻撃を行わない
        if (!this.finaleSummoned || this.finaleStar == null) {
            return false;
        }
        return this.finaleStar.hasFinishedDescent();
    }
}