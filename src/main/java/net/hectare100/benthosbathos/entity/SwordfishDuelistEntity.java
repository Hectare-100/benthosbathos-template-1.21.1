package net.hectare100.benthosbathos.entity;

import io.redspace.ironsspellbooks.damage.DamageSources;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class SwordfishDuelistEntity extends Entity {
    // 3つの行動フェーズ
    public static final int PHASE_APPROACH = 0;    // 1. 標的より一定の高さ上空を目指しつつ低精度で接近＆離脱
    public static final int PHASE_ARC_TURN = 1;    // 2. 上空から滑らかな弧を描いて大回りに標的へ向く
    public static final int PHASE_LINEAR_DASH = 2; // 3. 斜め上からの非追尾・超高速直線タックル

    // コンパクトな戦闘距離・高度パラメータ（遠くへ離れすぎない設定）
    private static final double TARGET_HEIGHT_ABOVE = 4.2;     // フェーズ1で目指す「標的より上の一定の高さ」
    private static final double MIN_READY_HEIGHT_ABOVE = 3.2;  // フェーズ2へ移行するための最低高度差
    private static final double IDEAL_HORIZ_DISTANCE = 4.8;    // 突撃準備の理想水平距離
    private static final double MIN_HORIZ_DISTANCE = 3.6;      // これより近いと少し離れる
    private static final double MAX_HORIZ_DISTANCE = 6.2;      // これより遠いと接近する
    private static final double DASH_SPEED = 1.85;             // フェーズ3の突進速度
    private static final int MAX_LIFETIME_TICKS = 500;         // 到達不能時の安全上限（25秒）

    private static final EntityDataAccessor<Integer> DATA_PHASE =
            SynchedEntityData.defineId(SwordfishDuelistEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_ROLL_ANGLE =
            SynchedEntityData.defineId(SwordfishDuelistEntity.class, EntityDataSerializers.FLOAT);

    @Nullable
    private UUID ownerUUID;
    @Nullable
    private UUID targetUUID;

    private float damage = 8.0f;
    private int maxHits = 1;         // 消失までに必要な命中回数
    private int successfulHits = 0;  // 現在の累計命中回数
    private int phaseTicks = 0;
    private int plannedDashTicks = 8;
    private int postHitFollowThroughTicks = -1; // 命中後の短い突き抜け演出用カウンタ

    // 個体ごとの蛇行リズムと旋回方向ノイズ
    private float swayPhaseOffset = 0.0f;
    private float arcSideBias = 1.0f;

    // フェーズ3（直線タックル）用の固定進行ベクトル＆1タックル内の多重ヒット防止セット
    private Vec3 dashDirection = Vec3.ZERO;
    private final Set<UUID> hitInCurrentDash = new HashSet<>();

    public SwordfishDuelistEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
    }

    public SwordfishDuelistEntity(Level level, LivingEntity owner, LivingEntity target, float damage, int maxHits) {
        this(ModEntities.SWORDFISH_DUELIST.get(), level);
        this.ownerUUID = owner.getUUID();
        this.targetUUID = target.getUUID();
        this.damage = damage;
        this.maxHits = Math.max(1, maxHits);

        // 個体ごとに傾き・蛇行リズム・大回り方向をランダム化して複数体でも重ならないようにする
        this.setRollAngle((this.random.nextFloat() * 2.0f - 1.0f) * 20.0f);
        this.swayPhaseOffset = this.random.nextFloat() * (float) (Math.PI * 2.0);
        this.arcSideBias = this.random.nextBoolean() ? 1.0f : -1.0f;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_PHASE, PHASE_APPROACH);
        builder.define(DATA_ROLL_ANGLE, 0.0f);
    }

    public int getPhase() {
        return this.entityData.get(DATA_PHASE);
    }

    private void setPhase(int phase) {
        this.entityData.set(DATA_PHASE, phase);
        this.phaseTicks = 0;
        this.postHitFollowThroughTicks = -1;
    }

    public float getRollAngle() {
        return this.entityData.get(DATA_ROLL_ANGLE);
    }

    private void setRollAngle(float roll) {
        this.entityData.set(DATA_ROLL_ANGLE, roll);
    }

    @Nullable
    private LivingEntity resolveLivingEntity(@Nullable UUID uuid) {
        if (uuid == null || !(this.level() instanceof ServerLevel serverLevel)) {
            return null;
        }
        Entity entity = serverLevel.getEntity(uuid);
        if (entity instanceof LivingEntity living && living.isAlive() && !living.isRemoved()) {
            return living;
        }
        return null;
    }

    @Override
    public void tick() {
        super.tick();

        // クライアント側はサーバーから同期された移動量で滑らかに補間移動＆泡パーティクルのみ生成
        if (this.level().isClientSide) {
            Vec3 vel = this.getDeltaMovement();
            this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);
            this.updateRotationFromVelocity(vel);
            this.spawnClientParticles();
            return;
        }

        // サーバー側：術者またはロックオン対象を失った場合（死亡・消滅・48m以上離脱）は即座に安全消滅
        LivingEntity owner = resolveLivingEntity(this.ownerUUID);
        LivingEntity target = resolveLivingEntity(this.targetUUID);

        if (owner == null || target == null || target.distanceToSqr(this) > 48.0 * 48.0 || this.tickCount > MAX_LIFETIME_TICKS) {
            this.vanishWithSplash();
            return;
        }

        this.phaseTicks++;
        Vec3 prevPos = this.position();
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        double targetFloorY = target.getY() + 0.35;
        Vec3 toTarget = targetCenter.subtract(prevPos);
        double distance = toTarget.length();
        Vec3 dirToTarget = distance > 1.0E-4 ? toTarget.scale(1.0 / distance) : this.getForwardVector();

        switch (this.getPhase()) {
            case PHASE_APPROACH -> tickApproachPhase(targetCenter, targetFloorY);
            case PHASE_ARC_TURN -> tickArcTurnPhase(dirToTarget, targetCenter);
            case PHASE_LINEAR_DASH -> tickLinearDashPhase(owner, prevPos, targetFloorY);
            default -> this.vanishWithSplash();
        }

        // すでに規定回数命中で消滅済みなら移動処理をスキップ
        if (this.isRemoved()) {
            return;
        }

        Vec3 vel = this.getDeltaMovement();
        double nextX = this.getX() + vel.x;
        double nextY = this.getY() + vel.y;
        double nextZ = this.getZ() + vel.z;

        // 地面（標的の足元付近）より下へ潜り込まないよう高度下限をガード
        if (nextY < targetFloorY) {
            nextY = targetFloorY;
            if (vel.y < 0.0) {
                vel = new Vec3(vel.x, 0.18, vel.z);
                this.setDeltaMovement(vel);
            }
        }

        this.setPos(nextX, nextY, nextZ);
        this.updateRotationFromVelocity(vel);
        this.hasImpulse = true;
    }

    // フェーズ1：標的より一定の高さ上空を目指しつつ、低精度で接近（近すぎたら少し離れる）
    private void tickApproachPhase(Vec3 targetCenter, double targetFloorY) {
        double desiredY = Math.max(targetFloorY + 1.0, targetCenter.y + TARGET_HEIGHT_ABOVE);

        Vec3 horizToTarget = new Vec3(targetCenter.x - this.getX(), 0.0, targetCenter.z - this.getZ());
        double horizDist = horizToTarget.length();
        Vec3 horizDir;
        if (horizDist > 1.0E-4) {
            horizDir = horizToTarget.scale(1.0 / horizDist);
        } else {
            Vec3 fwd = this.getForwardVector();
            Vec3 flatFwd = new Vec3(fwd.x, 0.0, fwd.z);
            horizDir = flatFwd.lengthSqr() > 1.0E-4 ? flatFwd.normalize() : new Vec3(1.0, 0.0, 0.0);
        }

        Vec3 sideHoriz = new Vec3(-horizDir.z, 0.0, horizDir.x);

        // 標的中心を基準とした「理想位置（水平距離 4.8m・高度 +4.2m）」を計算し、離れすぎを防ぐ
        Vec3 goalPos;
        if (horizDist < MIN_HORIZ_DISTANCE) {
            // 近すぎる場合：標的から 4.8m 離れた斜め後ろ上空のポイントへスムーズに退避
            goalPos = new Vec3(targetCenter.x, desiredY, targetCenter.z)
                    .subtract(horizDir.scale(IDEAL_HORIZ_DISTANCE))
                    .add(sideHoriz.scale(2.0 * this.arcSideBias));
        } else {
            // 遠い場合：標的の手前 4.8m・高度 +4.2m の上空ポイントへ接近
            goalPos = new Vec3(targetCenter.x, desiredY, targetCenter.z)
                    .subtract(horizDir.scale(IDEAL_HORIZ_DISTANCE));
        }

        Vec3 toGoal = goalPos.subtract(this.position());
        Vec3 desiredDir = toGoal.lengthSqr() > 1.0E-4 ? toGoal.normalize() : this.getForwardVector();

        // 離れすぎ（10m超）の場合は蛇行を抑えて素早く戻り、適正距離付近では低精度にゆらゆら進む
        boolean tooFar = horizDist > 10.0;
        float swayScale = tooFar ? 0.08f : 0.32f;

        float wave = Mth.sin(this.tickCount * 0.18f + this.swayPhaseOffset);
        float verticalWave = Mth.cos(this.tickCount * 0.14f + this.swayPhaseOffset);
        Vec3 right = new Vec3(-desiredDir.z, 0.0, desiredDir.x);
        if (right.lengthSqr() < 1.0E-4) {
            right = new Vec3(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }

        double heightDiff = desiredY - this.getY();
        double verticalNoise = heightDiff > 0.8 ? Math.abs(verticalWave) * 0.12 : verticalWave * 0.12;

        Vec3 noisyTargetDir = desiredDir
                .add(right.scale(wave * swayScale))
                .add(0.0, verticalNoise, 0.0)
                .normalize();

        Vec3 currentDir = this.getForwardVector();
        Vec3 newDir = rotateTowards(currentDir, noisyTargetDir, Math.toRadians(7.5));
        double moveSpeed = tooFar ? 0.75 : 0.56;
        this.setDeltaMovement(newDir.scale(moveSpeed));

        // 標的より一定の高さ（+3.2m以上）を確保し、適正水平距離（3.6m ～ 6.2m）に入ったらフェーズ2へ
        boolean reachedTargetHeight = this.getY() >= targetCenter.y + MIN_READY_HEIGHT_ABOVE;
        boolean goodHorizRange = horizDist >= MIN_HORIZ_DISTANCE && horizDist <= MAX_HORIZ_DISTANCE;
        if ((reachedTargetHeight && goodHorizRange && this.phaseTicks >= 8)
                || (reachedTargetHeight && this.phaseTicks >= 32)
                || this.phaseTicks >= 55) {
            this.setPhase(PHASE_ARC_TURN);
        }
    }

    // フェーズ2：上空から滑らかな弧を描きながら大回りに標的の方向へ向く
    private void tickArcTurnPhase(Vec3 dirToTarget, Vec3 targetCenter) {
        Vec3 currentDir = this.getForwardVector();

        // 旋回開始直後（8tickまで）は横へ膨らむバイアスを混ぜてコンパクトかつ美しい大回り弧を描く
        Vec3 turnGoal = dirToTarget;
        if (this.phaseTicks < 8) {
            Vec3 side = new Vec3(-dirToTarget.z, 0.0, dirToTarget.x);
            if (side.lengthSqr() > 1.0E-4) {
                side = side.normalize();
                double keepHighY = this.getY() < targetCenter.y + MIN_READY_HEIGHT_ABOVE ? 0.25 : 0.05;
                turnGoal = new Vec3(dirToTarget.x, keepHighY, dirToTarget.z)
                        .add(side.scale(0.45 * this.arcSideBias))
                        .normalize();
            }
        }

        // 角速度上限（9.5度/tick）と速度（0.62）で、遠くへ飛び出さないコンパクトな円弧旋回を行う
        Vec3 newDir = rotateTowards(currentDir, turnGoal, Math.toRadians(9.5));
        this.setDeltaMovement(newDir.scale(0.62));

        double dot = Mth.clamp(newDir.dot(dirToTarget), -1.0, 1.0);
        double angleDeg = Math.toDegrees(Math.acos(dot));

        // 標的を正面（誤差7.5度以内）に捉えたらフェーズ3（非追尾直線タックル）へ移行
        if ((angleDeg <= 7.5 && this.phaseTicks >= 8) || this.phaseTicks >= 36) {
            this.dashDirection = dirToTarget.lengthSqr() > 1.0E-4 ? dirToTarget : newDir;

            double distToTarget = this.position().distanceTo(targetCenter);
            int ticksToReach = Mth.ceil(distToTarget / DASH_SPEED);
            this.plannedDashTicks = Mth.clamp(ticksToReach + 3, 5, 10);

            this.hitInCurrentDash.clear();
            this.setPhase(PHASE_LINEAR_DASH);

            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.75f, 1.25f + this.random.nextFloat() * 0.2f);
        }
    }

    // フェーズ3：猛烈なスピードで非追尾のまっすぐなタックルを行い、規定回数命中で消滅する
    private void tickLinearDashPhase(LivingEntity owner, Vec3 prevPos, double targetFloorY) {
        this.setDeltaMovement(this.dashDirection.scale(DASH_SPEED));

        Vec3 nextPos = this.position().add(this.dashDirection.scale(DASH_SPEED));
        // 高速移動ですり抜けないよう、現在位置から次フレーム位置までを包む判定ボックスで検出
        AABB sweepBox = this.getBoundingBox().expandTowards(this.dashDirection.scale(DASH_SPEED)).inflate(0.65);

        List<LivingEntity> victims = this.level().getEntitiesOfClass(
                LivingEntity.class,
                sweepBox,
                e -> e != owner && e.isAlive() && e.isAttackable() && !this.hitInCurrentDash.contains(e.getUUID())
        );

        for (LivingEntity victim : victims) {
            // 移動線分と敵の当たり判定の交差も確認して精度を担保
            if (!victim.getBoundingBox().inflate(0.75).intersects(sweepBox)
                    && victim.getBoundingBox().inflate(0.75).clip(prevPos, nextPos).isEmpty()) {
                continue;
            }

            this.hitInCurrentDash.add(victim.getUUID());
            this.successfulHits++;

            victim.invulnerableTime = 0;
            DamageSources.applyDamage(
                    victim,
                    this.damage,
                    ModSpells.ABYSSAL_DUELIST.get().getDamageSource(this, owner)
            );
            victim.invulnerableTime = 0;

            victim.push(this.dashDirection.x * 0.65, 0.22, this.dashDirection.z * 0.65);

            this.level().playSound(null, victim.getX(), victim.getY(), victim.getZ(),
                    SoundEvents.TRIDENT_HIT, SoundSource.PLAYERS, 0.85f, 1.1f + this.random.nextFloat() * 0.2f);

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.CRIT,
                        victim.getX(), victim.getY(0.5), victim.getZ(),
                        10, 0.3, 0.3, 0.3, 0.15);
            }

            // 決められた回数命中したら、その場で水飛沫を上げて消滅する
            if (this.successfulHits >= this.maxHits) {
                this.vanishWithSplash();
                return;
            }

            // まだ命中回数が残っている場合は、命中後2tickだけ突き抜けてから上昇へ移る
            if (this.postHitFollowThroughTicks < 0) {
                this.postHitFollowThroughTicks = 2;
            }
        }

        if (this.postHitFollowThroughTicks >= 0) {
            this.postHitFollowThroughTicks--;
            if (this.postHitFollowThroughTicks < 0) {
                pullUpToApproach();
                return;
            }
        }

        // 空振りした場合や突き抜け完了時は回数を消費せずフェーズ1へ戻り、再び上空からやり直す
        boolean reachedFloor = this.phaseTicks >= 4 && this.getY() <= targetFloorY + 0.15;
        if (this.phaseTicks >= this.plannedDashTicks || reachedFloor) {
            pullUpToApproach();
        }
    }

    private void pullUpToApproach() {
        Vec3 pullUpDir = new Vec3(this.dashDirection.x, 0.45, this.dashDirection.z).normalize();
        this.setDeltaMovement(pullUpDir.scale(0.60));
        this.setPhase(PHASE_APPROACH);
    }

    private void vanishWithSplash() {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SPLASH,
                    this.getX(), this.getY() + 0.3, this.getZ(),
                    14, 0.4, 0.3, 0.4, 0.1);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP,
                    this.getX(), this.getY() + 0.3, this.getZ(),
                    8, 0.35, 0.25, 0.35, 0.05);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, 0.5f, 1.3f);
        this.discard();
    }

    private void spawnClientParticles() {
        int phase = this.getPhase();
        if (phase == PHASE_LINEAR_DASH) {
            for (int i = 0; i < 3; i++) {
                this.level().addParticle(
                        ParticleTypes.BUBBLE,
                        this.getX() + (this.random.nextDouble() - 0.5) * 0.4,
                        this.getY() + 0.3 + (this.random.nextDouble() - 0.5) * 0.4,
                        this.getZ() + (this.random.nextDouble() - 0.5) * 0.4,
                        0.0, 0.0, 0.0
                );
            }
        } else if (this.random.nextFloat() < 0.35f) {
            this.level().addParticle(
                    ParticleTypes.BUBBLE,
                    this.getX(), this.getY() + 0.3, this.getZ(),
                    0.0, 0.0, 0.0
            );
        }
    }

    private Vec3 getForwardVector() {
        Vec3 vel = this.getDeltaMovement();
        if (vel.lengthSqr() > 1.0E-6) {
            return vel.normalize();
        }
        return Vec3.directionFromRotation(this.getXRot(), this.getYRot()).normalize();
    }

    private static Vec3 rotateTowards(Vec3 current, Vec3 target, double maxRadians) {
        double dot = Mth.clamp(current.dot(target), -1.0, 1.0);
        double angle = Math.acos(dot);
        if (angle <= maxRadians || angle < 1.0E-5) {
            return target;
        }
        double t = maxRadians / angle;
        return current.scale(1.0 - t).add(target.scale(t)).normalize();
    }

    private void updateRotationFromVelocity(Vec3 vel) {
        if (vel.lengthSqr() > 1.0E-6) {
            double horiz = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
            float yaw = (float) (Mth.atan2(vel.x, vel.z) * (180.0 / Math.PI));
            float pitch = (float) (Mth.atan2(vel.y, horiz) * (180.0 / Math.PI));
            this.setYRot(yaw);
            this.setXRot(pitch);
            this.yRotO = yaw;
            this.xRotO = pitch;
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("OwnerUUID")) this.ownerUUID = tag.getUUID("OwnerUUID");
        if (tag.hasUUID("TargetUUID")) this.targetUUID = tag.getUUID("TargetUUID");
        this.damage = tag.getFloat("Damage");
        this.maxHits = tag.getInt("MaxHits");
        this.successfulHits = tag.getInt("SuccessfulHits");
        if (tag.contains("RollAngle")) this.setRollAngle(tag.getFloat("RollAngle"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUUID != null) tag.putUUID("OwnerUUID", this.ownerUUID);
        if (this.targetUUID != null) tag.putUUID("TargetUUID", this.targetUUID);
        tag.putFloat("Damage", this.damage);
        tag.putInt("MaxHits", this.maxHits);
        tag.putInt("SuccessfulHits", this.successfulHits);
        tag.putFloat("RollAngle", this.getRollAngle());
    }
}