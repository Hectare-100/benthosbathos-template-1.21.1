package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.ToxicAbyssBubbleEntity;
import net.hectare100.benthosbathos.entity.innocent_abyss.attacks.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class InnocentAbyssCombatGoal extends Goal {
    private enum CombatPhase {
        IDLE,
        TELEGRAPH,
        EXECUTING,
        STUN
    }

    private static final double STRAFE_SPEED = 0.045D;
    private static final double MAX_HOME_RADIUS = 10.0D;
    private static final double MAX_ENGAGE_DISTANCE_FROM_HOME = 144.0D;
    private static final double ANNOUNCE_RADIUS = 144.0D;

    private static final int REALIGN_INTERVAL_TICKS = 240;
    private static final int REALIGN_DURATION_TICKS = 50;

    private final InnocentAbyssEntity boss;
    private final List<BossAttackAction> actions = new ArrayList<>();
    private final Map<String, Integer> actionCooldowns = new HashMap<>();

    private CombatPhase phase = CombatPhase.IDLE;
    @Nullable
    private BossAttackAction currentAction = null;
    @Nullable
    private String lastActionId = null;

    private int phaseTick = 0;
    private int currentTelegraphDuration = 0;
    private int currentStunDuration = 0;
    private int idleCheckDelay = 20;

    private int realignCooldown = REALIGN_INTERVAL_TICKS;
    private int realignTimer = 0;

    public InnocentAbyssCombatGoal(InnocentAbyssEntity boss) {
        this.boss = boss;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        registerAttacks();
    }

    //技

    private void registerAttacks() {
        this.actions.addAll(createAllAttacks());
    }

    /**
     * ボスの全攻撃アクションを生成する共通ファクトリ（デバッグアイテムもここから自動取得する）
     */
    public static List<BossAttackAction> createAllAttacks() {
        List<BossAttackAction> list = new ArrayList<>();
        list.add(new AbyssalCrescentSlashAttack());
        list.add(new ToxicBubbleBarrageAttack());
        list.add(new StarlightAttack());
        list.add(new AbyssalImplosionCollapseAttack());
        list.add(new DismantlingRayAttack());
        list.add(new ChainCollapseAttack());
        list.add(new SubterraneanBlastAttack());
        return list;
    }

    public static List<String> getRegisteredAttackIds() {
        return createAllAttacks().stream()
                .map(BossAttackAction::getId)
                .toList();
    }

    @Override
    public boolean canUse() {
        if (this.boss.isSpawning()) {
            return false;
        }
        if (this.phase != CombatPhase.IDLE) {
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
        if (this.phase != CombatPhase.IDLE) {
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
        this.phase = CombatPhase.IDLE;
        this.phaseTick = 0;
        this.realignTimer = 0;
        this.boss.setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public void tick() {
        tickActionCooldowns();
        this.boss.getHateManager().tick(this.phase != CombatPhase.IDLE);

        LivingEntity target = this.boss.getTarget();

        switch (this.phase) {
            case TELEGRAPH -> {
                tickTelegraphPhase(target);
                return;
            }
            case EXECUTING -> {
                tickExecutingPhase(target);
                return;
            }
            case STUN -> {
                tickStunPhase();
                return;
            }
            case IDLE -> {
            }
        }

        if (target == null || !target.isAlive()) {
            moveAndAlignToHome(null);
            return;
        }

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

        this.boss.getLookControl().setLookAt(target, 20.0F, 20.0F);
        hoverNearHomeWithTarget(target);

        if (this.idleCheckDelay > 0) {
            this.idleCheckDelay--;
            return;
        }

        BossAttackAction chosen = selectNextAction(target);
        if (chosen != null) {
            beginTelegraph(chosen, target);
        } else {
            this.idleCheckDelay = 10;
        }
    }

    private void beginTelegraph(BossAttackAction action, LivingEntity target) {
        this.currentAction = action;
        this.lastActionId = action.getId();
        this.phase = CombatPhase.TELEGRAPH;
        this.phaseTick = 0;
        this.currentTelegraphDuration = Math.max(1, action.getTelegraphTicks(this.boss));

        announceTelegraphToNearbyPlayers(action);

        this.boss.level().playSound(
                null, this.boss.getX(), this.boss.getY(), this.boss.getZ(),
                SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.HOSTILE,
                4.0F, 0.75F
        );

        action.onTelegraphStart(this.boss, target);
    }

    private void announceTelegraphToNearbyPlayers(BossAttackAction action) {
        if (!(this.boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        Component bossName = this.boss.getDisplayName().copy().withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD);
        Component attackName = action.getDisplayName().copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        Component message = Component.translatable("message.benthosbathos.boss_preparing", bossName, attackName)
                .withStyle(ChatFormatting.GRAY);

        AABB area = this.boss.getBoundingBox().inflate(ANNOUNCE_RADIUS);
        List<ServerPlayer> nearbyPlayers = serverLevel.getEntitiesOfClass(
                ServerPlayer.class, area,
                p -> p.isAlive() && !p.isSpectator()
        );

        for (ServerPlayer player : nearbyPlayers) {
            player.sendSystemMessage(message);
        }
    }

    private void tickTelegraphPhase(@Nullable LivingEntity target) {
        if (this.currentAction == null) {
            resetToIdle();
            return;
        }

        if (target == null || !target.isAlive()) {
            this.boss.getHateManager().reevaluateTarget();
            target = this.boss.getTarget();
            if (target == null || !target.isAlive()) {
                this.currentAction.stop(this.boss);
                resetToIdle();
                return;
            }
        }

        if (this.phaseTick < this.currentTelegraphDuration) {
            this.currentAction.onTelegraphTick(this.boss, target, this.phaseTick, this.currentTelegraphDuration);
            this.phaseTick++;
            return;
        }

        this.phase = CombatPhase.EXECUTING;
        this.phaseTick = 0;
        this.boss.setAttackAnimation(this.currentAction.getAnimationName());
        this.currentAction.start(this.boss, target);
    }

    private void tickExecutingPhase(@Nullable LivingEntity target) {
        if (this.currentAction == null) {
            resetToIdle();
            return;
        }

        if (target == null || !target.isAlive()) {
            this.boss.getHateManager().reevaluateTarget();
            target = this.boss.getTarget();

            if ((target == null || !target.isAlive())
                    && !(this.currentAction instanceof StarlightAttack)
                    && !(this.currentAction instanceof DismantlingRayAttack)
                    && !(this.currentAction instanceof SubterraneanBlastAttack)) {
                finishCurrentActionAndEnterStun();
                return;
            }
        }

        this.currentAction.tick(this.boss, target, this.phaseTick);
        this.phaseTick++;

        if (this.currentAction.isFinished(this.boss, this.phaseTick)) {
            finishCurrentActionAndEnterStun();
        }
    }

    private void finishCurrentActionAndEnterStun() {
        if (this.currentAction == null) {
            resetToIdle();
            return;
        }

        int cooldown = Math.max(0, this.currentAction.getCooldownTicks(this.boss));
        if (cooldown > 0) {
            this.actionCooldowns.put(this.currentAction.getId(), cooldown);
        }

        int stunTicks = Math.max(0, this.currentAction.getStunTicks(this.boss));
        this.currentAction.stop(this.boss);

        if (stunTicks > 0) {
            this.phase = CombatPhase.STUN;
            this.phaseTick = 0;
            this.currentStunDuration = stunTicks;
        } else {
            resetToIdle();
        }

        this.boss.getHateManager().onAttackFinished();
    }

    private void tickStunPhase() {
        if (this.currentAction != null) {
            this.currentAction.onStunTick(this.boss, this.phaseTick, this.currentStunDuration);
        } else {
            this.boss.setDeltaMovement(this.boss.getDeltaMovement().scale(0.70D));
        }

        this.phaseTick++;
        if (this.phaseTick >= this.currentStunDuration) {
            resetToIdle();
        }
    }

    private void resetToIdle() {
        this.currentAction = null;
        this.phase = CombatPhase.IDLE;
        this.phaseTick = 0;
        this.idleCheckDelay = 10;
    }

    private void tickActionCooldowns() {
        if (this.actionCooldowns.isEmpty()) {
            return;
        }
        this.actionCooldowns.replaceAll((id, remaining) -> remaining - 1);
        this.actionCooldowns.entrySet().removeIf(entry -> entry.getValue() <= 0);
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
            if (this.actionCooldowns.getOrDefault(action.getId(), 0) > 0) {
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
        if (firstPick != null && candidates.size() > 1) {
            boolean needsReroll = firstPick.shouldReroll(this.boss)
                    || (firstPick instanceof ToxicBubbleBarrageAttack && hasRemainingOwnBubbles());
            if (needsReroll) {
                candidates.remove(firstPick);
                BossAttackAction rerolled = rollWeightedAction(candidates, target, distSqr);
                if (rerolled != null) {
                    return rerolled;
                }
            }
        }
        return firstPick;
    }

    @Nullable
    private BossAttackAction rollWeightedAction(List<BossAttackAction> pool, LivingEntity target, double distSqr) {
        double[] effectiveWeights = new double[pool.size()];
        double totalWeight = 0.0D;

        for (int i = 0; i < pool.size(); i++) {
            BossAttackAction action = pool.get(i);
            double w = Math.max(1, action.getWeight(this.boss, target, distSqr));

            // 直前に使った技と同じ技なら連続抽選倍率を適用
            if (this.lastActionId != null && this.lastActionId.equals(action.getId())) {
                double repeatMult = Math.max(0.0D, action.getRepeatWeightMultiplier(this.boss));
                w *= repeatMult;
            }

            effectiveWeights[i] = w;
            totalWeight += w;
        }

        // 連続禁止（repeatMultiplier = 0.0）の技しか候補にない場合はフォールバックとしてそのまま実行
        if (totalWeight <= 0.0D) {
            return pool.get(this.boss.getRandom().nextInt(pool.size()));
        }

        double roll = this.boss.getRandom().nextDouble() * totalWeight;
        double cumulative = 0.0D;
        for (int i = 0; i < pool.size(); i++) {
            if (effectiveWeights[i] <= 0.0D) {
                continue;
            }
            cumulative += effectiveWeights[i];
            if (roll < cumulative) {
                return pool.get(i);
            }
        }
        return pool.get(pool.size() - 1);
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

    /**
     * デバッグ用：フェーズ・射程・クールダウンを無視して指定IDの技を強制開始する
     */
    public boolean forceStartAction(String actionId, LivingEntity target) {
        BossAttackAction matched = null;
        for (BossAttackAction action : this.actions) {
            if (action.getId().equals(actionId)) {
                matched = action;
                break;
            }
        }
        if (matched == null || !target.isAlive()) {
            return false;
        }

        if (this.currentAction != null) {
            this.currentAction.stop(this.boss);
            this.currentAction = null;
        }

        this.actionCooldowns.remove(matched.getId());
        this.realignTimer = 0;
        this.boss.setTarget(target);
        beginTelegraph(matched, target);
        return true;
    }

}