package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.BlazeLeapExplosionEntity;
import net.hectare100.benthosbathos.item.MeteorRainItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class MeteorRainHandler {

    private static final int MAX_CHAIN_COUNT = 13;
    private static final int SINGLE_CHAIN_INTERVAL_TICKS = 15;
    // 追尾地面爆発波の進行間隔（3 tick = 0.15秒おきに激しい連続起爆）
    private static final int GROUND_WAVE_INTERVAL_TICKS = 3;
    // 追尾地面爆発波の1ステップあたりの前進距離（従来 1.35D -> 2.25D に拡大）
    private static final double GROUND_WAVE_STEP_DISTANCE = 2.25D;
    // 扇形爆発の進行間隔（10 tick）
    private static final int FAN_INTERVAL_TICKS = 10;

    // 単体連鎖爆発タスク（最大13回・防御貫通スケーリング・現在HPの33% / 最低5.0固定ダメージ保証）
    private static class SingleChainTask {
        final ServerLevel level;
        final UUID targetId;
        final UUID attackerId;
        int timer;
        int explosionCount;

        SingleChainTask(ServerLevel level, UUID targetId, UUID attackerId, int initialDelay) {
            this.level = level;
            this.targetId = targetId;
            this.attackerId = attackerId;
            this.timer = initialDelay;
            this.explosionCount = 0;
        }
    }

    // 地面を駆ける追尾爆発波（虚空振り時に発生・3 tickごとに2.25マスずつターゲットを追尾）
    private static class GroundBlastWave {
        final ServerLevel level;
        final UUID attackerId;
        final UUID homingTargetId;
        Vec3 direction;
        Vec3 currentPos;
        int stepCount;
        final int maxSteps;
        int timer;

        GroundBlastWave(ServerLevel level, UUID attackerId, UUID homingTargetId,
                        Vec3 startPos, Vec3 direction, int maxSteps) {
            this.level = level;
            this.attackerId = attackerId;
            this.homingTargetId = homingTargetId;
            this.currentPos = startPos;
            this.direction = direction;
            this.stepCount = 0;
            this.maxSteps = maxSteps;
            this.timer = 0;
        }
    }

    // 扇形爆発の予約ノード（地面右クリック時に発生・10 tickごとに奥へ連鎖）
    private static class FanBlastNode {
        final ServerLevel level;
        final Vec3 pos;
        final UUID attackerId;
        int delayTicks;

        FanBlastNode(ServerLevel level, Vec3 pos, UUID attackerId, int delayTicks) {
            this.level = level;
            this.pos = pos;
            this.attackerId = attackerId;
            this.delayTicks = delayTicks;
        }
    }

    private static final List<SingleChainTask> ACTIVE_CHAINS = new ArrayList<>();
    private static final List<GroundBlastWave> GROUND_WAVES = new ArrayList<>();
    private static final List<FanBlastNode> FAN_NODES = new ArrayList<>();
    private static final Map<UUID, Integer> SWING_COOLDOWNS = new HashMap<>();

    /**
     * 術者がメテオレインを手持ち かつ「無尽の起爆」効果中であるかを確認
     */
    private static boolean isValidActiveState(ServerLevel level, UUID attackerId) {
        Entity attacker = level.getEntity(attackerId);
        if (!(attacker instanceof ServerPlayer player) || !player.isAlive()) {
            return false;
        }
        return player.getMainHandItem().getItem() instanceof MeteorRainItem
                && MeteorRainItem.hasEndlessDetonation(player);
    }

    /**
     * 「無尽の起爆」中はメテオレインの採掘速度を 0 にしてブロックを壊せないようにする
     */
    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        Player player = event.getEntity();
        if (player.getMainHandItem().getItem() instanceof MeteorRainItem
                && MeteorRainItem.hasEndlessDetonation(player)) {
            event.setNewSpeed(0.0F);
        }
    }

    /**
     * 「無尽の起爆」有効中にメテオレインで相手を直接殴ったときのみ、単体連鎖爆発を開始する
     */
    @SubscribeEvent
    public static void onLivingDamagePost(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || !(target.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        DamageSource source = event.getSource();
        if (source.is(DamageTypeTags.IS_EXPLOSION) || source.is(DamageTypeTags.BYPASSES_ARMOR)) {
            return;
        }

        if (source.getEntity() instanceof ServerPlayer attacker) {
            if (attacker.getMainHandItem().getItem() instanceof MeteorRainItem
                    && MeteorRainItem.hasEndlessDetonation(attacker)) {
                startSingleChain(serverLevel, target, attacker.getUUID(), SINGLE_CHAIN_INTERVAL_TICKS);
            }
        }
    }

    public static void startSingleChain(ServerLevel level, LivingEntity target, UUID attackerId, int initialDelay) {
        if (!target.isAlive()) return;
        if (!isValidActiveState(level, attackerId)) return;

        boolean alreadyChaining = ACTIVE_CHAINS.stream()
                .anyMatch(c -> c.targetId.equals(target.getUUID()));
        if (!alreadyChaining) {
            ACTIVE_CHAINS.add(new SingleChainTask(level, target.getUUID(), attackerId, initialDelay));
        }
    }

    /**
     * 虚空を殴ったとき：「無尽の起爆」効果中かつメテオレイン保持中に限り、
     * 視点方向のターゲットを追尾する地面爆発波を放つ（3 tick間隔・2.25マス前進）
     */
    public static void onEmptySwing(ServerPlayer attacker) {
        if (!(attacker.getMainHandItem().getItem() instanceof MeteorRainItem)) return;
        if (!MeteorRainItem.hasEndlessDetonation(attacker)) return;

        int currentTick = attacker.serverLevel().getServer().getTickCount();
        int nextAllowed = SWING_COOLDOWNS.getOrDefault(attacker.getUUID(), 0);
        if (currentTick < nextAllowed) return;
        SWING_COOLDOWNS.put(attacker.getUUID(), currentTick + 10);

        ServerLevel level = attacker.serverLevel();

        LivingEntity trackedTarget = findServerTargetInSight(attacker, 28.0D, 0.80D);
        UUID homingId = (trackedTarget != null) ? trackedTarget.getUUID() : null;

        Vec3 forward;
        if (trackedTarget != null) {
            Vec3 toTarget = trackedTarget.position().subtract(attacker.position());
            Vec3 flat = new Vec3(toTarget.x, 0.0D, toTarget.z);
            forward = flat.lengthSqr() > 1.0E-4D ? flat.normalize() : getHorizontalLook(attacker);
        } else {
            forward = getHorizontalLook(attacker);
        }

        Vec3 startPos = attacker.position().add(forward.scale(1.5D));
        Double groundY = findGroundY(level, startPos.x, attacker.getY(), startPos.z);
        if (groundY != null) {
            GROUND_WAVES.add(new GroundBlastWave(
                    level,
                    attacker.getUUID(),
                    homingId,
                    new Vec3(startPos.x, groundY, startPos.z),
                    forward,
                    14
            ));
        }
    }

    private static Vec3 getHorizontalLook(ServerPlayer player) {
        float yawRad = player.getYRot() * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(yawRad), 0.0D, Mth.cos(yawRad)).normalize();
    }

    private static LivingEntity findServerTargetInSight(ServerPlayer player, double maxRange, double minDot) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        AABB searchBox = player.getBoundingBox().inflate(maxRange);

        List<LivingEntity> candidates = player.level().getEntitiesOfClass(LivingEntity.class, searchBox,
                e -> e.isAlive() && e != player && !e.isSpectator());

        LivingEntity best = null;
        double bestScore = minDot;

        for (LivingEntity candidate : candidates) {
            Vec3 targetPos = candidate.getBoundingBox().getCenter();
            Vec3 toTarget = targetPos.subtract(eyePos);
            double dist = toTarget.length();
            if (dist > maxRange || dist < 0.1D) continue;

            double dot = lookVec.dot(toTarget.normalize());
            if (dot > bestScore) {
                HitResult clip = player.level().clip(new ClipContext(
                        eyePos, targetPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                if (clip.getType() == HitResult.Type.MISS) {
                    bestScore = dot;
                    best = candidate;
                }
            }
        }
        return best;
    }

    private static Double findGroundY(ServerLevel level, double x, double refY, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int startY = Mth.floor(refY + 3.0D);
        int minY = Mth.floor(refY - 3.0D);

        for (int y = startY; y >= minY; y--) {
            BlockPos belowPos = new BlockPos(bx, y - 1, bz);
            BlockPos feetPos = new BlockPos(bx, y, bz);
            BlockState belowState = level.getBlockState(belowPos);
            BlockState feetState = level.getBlockState(feetPos);

            boolean solidBelow = !belowState.getCollisionShape(level, belowPos).isEmpty();
            boolean passableFeet = feetState.getCollisionShape(level, feetPos).isEmpty();

            if (solidBelow && passableFeet) {
                return (double) y;
            }
        }
        return null;
    }

    /**
     * 地面右クリック時：「無尽の起爆」効果中のみ前方16マス・60度の扇形連鎖爆発を予約（10 tick間隔）
     */
    public static void triggerFanExplosion(ServerPlayer attacker, Vec3 origin) {
        if (!(attacker.getMainHandItem().getItem() instanceof MeteorRainItem)) return;
        if (!MeteorRainItem.hasEndlessDetonation(attacker)) return;

        ServerLevel level = attacker.serverLevel();
        Vec3 forward = getHorizontalLook(attacker);

        int steps = 8;
        for (int step = 1; step <= steps; step++) {
            double dist = step * 2.0D;
            int countInArc = Math.max(1, (int) Math.round((dist / 16.0D) * 5.0D));
            int delay = (step - 1) * FAN_INTERVAL_TICKS;

            for (int i = 0; i < countInArc; i++) {
                double fraction = (countInArc == 1) ? 0.0D : ((double) i / (countInArc - 1)) * 2.0D - 1.0D;
                double angleOffsetRad = fraction * (30.0D * Mth.DEG_TO_RAD);
                Vec3 dir = forward.yRot((float) angleOffsetRad);
                Vec3 blastPos = origin.add(dir.scale(dist)).add(0.0D, 0.2D, 0.0D);

                FAN_NODES.add(new FanBlastNode(level, blastPos, attacker.getUUID(), delay));
            }
        }
    }

    /**
     * 毎サーバーティック：すべての爆発処理は「無尽の起爆」効果中 かつ メテオレイン保持中のみ継続
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        // 1. 地面を駆ける追尾爆発波（虚空振り・3 tickおき・2.25マス前進）
        if (!GROUND_WAVES.isEmpty()) {
            Iterator<GroundBlastWave> waveIt = GROUND_WAVES.iterator();
            while (waveIt.hasNext()) {
                GroundBlastWave wave = waveIt.next();

                if (!isValidActiveState(wave.level, wave.attackerId)) {
                    waveIt.remove();
                    continue;
                }

                if (wave.timer > 0) {
                    wave.timer--;
                    continue;
                }

                if (wave.stepCount >= wave.maxSteps) {
                    waveIt.remove();
                    continue;
                }

                if (wave.homingTargetId != null) {
                    Entity homingEntity = wave.level.getEntity(wave.homingTargetId);
                    if (homingEntity instanceof LivingEntity homingTarget && homingTarget.isAlive()) {
                        Vec3 toTarget = homingTarget.position().subtract(wave.currentPos);
                        Vec3 flatDir = new Vec3(toTarget.x, 0.0D, toTarget.z);
                        if (flatDir.lengthSqr() > 1.0E-4D) {
                            wave.direction = flatDir.normalize();
                        }
                    }
                }

                BlazeLeapExplosionEntity fx = new BlazeLeapExplosionEntity(
                        wave.level, wave.currentPos, 0.90F);
                wave.level.addFreshEntity(fx);

                // 1ステップあたりの移動距離拡大に合わせ、通り抜けを防ぐ広めの判定半径を設定
                double hitRadius = 2.1D;
                AABB hitBox = new AABB(
                        wave.currentPos.x - hitRadius, wave.currentPos.y - 1.0D, wave.currentPos.z - hitRadius,
                        wave.currentPos.x + hitRadius, wave.currentPos.y + 2.4D, wave.currentPos.z + hitRadius
                );

                List<LivingEntity> hitTargets = wave.level.getEntitiesOfClass(LivingEntity.class, hitBox,
                        e -> e.isAlive() && !e.getUUID().equals(wave.attackerId));

                if (!hitTargets.isEmpty()) {
                    LivingEntity primaryTarget = hitTargets.get(0);
                    if (wave.homingTargetId != null) {
                        for (LivingEntity candidate : hitTargets) {
                            if (candidate.getUUID().equals(wave.homingTargetId)) {
                                primaryTarget = candidate;
                                break;
                            }
                        }
                    }
                    startSingleChain(wave.level, primaryTarget, wave.attackerId, 1);
                    waveIt.remove();
                    continue;
                }

                wave.stepCount++;
                Vec3 nextHorizontal = wave.currentPos.add(wave.direction.scale(GROUND_WAVE_STEP_DISTANCE));
                Double nextGroundY = findGroundY(wave.level, nextHorizontal.x, wave.currentPos.y, nextHorizontal.z);
                if (nextGroundY == null) {
                    waveIt.remove();
                } else {
                    wave.currentPos = new Vec3(nextHorizontal.x, nextGroundY, nextHorizontal.z);
                    wave.timer = GROUND_WAVE_INTERVAL_TICKS;
                }
            }
        }

        // 2. 単体連鎖爆発（最大13回・防御貫通スケーリング・15 tickおき・現在HPの33% / 6以下なら5固定ダメージ）
        if (!ACTIVE_CHAINS.isEmpty()) {
            Iterator<SingleChainTask> it = ACTIVE_CHAINS.iterator();
            while (it.hasNext()) {
                SingleChainTask task = it.next();

                if (!isValidActiveState(task.level, task.attackerId)) {
                    it.remove();
                    continue;
                }

                task.timer--;
                if (task.timer > 0) continue;

                Entity entity = task.level.getEntity(task.targetId);
                if (!(entity instanceof LivingEntity target) || !target.isAlive()) {
                    it.remove();
                    continue;
                }

                task.explosionCount++;
                Entity attacker = task.level.getEntity(task.attackerId);

                float armorPenRatio = Mth.clamp(
                        (float) (task.explosionCount - 1) / (float) (MAX_CHAIN_COUNT - 1),
                        0.0F, 1.0F
                );

                float currentHp = target.getHealth();
                float rawDamage = currentHp * 0.33F;

                float fxScale = 1.25F + 0.40F * armorPenRatio;
                BlazeLeapExplosionEntity fx = new BlazeLeapExplosionEntity(
                        task.level, target.position(), fxScale);
                task.level.addFreshEntity(fx);

                DamageSource explosionSource = task.level.damageSources().explosion(attacker, attacker);
                float effectiveDamage = computePenetratedExplosionDamage(target, explosionSource, rawDamage, armorPenRatio);

                float finalDamage = (effectiveDamage <= 6.0F) ? 5.0F : effectiveDamage;

                target.hurt(explosionSource, 0.01F);
                target.invulnerableTime = 0;
                target.hurt(task.level.damageSources().magic(), finalDamage);

                if (!target.isAlive() || task.explosionCount >= MAX_CHAIN_COUNT) {
                    it.remove();
                } else {
                    task.timer = SINGLE_CHAIN_INTERVAL_TICKS;
                }
            }
        }

        // 3. 扇形爆発（距離16m・60度・10 tickおき・現在HPの33%を1度きり、多段ヒット許容）
        if (!FAN_NODES.isEmpty()) {
            Iterator<FanBlastNode> fanIt = FAN_NODES.iterator();
            while (fanIt.hasNext()) {
                FanBlastNode node = fanIt.next();

                if (!isValidActiveState(node.level, node.attackerId)) {
                    fanIt.remove();
                    continue;
                }

                if (node.delayTicks > 0) {
                    node.delayTicks--;
                    continue;
                }

                BlazeLeapExplosionEntity fx = new BlazeLeapExplosionEntity(
                        node.level, node.pos, 1.15F);
                node.level.addFreshEntity(fx);

                Entity attacker = node.level.getEntity(node.attackerId);
                DamageSource explosionSource = node.level.damageSources().explosion(attacker, attacker);

                double radius = 2.4D;
                AABB box = new AABB(
                        node.pos.x - radius, node.pos.y - 1.5D, node.pos.z - radius,
                        node.pos.x + radius, node.pos.y + 2.5D, node.pos.z + radius
                );

                List<LivingEntity> targets = node.level.getEntitiesOfClass(LivingEntity.class, box,
                        e -> e.isAlive() && !e.getUUID().equals(node.attackerId));

                for (LivingEntity target : targets) {
                    float damage33 = target.getHealth() * 0.33F;
                    if (damage33 > 0.0F) {
                        target.hurt(explosionSource, damage33);
                    }
                }

                fanIt.remove();
            }
        }
    }

    private static float computePenetratedExplosionDamage(LivingEntity target, DamageSource source,
                                                          float rawDamage, float armorPenRatio) {
        float armor = (float) target.getArmorValue() * (1.0F - armorPenRatio);
        float toughness = (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS) * (1.0F - armorPenRatio);
        return CombatRules.getDamageAfterAbsorb(target, rawDamage, source, armor, toughness);
    }
}