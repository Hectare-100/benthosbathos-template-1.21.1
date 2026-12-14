package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class InnocentAbyssHateManager {
    private static final double BASIN_RANGE = 144.0D;
    private static final double BASIN_RANGE_SQR = BASIN_RANGE * BASIN_RANGE;
    private static final long TARGET_CACHE_INTERVAL_TICKS = 10L;

    private final InnocentAbyssEntity boss;
    private final Map<UUID, Float> threatMap = new HashMap<>();

    @Nullable
    private UUID lastFocusedTargetId = null;
    private int consecutiveFocusCount = 0;
    private int nextReevaluateTicks = 60;

    private List<LivingEntity> cachedBasinTargets = Collections.emptyList();
    private long lastCacheGameTime = -100L;

    public InnocentAbyssHateManager(InnocentAbyssEntity boss) {
        this.boss = boss;
    }

    public boolean isValidCombatTarget(@Nullable LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.isRemoved() || entity == this.boss) {
            return false;
        }
        if (entity instanceof InnocentAbyssEntity || this.boss.isAlliedTo(entity)) {
            return false;
        }
        if (entity instanceof Player player) {
            return !player.isSpectator() && !player.isCreative();
        }
        return entity instanceof Enemy || entity.getType().getCategory() == MobCategory.MONSTER;
    }

    public void addThreat(@Nullable LivingEntity attacker, float amount) {
        if (isValidCombatTarget(attacker)) {
            UUID id = attacker.getUUID();
            float current = this.threatMap.getOrDefault(id, 0.0F);
            float added = Mth.clamp(amount, 2.0F, 60.0F);
            this.threatMap.put(id, Math.min(250.0F, current + added));
        }
    }

    public void tick(boolean isAttacking) {
        if (!(this.boss.level() instanceof ServerLevel)) {
            return;
        }

        if (this.boss.tickCount % 20 == 0 && !this.threatMap.isEmpty()) {
            this.threatMap.replaceAll((uuid, val) -> val * 0.88F - 1.5F);
            this.threatMap.entrySet().removeIf(entry -> entry.getValue() <= 0.5F);
        }

        if (isAttacking) {
            return;
        }

        this.nextReevaluateTicks--;
        if (this.nextReevaluateTicks <= 0) {
            reevaluateTarget();
            scheduleNextEvaluation();
        }
    }

    public void onAttackFinished() {
        if (this.boss.getRandom().nextFloat() < 0.50F) {
            reevaluateTarget();
            scheduleNextEvaluation();
        }
    }

    private void scheduleNextEvaluation() {
        this.nextReevaluateTicks = 50 + this.boss.getRandom().nextInt(81);
    }

    public List<LivingEntity> getTargetsSortedByThreat() {
        List<LivingEntity> targets = new ArrayList<>(getCachedValidTargetsInBasin());
        LivingEntity currentTarget = this.boss.getTarget();

        targets.sort((a, b) -> {
            float threatA = this.threatMap.getOrDefault(a.getUUID(), 0.0F) + (a == currentTarget ? 5.0F : 0.0F);
            float threatB = this.threatMap.getOrDefault(b.getUUID(), 0.0F) + (b == currentTarget ? 5.0F : 0.0F);
            return Float.compare(threatB, threatA);
        });
        return targets;
    }

    public List<Player> getPlayersSortedByThreat() {
        List<Player> players = new ArrayList<>();
        for (LivingEntity target : getTargetsSortedByThreat()) {
            if (target instanceof Player player) {
                players.add(player);
            }
        }
        return players;
    }

    public void reevaluateTarget() {
        List<LivingEntity> candidates = getCachedValidTargetsInBasin();
        if (candidates.isEmpty()) {
            this.boss.setTarget(null);
            this.lastFocusedTargetId = null;
            this.consecutiveFocusCount = 0;
            return;
        }

        if (candidates.size() == 1) {
            LivingEntity sole = candidates.get(0);
            this.boss.setTarget(sole);
            updateFocusHistory(sole.getUUID());
            return;
        }

        RandomSource rand = this.boss.getRandom();
        Vec3 home = this.boss.getHomePosition();

        if (this.lastFocusedTargetId != null && rand.nextFloat() < 0.30F) {
            List<LivingEntity> others = new ArrayList<>();
            for (LivingEntity e : candidates) {
                if (!e.getUUID().equals(this.lastFocusedTargetId)) {
                    others.add(e);
                }
            }
            if (!others.isEmpty()) {
                LivingEntity whimsicalPick = others.get(rand.nextInt(others.size()));
                this.boss.setTarget(whimsicalPick);
                updateFocusHistory(whimsicalPick.getUUID());
                return;
            }
        }

        double totalWeight = 0.0D;
        double[] weights = new double[candidates.size()];

        for (int i = 0; i < candidates.size(); i++) {
            LivingEntity candidate = candidates.get(i);
            UUID id = candidate.getUUID();

            float accumulatedThreat = this.threatMap.getOrDefault(id, 0.0F);
            double dist = Math.sqrt(candidate.distanceToSqr(home));
            double proximityBonus = Mth.clamp((BASIN_RANGE - dist) / BASIN_RANGE, 0.0D, 1.0D) * 20.0D;
            double jitter = 5.0D + rand.nextDouble() * 20.0D;

            double weight = 25.0D + accumulatedThreat + proximityBonus + jitter;

            if (id.equals(this.lastFocusedTargetId)) {
                double fatigue = Math.pow(0.55D, Math.min(4, this.consecutiveFocusCount));
                weight *= fatigue;
            }

            weights[i] = Math.max(1.0D, weight);
            totalWeight += weights[i];
        }

        double roll = rand.nextDouble() * totalWeight;
        double cumulative = 0.0D;
        LivingEntity chosen = candidates.get(0);
        for (int i = 0; i < candidates.size(); i++) {
            cumulative += weights[i];
            if (roll < cumulative) {
                chosen = candidates.get(i);
                break;
            }
        }

        this.boss.setTarget(chosen);
        updateFocusHistory(chosen.getUUID());
    }

    private void updateFocusHistory(UUID chosenId) {
        if (chosenId.equals(this.lastFocusedTargetId)) {
            this.consecutiveFocusCount++;
        } else {
            this.lastFocusedTargetId = chosenId;
            this.consecutiveFocusCount = 1;
        }
    }

    private List<LivingEntity> getCachedValidTargetsInBasin() {
        long now = this.boss.level().getGameTime();
        if (now - this.lastCacheGameTime >= TARGET_CACHE_INTERVAL_TICKS) {
            Vec3 home = this.boss.getHomePosition();
            AABB basinBox = new AABB(home, home).inflate(BASIN_RANGE);
            this.cachedBasinTargets = this.boss.level().getEntitiesOfClass(
                    LivingEntity.class, basinBox,
                    e -> isValidCombatTarget(e) && e.distanceToSqr(home) <= BASIN_RANGE_SQR
            );
            this.lastCacheGameTime = now;
        } else {
            // キャッシュ期間中は死亡・消滅した個体だけ軽量フィルタで除外
            this.cachedBasinTargets.removeIf(e -> !isValidCombatTarget(e));
        }
        return this.cachedBasinTargets;
    }
}