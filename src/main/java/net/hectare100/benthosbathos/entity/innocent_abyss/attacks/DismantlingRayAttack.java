package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.DismantlingRayEntity;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class DismantlingRayAttack implements BossAttackAction {
    private static final int TOTAL_RAYS = 13;

    // 1. 召喚フェーズ：0.3秒（6 tick）おきに1個ずつ空中展開（0, 6, 12, ..., 72 tick）
    private static final int SUMMON_INTERVAL_TICKS = 6;
    // 13個目が開ききった後（72 + 12 = 84 tick目）から順次チャージ＆立体展開フェーズへ移行
    private static final int FIRE_SEQUENCE_START_TICK =
            (TOTAL_RAYS - 1) * SUMMON_INTERVAL_TICKS + DismantlingRayEntity.DEPLOY_ANIM_TICKS;
    // 2. 順次発動フェーズ：0.5秒（10 tick）おきに次々と標的ロック＆3秒チャージ・立体展開を開始
    private static final int FIRE_TRIGGER_INTERVAL_TICKS = 10;

    // 標的基準の半球配置パラメータ（3次元距離 75m 固定・高度 +32m 以上・魔法陣同士の最小間隔 26m）
    private static final double FIXED_HEMISPHERE_RADIUS = 75.0D;
    private static final double MIN_SKY_OFFSET_Y = 32.0D;
    private static final double MIN_SPACING_BETWEEN_CIRCLES = 26.0D;
    private static final int MAX_PLACEMENT_CANDIDATES = 48;

    private final List<LivingEntity> assignedTargets = new ArrayList<>(TOTAL_RAYS);
    private final List<DismantlingRayEntity> summonedRays = new ArrayList<>(TOTAL_RAYS);
    private final List<Vec3> placedPositions = new ArrayList<>(TOTAL_RAYS);
    private int raysSummoned = 0;
    private int raysTriggered = 0;

    @Override
    public String getId() {
        return "dismantling_ray";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.DISMANTLING_RAY;
    }

    @Override
    public String getAnimationName() {
        return "attack_dismantling_ray";
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.raysSummoned = 0;
        this.raysTriggered = 0;
        this.summonedRays.clear();
        this.placedPositions.clear();
        buildHateDistributedTargets(boss, target);

        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.ILLUSIONER_PREPARE_MIRROR, SoundSource.HOSTILE,
                10.0F, 0.65F
        );
    }

    private void buildHateDistributedTargets(InnocentAbyssEntity boss, @Nullable LivingEntity fallbackTarget) {
        this.assignedTargets.clear();
        List<LivingEntity> ranked = boss.getHateManager().getTargetsSortedByThreat();

        if (ranked.isEmpty()) {
            if (fallbackTarget != null && fallbackTarget.isAlive()) {
                addRepeated(fallbackTarget, TOTAL_RAYS);
            }
            return;
        }

        int count = ranked.size();
        if (count == 1) {
            addRepeated(ranked.get(0), TOTAL_RAYS);
        } else if (count == 2) {
            addRepeated(ranked.get(0), 8);
            addRepeated(ranked.get(1), 5);
        } else if (count == 3) {
            addRepeated(ranked.get(0), 6);
            addRepeated(ranked.get(1), 4);
            addRepeated(ranked.get(2), 3);
        } else {
            addRepeated(ranked.get(0), 5);
            for (int i = 0; i < TOTAL_RAYS - 5; i++) {
                this.assignedTargets.add(ranked.get(1 + (i % (count - 1))));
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
    private LivingEntity resolveTarget(InnocentAbyssEntity boss, @Nullable LivingEntity preferred, @Nullable LivingEntity fallback) {
        if (preferred != null && preferred.isAlive() && !preferred.isRemoved()) {
            return preferred;
        }
        if (fallback != null && fallback.isAlive() && !fallback.isRemoved()) {
            return fallback;
        }
        AABB basinBox = boss.getBoundingBox().inflate(144.0D);
        List<LivingEntity> candidates = boss.level().getEntitiesOfClass(
                LivingEntity.class, basinBox,
                e -> boss.getHateManager().isValidCombatTarget(e)
        );
        return candidates.stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(boss)))
                .orElse(null);
    }

    @Override
    public void tick(InnocentAbyssEntity boss, @Nullable LivingEntity target, int tick) {
        LivingEntity lookTarget = resolveTarget(boss, target, null);
        if (lookTarget != null) {
            boss.getLookControl().setLookAt(lookTarget, 25.0F, 25.0F);
        }
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.65D));

        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        // 1. 展開フェーズ：0.3秒（6 tick）おきに大きな魔法の音をとどろかせながら空中へ魔法陣を召喚
        if (this.raysSummoned < TOTAL_RAYS && tick % SUMMON_INTERVAL_TICKS == 0) {
            LivingEntity preferred = this.raysSummoned < this.assignedTargets.size()
                    ? this.assignedTargets.get(this.raysSummoned)
                    : null;
            LivingEntity assigned = resolveTarget(boss, preferred, lookTarget);

            DismantlingRayEntity ray = summonMagicCircleRay(serverLevel, boss, assigned, this.raysSummoned);
            this.summonedRays.add(ray);
            this.raysSummoned++;
        }

        // 2. 一斉形成後の順次発動フェーズ：次々と3秒チャージ＆立体展開・照射シークエンスへ移行
        if (tick >= FIRE_SEQUENCE_START_TICK && this.raysTriggered < this.summonedRays.size()) {
            int fireElapsed = tick - FIRE_SEQUENCE_START_TICK;
            if (fireElapsed % FIRE_TRIGGER_INTERVAL_TICKS == 0) {
                DismantlingRayEntity ray = this.summonedRays.get(this.raysTriggered);
                if (!ray.isFinished()) {
                    LivingEntity fallback = resolveTarget(boss, lookTarget, null);
                    ray.triggerLockAndFire(fallback);
                }
                this.raysTriggered++;
            }
        }
    }

    private DismantlingRayEntity summonMagicCircleRay(ServerLevel level, InnocentAbyssEntity boss,
                                                      @Nullable LivingEntity assignedTarget, int index) {
        Vec3 anchorPos = (assignedTarget != null && assignedTarget.isAlive())
                ? assignedTarget.position()
                : boss.position();

        Vec3 spawnPos = findSpacedHemispherePosition(boss.getRandom(), anchorPos);
        this.placedPositions.add(spawnPos);

        Vec3 initialDir;
        if (assignedTarget != null && assignedTarget.isAlive()) {
            Vec3 aimPos = assignedTarget.position().add(0.0D, 0.25D, 0.0D);
            Vec3 diff = aimPos.subtract(spawnPos);
            initialDir = diff.lengthSqr() > 1.0E-4D ? diff.normalize() : new Vec3(0.0D, -1.0D, 0.0D);
        } else {
            initialDir = new Vec3(0.0D, -1.0D, 0.0D);
        }

        DismantlingRayEntity ray = new DismantlingRayEntity(level, boss, assignedTarget, initialDir);
        ray.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        level.addFreshEntity(ray);

        // 0.3秒おきにとどろく大きな魔法陣形成音（75m上空から地上に届く音量）
        float pitchStep = 0.85F + (index * 0.04F);
        level.playSound(
                null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE,
                8.5F, pitchStep
        );
        level.playSound(
                null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE,
                8.5F, 0.60F + (index % 4) * 0.06F
        );

        return ray;
    }

    private Vec3 findSpacedHemispherePosition(RandomSource rand, Vec3 anchorPos) {
        double minSinPhi = Mth.clamp(MIN_SKY_OFFSET_Y / FIXED_HEMISPHERE_RADIUS, 0.0D, 1.0D);
        double minDistSqr = MIN_SPACING_BETWEEN_CIRCLES * MIN_SPACING_BETWEEN_CIRCLES;

        Vec3 bestPos = null;
        double bestNearestDistSqr = -1.0D;

        for (int attempt = 0; attempt < MAX_PLACEMENT_CANDIDATES; attempt++) {
            double azimuth = rand.nextDouble() * Mth.TWO_PI;
            double sinPhi = Mth.lerp(rand.nextDouble(), minSinPhi, 1.0D);
            double cosPhi = Math.sqrt(Math.max(0.0D, 1.0D - sinPhi * sinPhi));

            double horiz = FIXED_HEMISPHERE_RADIUS * cosPhi;
            double offsetY = FIXED_HEMISPHERE_RADIUS * sinPhi;

            Vec3 candidate = new Vec3(
                    anchorPos.x + Math.cos(azimuth) * horiz,
                    anchorPos.y + offsetY,
                    anchorPos.z + Math.sin(azimuth) * horiz
            );

            if (this.placedPositions.isEmpty()) {
                return candidate;
            }

            double nearestSqr = Double.MAX_VALUE;
            for (Vec3 existing : this.placedPositions) {
                double dSqr = candidate.distanceToSqr(existing);
                if (dSqr < nearestSqr) {
                    nearestSqr = dSqr;
                }
            }

            if (nearestSqr >= minDistSqr) {
                return candidate;
            }

            if (nearestSqr > bestNearestDistSqr) {
                bestNearestDistSqr = nearestSqr;
                bestPos = candidate;
            }
        }

        return bestPos != null ? bestPos : anchorPos.add(0.0D, FIXED_HEMISPHERE_RADIUS, 0.0D);
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        if (this.raysTriggered < TOTAL_RAYS) {
            return false;
        }
        for (DismantlingRayEntity ray : this.summonedRays) {
            if (!ray.isFinished()) {
                return false;
            }
        }
        return true;
    }
}