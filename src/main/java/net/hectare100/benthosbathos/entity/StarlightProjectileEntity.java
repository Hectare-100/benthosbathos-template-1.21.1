package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public class StarlightProjectileEntity extends Projectile {
    private static final EntityDataAccessor<Float> SCALE =
            SynchedEntityData.defineId(StarlightProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ROT_SEED =
            SynchedEntityData.defineId(StarlightProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> IS_LAUNCHED =
            SynchedEntityData.defineId(StarlightProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_FINALE =
            SynchedEntityData.defineId(StarlightProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_BURSTING =
            SynchedEntityData.defineId(StarlightProjectileEntity.class, EntityDataSerializers.BOOLEAN);

    // フィナーレ星の溜め時間（3秒 = 60 tick）と定速射出速度（追尾なし・直線飛翔）
    public static final int FINALE_CHARGE_TICKS = 60;
    public static final double FINALE_DESCENT_SPEED = 0.45D;

    private Vec3 lockedFlightDir = new Vec3(0.0D, -1.0D, 0.0D);
    private double flightSpeed = 3.20D;
    private int flightTicks = 0;
    private int burstStageTicks = 0;
    private Vec3 impactAnchorPos = Vec3.ZERO;
    private boolean hasDetonated = false;

    @Nullable
    private UUID assignedTargetUuid = null;
    @Nullable
    private LivingEntity cachedTarget = null;

    public StarlightProjectileEntity(EntityType<? extends StarlightProjectileEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    public StarlightProjectileEntity(Level level, LivingEntity owner, @Nullable LivingEntity assignedTarget,
                                     Vec3 fallbackDir, double speed, float scale) {
        this(level, owner, assignedTarget, fallbackDir, speed, scale, false);
    }

    public StarlightProjectileEntity(Level level, LivingEntity owner, @Nullable LivingEntity assignedTarget,
                                     Vec3 fallbackDir, double speed, float scale, boolean isFinale) {
        this(ModEntities.STARLIGHT_PROJECTILE.get(), level);
        this.setOwner(owner);
        if (assignedTarget != null) {
            this.assignedTargetUuid = assignedTarget.getUUID();
            this.cachedTarget = assignedTarget;
        }
        this.lockedFlightDir = fallbackDir.lengthSqr() > 1.0E-5D ? fallbackDir.normalize() : new Vec3(0.0D, -1.0D, 0.0D);
        this.flightSpeed = speed;
        this.entityData.set(SCALE, scale);
        this.entityData.set(ROT_SEED, level.random.nextFloat() * 100.0F);
        this.entityData.set(IS_LAUNCHED, false);
        this.entityData.set(IS_FINALE, isFinale);
        this.entityData.set(IS_BURSTING, false);
        this.setDeltaMovement(Vec3.ZERO);
        this.refreshDimensions();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SCALE, 4.2F);
        builder.define(ROT_SEED, 0.0F);
        builder.define(IS_LAUNCHED, false);
        builder.define(IS_FINALE, false);
        builder.define(IS_BURSTING, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (SCALE.equals(key)) {
            this.refreshDimensions();
        }
    }

    public float getScale() {
        return this.entityData.get(SCALE);
    }

    public float getRotSeed() {
        return this.entityData.get(ROT_SEED);
    }

    public boolean isLaunched() {
        return this.entityData.get(IS_LAUNCHED);
    }

    public boolean isFinale() {
        return this.entityData.get(IS_FINALE);
    }

    public boolean isBursting() {
        return this.entityData.get(IS_BURSTING);
    }

    public boolean hasFinishedDescent() {
        return (this.hasDetonated && !this.isBursting()) || this.isRemoved() || !this.isAlive();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float s = this.getScale();
        return EntityDimensions.scalable(1.1F * s, 1.1F * s);
    }

    @Nullable
    private LivingEntity resolveAssignedTarget() {
        if (this.cachedTarget != null && this.cachedTarget.isAlive() && !this.cachedTarget.isRemoved()) {
            return this.cachedTarget;
        }
        if (this.assignedTargetUuid != null && this.level() instanceof ServerLevel serverLevel) {
            Entity found = serverLevel.getEntity(this.assignedTargetUuid);
            if (found instanceof LivingEntity living && living.isAlive()) {
                this.cachedTarget = living;
                return living;
            }
        }
        return null;
    }

    @Nullable
    private Player findNearestAlivePlayer() {
        AABB searchBox = this.getBoundingBox().inflate(144.0D);
        List<Player> players = this.level().getEntitiesOfClass(
                Player.class, searchBox,
                p -> p.isAlive() && !p.isSpectator() && !p.isCreative()
        );
        return players.stream()
                .min(Comparator.comparingDouble(p -> p.distanceToSqr(this)))
                .orElse(null);
    }

    /**
     * 発射命令：フィナーレ星も含め、発射瞬間のプレイヤー座標へ1回だけ照準を合わせて真っ直ぐ飛ぶ（追尾はしない）
     */
    public void launchStraightAtTarget(@Nullable LivingEntity fallbackTarget) {
        if (this.isLaunched() || this.hasDetonated) {
            return;
        }

        LivingEntity target = resolveAssignedTarget();
        if (target == null || !target.isAlive()) {
            if (fallbackTarget != null && fallbackTarget.isAlive()) {
                target = fallbackTarget;
            } else {
                target = findNearestAlivePlayer();
            }
        }

        if (target != null && target.isAlive()) {
            Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
            double aimOffsetY = this.isFinale() ? 0.25D : target.getBbHeight() * 0.35D;
            Vec3 targetPos = target.position().add(0.0D, aimOffsetY, 0.0D);
            Vec3 toTarget = targetPos.subtract(center);
            this.lockedFlightDir = toTarget.lengthSqr() > 1.0E-4D
                    ? toTarget.normalize()
                    : new Vec3(0.0D, -1.0D, 0.0D);
        } else {
            this.lockedFlightDir = new Vec3(0.0D, -1.0D, 0.0D);
        }

        if (this.isFinale()) {
            this.flightSpeed = FINALE_DESCENT_SPEED;
        }

        this.entityData.set(IS_LAUNCHED, true);
        this.flightTicks = 0;
        this.setDeltaMovement(this.lockedFlightDir.scale(this.flightSpeed));

        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.FLASH, center.x, center.y, center.z, 2, 0.0D, 0.0D, 0.0D, 0.0D);
            serverLevel.playSound(
                    null, center.x, center.y, center.z,
                    SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE,
                    this.isFinale() ? 9.0F : 3.2F,
                    this.isFinale() ? 0.85F : 1.45F
            );
        }
    }

    @Override
    public void tick() {
        super.tick();

        if (this.isBursting()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
                this.burstStageTicks++;
                // 0, 7, 14 tick の3段階で「3重の衝撃波」と「大量の高速・広域子弾」を連続放出
                if (this.burstStageTicks == 7) {
                    triggerFinaleWaveStage(serverLevel, 1);
                } else if (this.burstStageTicks >= 14) {
                    triggerFinaleWaveStage(serverLevel, 2);
                    this.entityData.set(IS_BURSTING, false);
                    this.discard();
                }
            }
            return;
        }

        if (!this.isLaunched()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide) {
                if (this.isFinale()) {
                    if (this.tickCount == 20 || this.tickCount == 40) {
                        Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
                        this.level().playSound(
                                null, center.x, center.y, center.z,
                                SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE,
                                8.0F, 0.8F + (this.tickCount * 0.01F)
                        );
                    }
                    if (this.tickCount >= FINALE_CHARGE_TICKS) {
                        launchStraightAtTarget(null);
                    }
                } else if (this.tickCount > 300) {
                    launchStraightAtTarget(null);
                }
            }
            if (this.level().isClientSide) {
                spawnTrailParticles(this.isFinale() ? 8 : 2);
            }
            return;
        }

        // 発射後は進路を変更せず（追尾なし）、固定ベクトルで定速直進する
        this.flightTicks++;
        if (!this.level().isClientSide) {
            int maxFlight = this.isFinale() ? 450 : 120;
            if (this.flightTicks > maxFlight) {
                detonate(this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D));
                return;
            }
            this.setDeltaMovement(this.lockedFlightDir.scale(this.flightSpeed));
        }

        HitResult hitResult = ProjectileUtil.getHitResultOnMoveVector(this, this::canHitEntity);
        if (hitResult.getType() != HitResult.Type.MISS) {
            this.onHit(hitResult);
            return;
        }

        Vec3 vel = this.getDeltaMovement();
        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);

        // 2倍サイズ（スケール28）のフィナーレ星が地面または水平障害物に接触したら着弾起爆
        if (!this.level().isClientSide && this.isFinale() && (this.onGround() || this.horizontalCollision || this.verticalCollision)) {
            detonate(this.position());
            return;
        }

        if (this.level().isClientSide) {
            spawnTrailParticles(this.isFinale() ? 14 : 4);
        }
    }

    private void spawnTrailParticles(int count) {
        double spread = this.getScale() * 0.35D;
        Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
        for (int i = 0; i < count; i++) {
            this.level().addParticle(
                    ParticleTypes.END_ROD,
                    center.x + (this.random.nextDouble() - 0.5D) * spread,
                    center.y + (this.random.nextDouble() - 0.5D) * spread,
                    center.z + (this.random.nextDouble() - 0.5D) * spread,
                    (this.random.nextDouble() - 0.5D) * 0.06D,
                    (this.random.nextDouble() - 0.5D) * 0.06D,
                    (this.random.nextDouble() - 0.5D) * 0.06D
            );
        }
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return target instanceof LivingEntity living
                && living.isAlive()
                && target != this.getOwner()
                && !(target instanceof InnocentAbyssEntity);
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        detonate(result.getLocation());
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.isFinale()) {
            Entity hit = result.getEntity();
            if (hit instanceof LivingEntity living && this.level() instanceof ServerLevel) {
                // フィナーレ接触攻撃力を2倍（16.0F -> 32.0F）に設定し、地面着弾まで貫通飛翔する
                living.hurt(this.damageSources().indirectMagic(this, this.getOwner()), 32.0F);
            }
            return;
        }
        detonate(result.getLocation());
    }

    private void detonate(Vec3 impactPos) {
        if (this.hasDetonated) {
            return;
        }
        this.hasDetonated = true;

        if (!(this.level() instanceof ServerLevel serverLevel)) {
            this.discard();
            return;
        }

        if (this.isFinale()) {
            detonateFinale(serverLevel, impactPos);
            return;
        }

        serverLevel.playSound(
                null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                2.8F, 1.10F
        );
        serverLevel.playSound(
                null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE,
                3.2F, 1.55F
        );

        serverLevel.sendParticles(ParticleTypes.FLASH, impactPos.x, impactPos.y, impactPos.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        serverLevel.sendParticles(ParticleTypes.END_ROD, impactPos.x, impactPos.y, impactPos.z, 70, 1.8D, 1.8D, 1.8D, 0.28D);
        serverLevel.sendParticles(ParticleTypes.FIREWORK, impactPos.x, impactPos.y, impactPos.z, 45, 1.5D, 1.5D, 1.5D, 0.32D);

        double directRadius = 6.5D;
        AABB directBox = new AABB(impactPos, impactPos).inflate(directRadius);
        Entity owner = this.getOwner();
        List<LivingEntity> directTargets = serverLevel.getEntitiesOfClass(
                LivingEntity.class, directBox,
                e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
        );
        for (LivingEntity target : directTargets) {
            target.hurt(this.damageSources().indirectMagic(this, owner), 14.0F);
        }

        RandomSource rand = serverLevel.getRandom();
        int shardCount = 32;
        Vec3 spawnOrigin = impactPos.add(0.0D, 0.9D, 0.0D);

        for (int i = 0; i < shardCount; i++) {
            double yaw = (Math.PI * 2.0D * i) / shardCount + (rand.nextDouble() - 0.5D) * 0.35D;
            double pitch = Math.toRadians(10.0D + rand.nextDouble() * 58.0D);
            double cosP = Math.cos(pitch);

            Vec3 shardDir = new Vec3(
                    Math.cos(yaw) * cosP,
                    Math.sin(pitch),
                    Math.sin(yaw) * cosP
            ).normalize();

            double shardSpeed = 0.90D + rand.nextDouble() * 0.85D;
            StarlightShardEntity shard = new StarlightShardEntity(serverLevel, owner, shardDir, shardSpeed);
            shard.setPos(spawnOrigin.x, spawnOrigin.y, spawnOrigin.z);
            serverLevel.addFreshEntity(shard);
        }

        this.discard();
    }

    private void detonateFinale(ServerLevel serverLevel, Vec3 impactPos) {
        this.impactAnchorPos = impactPos;
        this.setPos(impactPos.x, impactPos.y, impactPos.z);
        this.setDeltaMovement(Vec3.ZERO);

        // 盆地全体にとどろく重々しい低音の爆発轟音
        serverLevel.playSound(
                null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                14.0F, 0.45F
        );
        serverLevel.playSound(
                null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.HOSTILE,
                14.0F, 0.50F
        );
        serverLevel.playSound(
                null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE,
                14.0F, 0.65F
        );

        serverLevel.sendParticles(ParticleTypes.FLASH, impactPos.x, impactPos.y + 1.5D, impactPos.z, 8, 3.0D, 2.5D, 3.0D, 0.0D);
        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, impactPos.x, impactPos.y + 1.5D, impactPos.z, 6, 4.0D, 2.0D, 4.0D, 0.0D);
        serverLevel.sendParticles(ParticleTypes.END_ROD, impactPos.x, impactPos.y + 1.5D, impactPos.z, 260, 8.0D, 4.5D, 8.0D, 0.55D);

        // 爆心直撃ダメージ（半径 22.0ブロック）
        double directDamageRadius = 22.0D;
        AABB directBox = new AABB(impactPos, impactPos).inflate(directDamageRadius);
        Entity owner = this.getOwner();
        List<LivingEntity> directTargets = serverLevel.getEntitiesOfClass(
                LivingEntity.class, directBox,
                e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
        );
        for (LivingEntity victim : directTargets) {
            victim.hurt(this.damageSources().indirectMagic(this, owner), 32.0F);
        }

        // 第1波の衝撃波 ＋ 大量広域子弾を即時発生させ、第2波・第3波を予約する
        triggerFinaleWaveStage(serverLevel, 0);
        this.burstStageTicks = 0;
        this.entityData.set(IS_BURSTING, true);
    }

    /**
     * 3重の衝撃波（各波が半径64ブロックまで超高速膨張）と、広域まで届く大量の高速子弾を同時放出する
     */
    private void triggerFinaleWaveStage(ServerLevel serverLevel, int stage) {
        RandomSource rand = serverLevel.getRandom();
        Entity owner = this.getOwner();
        Vec3 spawnOrigin = this.impactAnchorPos.add(0.0D, 1.5D, 0.0D);

        // 1. 高速膨張する衝撃波エンティティ（1〜3重目）を召喚
        float waveMaxRadius = 64.0F + stage * 4.0F;
        StarlightShockwaveEntity shockwave = new StarlightShockwaveEntity(
                serverLevel, owner, this.impactAnchorPos, waveMaxRadius, stage
        );
        serverLevel.addFreshEntity(shockwave);

        // 2. 広域まで到達する大量・高速子弾（1段階48発 × 3段階 = 計144発）
        int shardCount = 48;
        double minPitchDeg = switch (stage) {
            case 0 -> 8.0D;
            case 1 -> 22.0D;
            default -> 36.0D;
        };
        double pitchSpanDeg = 20.0D;
        // 盆地の端まで届く高速初速（1.45 〜 2.55 blocks/tick）
        double baseSpeed = 1.45D + stage * 0.35D;

        serverLevel.sendParticles(ParticleTypes.FIREWORK, spawnOrigin.x, spawnOrigin.y, spawnOrigin.z, 80, 3.0D, 1.5D, 3.0D, 0.45D);

        for (int i = 0; i < shardCount; i++) {
            double yaw = (Math.PI * 2.0D * i) / shardCount + (rand.nextDouble() - 0.5D) * 0.28D;
            double pitch = Math.toRadians(minPitchDeg + rand.nextDouble() * pitchSpanDeg);
            double cosP = Math.cos(pitch);

            Vec3 shardDir = new Vec3(
                    Math.cos(yaw) * cosP,
                    Math.sin(pitch),
                    Math.sin(yaw) * cosP
            ).normalize();

            double shardSpeed = baseSpeed + rand.nextDouble() * 0.55D;
            StarlightShardEntity shard = new StarlightShardEntity(serverLevel, owner, shardDir, shardSpeed);
            shard.setPos(spawnOrigin.x, spawnOrigin.y, spawnOrigin.z);
            serverLevel.addFreshEntity(shard);
        }
    }

    private void spawnFinaleShardStage(ServerLevel serverLevel, int stage) {
        RandomSource rand = serverLevel.getRandom();
        Entity owner = this.getOwner();
        Vec3 spawnOrigin = this.impactAnchorPos.add(0.0D, 1.5D, 0.0D);

        int shardCount = 36;
        double minPitchDeg = switch (stage) {
            case 0 -> 10.0D;
            case 1 -> 26.0D;
            default -> 42.0D;
        };
        double pitchSpanDeg = 22.0D;
        double baseSpeed = 1.05D + stage * 0.35D;

        serverLevel.sendParticles(ParticleTypes.FIREWORK, spawnOrigin.x, spawnOrigin.y, spawnOrigin.z, 70, 2.5D, 1.5D, 2.5D, 0.38D);
        serverLevel.playSound(
                null, spawnOrigin.x, spawnOrigin.y, spawnOrigin.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                6.0F, 0.90F + stage * 0.20F
        );

        for (int i = 0; i < shardCount; i++) {
            double yaw = (Math.PI * 2.0D * i) / shardCount + (rand.nextDouble() - 0.5D) * 0.30D;
            double pitch = Math.toRadians(minPitchDeg + rand.nextDouble() * pitchSpanDeg);
            double cosP = Math.cos(pitch);

            Vec3 shardDir = new Vec3(
                    Math.cos(yaw) * cosP,
                    Math.sin(pitch),
                    Math.sin(yaw) * cosP
            ).normalize();

            double shardSpeed = baseSpeed + rand.nextDouble() * 0.55D;
            StarlightShardEntity shard = new StarlightShardEntity(serverLevel, owner, shardDir, shardSpeed);
            shard.setPos(spawnOrigin.x, spawnOrigin.y, spawnOrigin.z);
            serverLevel.addFreshEntity(shard);
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("Scale", this.getScale());
        tag.putFloat("RotSeed", this.getRotSeed());
        tag.putBoolean("IsLaunched", this.isLaunched());
        tag.putBoolean("IsFinale", this.isFinale());
        tag.putDouble("Speed", this.flightSpeed);
        if (this.assignedTargetUuid != null) {
            tag.putUUID("AssignedTarget", this.assignedTargetUuid);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("Scale")) this.entityData.set(SCALE, tag.getFloat("Scale"));
        if (tag.contains("RotSeed")) this.entityData.set(ROT_SEED, tag.getFloat("RotSeed"));
        if (tag.contains("IsLaunched")) this.entityData.set(IS_LAUNCHED, tag.getBoolean("IsLaunched"));
        if (tag.contains("IsFinale")) this.entityData.set(IS_FINALE, tag.getBoolean("IsFinale"));
        if (tag.contains("Speed")) this.flightSpeed = tag.getDouble("Speed");
        if (tag.hasUUID("AssignedTarget")) this.assignedTargetUuid = tag.getUUID("AssignedTarget");
    }
}