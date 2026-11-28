package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.ToxicAbyssBubbleEntity;
import net.hectare100.benthosbathos.entity.innocent_abyss.attacks.AbyssalCrescentSlashAttack;
import net.hectare100.benthosbathos.entity.innocent_abyss.attacks.BossAttackAction;
import net.hectare100.benthosbathos.entity.innocent_abyss.attacks.StarlightAttack;
import net.hectare100.benthosbathos.entity.innocent_abyss.attacks.ToxicBubbleBarrageAttack;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public class InnocentAbyssCombatGoal extends Goal {
    private static final double STRAFE_SPEED = 0.045D;
    private static final double MAX_HOME_RADIUS = 10.0D;
    private static final double MAX_ENGAGE_DISTANCE_FROM_HOME = 144.0D;

    private static final int REALIGN_INTERVAL_TICKS = 240;
    private static final int REALIGN_DURATION_TICKS = 50;
    // スターライト終了後、最低8秒（160 tick）は連続でスターライトを使わない
    private static final int STARLIGHT_REUSE_COOLDOWN = 160;

    private final InnocentAbyssEntity boss;
    private final List<BossAttackAction> actions = new ArrayList<>();

    @Nullable
    private BossAttackAction currentAction = null;
    private int actionTick = 0;
    private int globalCooldown = 30;
    private int starlightCooldown = 0;

    private int realignCooldown = REALIGN_INTERVAL_TICKS;
    private int realignTimer = 0;

    public InnocentAbyssCombatGoal(InnocentAbyssEntity boss) {
        this.boss = boss;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        registerAttacks();
    }

    private void registerAttacks() {
        this.actions.add(new AbyssalCrescentSlashAttack());
        this.actions.add(new ToxicBubbleBarrageAttack());
        this.actions.add(new StarlightAttack());
    }

    @Override
    public boolean canUse() {
        if (this.boss.isSpawning()) {
            return false;
        }
        if (this.currentAction != null) {
            return true;
        }
        LivingEntity target = this.boss.getTarget();
        if (target != null && target.isAlive()) {
            if (target.distanceToSqr(this.boss.getHomePosition()) > MAX_ENGAGE_DISTANCE_FROM_HOME * MAX_ENGAGE_DISTANCE_FROM_HOME) {
                this.boss.setTarget(null);
                return isFarFromHome();
            }
            return true;
        }
        return isFarFromHome();
    }

    @Override
    public boolean canContinueToUse() {
        if (this.boss.isSpawning()) {
            return false;
        }
        if (this.currentAction != null) {
            return true;
        }
        LivingEntity target = this.boss.getTarget();
        if (target != null && target.isAlive()) {
            if (target.distanceToSqr(this.boss.getHomePosition()) > MAX_ENGAGE_DISTANCE_FROM_HOME * MAX_ENGAGE_DISTANCE_FROM_HOME) {
                this.boss.setTarget(null);
                return true;
            }
            return true;
        }
        return isFarFromHome();
    }

    private boolean isFarFromHome() {
        return this.boss.position().distanceToSqr(this.boss.getHomePosition()) > 0.25D;
    }

    @Override
    public void stop() {
        if (this.currentAction != null) {
            this.currentAction.stop(this.boss);
            this.currentAction = null;
        }
        this.actionTick = 0;
        this.realignTimer = 0;
        this.boss.setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public void tick() {
        this.boss.getHateManager().tick(this.currentAction != null);

        if (this.starlightCooldown > 0) {
            this.starlightCooldown--;
        }

        LivingEntity target = this.boss.getTarget();

        // 1. 攻撃アクション実行中の場合（完了するまで他の攻撃は一切抽選しない）
        if (this.currentAction != null) {
            if (target == null || !target.isAlive()) {
                this.boss.getHateManager().reevaluateTarget();
                target = this.boss.getTarget();

                if ((target == null || !target.isAlive()) && !(this.currentAction instanceof StarlightAttack)) {
                    this.currentAction.stop(this.boss);
                    this.currentAction = null;
                    this.actionTick = 0;
                    return;
                }
            }

            this.currentAction.tick(this.boss, target, this.actionTick);
            this.actionTick++;

            if (this.currentAction.isFinished(this.boss, this.actionTick)) {
                if (this.currentAction instanceof StarlightAttack) {
                    this.starlightCooldown = STARLIGHT_REUSE_COOLDOWN;
                }
                this.currentAction.stop(this.boss);
                this.currentAction = null;
                this.actionTick = 0;
                this.globalCooldown = computeNextCooldown();
                this.boss.getHateManager().onAttackFinished();
            }
            return;
        }

        // 2. ターゲット不在時：静かにスポーン水平定位置へ戻る
        if (target == null || !target.isAlive()) {
            moveAndAlignToHome(null);
            return;
        }

        // 3. 定期的な水平定位置への位置合わせフェーズ
        if (this.realignTimer > 0) {
            this.realignTimer--;
            moveAndAlignToHome(target);
            return;
        }

        if (this.realignCooldown > 0) {
            this.realignCooldown--;
        } else {
            this.realignTimer = REALIGN_DURATION_TICKS;
            this.realignCooldown = REALIGN_INTERVAL_TICKS;
            return;
        }

        // 4. 通常戦闘待機：定位置周辺に留まりつつゆっくり旋回
        this.boss.getLookControl().setLookAt(target, 20.0F, 20.0F);
        hoverNearHomeWithTarget(target);

        if (this.globalCooldown > 0) {
            this.globalCooldown--;
            return;
        }

        // 5. クールダウン明け：使用可能な技を抽選
        BossAttackAction chosen = selectNextAction(target);
        if (chosen != null) {
            this.currentAction = chosen;
            this.actionTick = 0;
            this.boss.setAttackAnimation(chosen.getAnimationName());
            chosen.start(this.boss, target);
        } else {
            this.globalCooldown = 10;
        }
    }

    private void moveAndAlignToHome(@Nullable LivingEntity target) {
        Vec3 home = this.boss.getHomePosition();
        Vec3 pos = this.boss.position();
        Vec3 diff = home.subtract(pos);

        double vx = Mth.clamp(diff.x * 0.12D, -0.30D, 0.30D);
        double vy = Mth.clamp(diff.y * 0.12D, -0.25D, 0.25D);
        double vz = Mth.clamp(diff.z * 0.12D, -0.30D, 0.30D);

        Vec3 desiredVel = new Vec3(vx, vy, vz);
        this.boss.setDeltaMovement(this.boss.getDeltaMovement().scale(0.75D).add(desiredVel.scale(0.25D)));

        if (target != null) {
            this.boss.getLookControl().setLookAt(target.getX(), this.boss.getEyeY(), target.getZ(), 20.0F, 20.0F);
        } else {
            this.boss.setXRot(0.0F);
            this.boss.setYRot(Mth.rotLerp(0.15F, this.boss.getYRot(), this.boss.getHomeYaw()));
            this.boss.yHeadRot = this.boss.getYRot();
            this.boss.yBodyRot = this.boss.getYRot();
        }
    }

    private void hoverNearHomeWithTarget(LivingEntity target) {
        Vec3 bossPos = this.boss.position();
        Vec3 homePos = this.boss.getHomePosition();
        Vec3 targetPos = target.position();

        Vec3 toHome = homePos.subtract(bossPos);
        double homeHorizDist = Math.sqrt(toHome.x * toHome.x + toHome.z * toHome.z);
        double homePullStrength = homeHorizDist > MAX_HOME_RADIUS ? 0.16D : 0.05D;
        Vec3 homePullVel = new Vec3(
                Mth.clamp(toHome.x * homePullStrength, -0.28D, 0.28D),
                Mth.clamp(toHome.y * 0.10D, -0.20D, 0.20D),
                Mth.clamp(toHome.z * homePullStrength, -0.28D, 0.28D)
        );

        double dx = bossPos.x - targetPos.x;
        double dz = bossPos.z - targetPos.z;
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        Vec3 radialDir = horizDist > 0.001D
                ? new Vec3(dx / horizDist, 0.0D, dz / horizDist)
                : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 strafeDir = new Vec3(-radialDir.z, 0.0D, radialDir.x);

        double pushAway = horizDist < 5.0D ? (5.0D - horizDist) * 0.04D : 0.0D;

        Vec3 desiredVel = homePullVel
                .add(strafeDir.scale(STRAFE_SPEED))
                .add(radialDir.scale(pushAway));

        Vec3 currentVel = this.boss.getDeltaMovement();
        this.boss.setDeltaMovement(currentVel.scale(0.75D).add(desiredVel.scale(0.25D)));
    }

    @Nullable
    private BossAttackAction selectNextAction(LivingEntity target) {
        double distSqr = this.boss.distanceToSqr(target);
        List<BossAttackAction> candidates = new ArrayList<>();

        for (BossAttackAction action : this.actions) {
            if (action instanceof StarlightAttack && this.starlightCooldown > 0) {
                continue;
            }
            if (action.canUse(this.boss, target, distSqr)) {
                candidates.add(action);
            }
        }

        if (candidates.isEmpty()) {
            return null;
        }

        BossAttackAction firstPick = rollWeightedAction(candidates, target, distSqr);
        if (firstPick instanceof ToxicBubbleBarrageAttack && candidates.size() > 1 && hasRemainingOwnBubbles()) {
            candidates.remove(firstPick);
            BossAttackAction rerolled = rollWeightedAction(candidates, target, distSqr);
            if (rerolled != null) {
                return rerolled;
            }
        }
        return firstPick;
    }

    @Nullable
    private BossAttackAction rollWeightedAction(List<BossAttackAction> pool, LivingEntity target, double distSqr) {
        int totalWeight = 0;
        for (BossAttackAction action : pool) {
            totalWeight += Math.max(1, action.getWeight(this.boss, target, distSqr));
        }
        if (totalWeight <= 0) {
            return null;
        }

        int roll = this.boss.getRandom().nextInt(totalWeight);
        int cumulative = 0;
        for (BossAttackAction candidate : pool) {
            cumulative += Math.max(1, candidate.getWeight(this.boss, target, distSqr));
            if (roll < cumulative) {
                return candidate;
            }
        }
        return pool.get(0);
    }

    private boolean hasRemainingOwnBubbles() {
        AABB searchBox = this.boss.getBoundingBox().inflate(128.0D);
        List<ToxicAbyssBubbleEntity> remainingBubbles = this.boss.level().getEntitiesOfClass(
                ToxicAbyssBubbleEntity.class,
                searchBox,
                bubble -> bubble.isAlive() && bubble.getOwner() == this.boss
        );
        return !remainingBubbles.isEmpty();
    }

    private int computeNextCooldown() {
        float hpRatio = this.boss.getHpRatio();
        int baseTicks = 25 + Math.round(hpRatio * 25.0F);
        if (this.boss.isGamingMode()) {
            baseTicks = Math.max(15, Math.round(baseTicks * 0.75F));
        }
        return baseTicks;
    }
}