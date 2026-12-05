package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModParticles;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class StarlightShardEntity extends Projectile {

    // 状態定数（モブに刺さった場合のみ残留する）
    public static final int STATE_FLYING = 0;       // 飛翔中
    public static final int STATE_STUCK_MOB = 1;    // モブに突き刺さり、引っ張りながら移動中
    public static final int STATE_PINNED_MOB = 2;   // モブを連行したままブロックに刺さり、0.5秒間釘付け中

    // 生存・距離リミット（どんな状態でも確実に消える安全装置）
    private static final int MAX_TOTAL_LIFETIME_TICKS = 160; // 全状態共通の絶対寿命（8秒）
    private static final int MAX_FLIGHT_TICKS = 100;         // 未命中のまま飛翔できる上限（5秒）
    private static final int MAX_STUCK_MOB_TICKS = 60;       // モブ牽引の上限（3秒）
    private static final int BLOCK_PIN_DURATION_TICKS = 10;  // モブ連行時の壁・地面釘付け時間（0.5秒）
    private static final double ACTIVE_PLAYER_RANGE = 160.0D;// プレイヤーがこの範囲外に出たら即削除
    private static final double MAX_ATTACH_DISTANCE_SQR = 16.0D; // 対象から4m以上離れたら刺さり解除

    // 飛翔パラメータ（落下係数を抑えて遠くまで飛ぶ）
    private static final double GRAVITY_ACCEL = -0.0135D;
    private static final double AIR_DRAG = 0.996D;

    // モブ突き刺さり・牽引パラメータ
    private static final int STUCK_DAMAGE_INTERVAL = 5;      // 0.25秒ごとに継続ダメージ
    private static final float INITIAL_IMPACT_DAMAGE = 5.0F; // 突き刺さり初撃ダメージ
    private static final float STUCK_TICK_DAMAGE = 2.5F;     // 引きずり中の継続ダメージ
    private static final double PULL_ACCEL_PER_TICK = 0.16D; // 進行方向への牽引加速度
    private static final double MAX_PULL_SPEED = 1.25D;      // 牽引による最大移動速度

    private static final EntityDataAccessor<Integer> SHARD_STATE =
            SynchedEntityData.defineId(StarlightShardEntity.class, EntityDataSerializers.INT);

    @Nullable
    private UUID stuckTargetUUID;
    @Nullable
    private LivingEntity cachedStuckTarget;
    private Vec3 stuckOffset = Vec3.ZERO;
    private Vec3 pullDirection = new Vec3(0.0D, -0.25D, 1.0D);
    private Vec3 pinnedAnchorPos = Vec3.ZERO;
    private int stateTicks = 0;

    public StarlightShardEntity(EntityType<? extends StarlightShardEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    public StarlightShardEntity(Level level, @Nullable Entity owner, Vec3 direction, double speed) {
        this(ModEntities.STARLIGHT_SHARD.get(), level);
        this.setOwner(owner);
        Vec3 norm = direction.lengthSqr() > 1.0E-6D ? direction.normalize() : new Vec3(0.0D, 0.2D, 1.0D);
        this.pullDirection = norm;
        this.setDeltaMovement(norm.scale(speed));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SHARD_STATE, STATE_FLYING);
    }

    public int getShardState() {
        return this.entityData.get(SHARD_STATE);
    }

    public boolean isStuck() {
        return getShardState() != STATE_FLYING;
    }

    /**
     * 命中・突き刺さり対象を「プレイヤー・モンスター・動物」のみに限定
     */
    private boolean isValidShardTarget(@Nullable Entity entity) {
        if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()) {
            return false;
        }
        if (living == this.getOwner() || living instanceof InnocentAbyssEntity) {
            return false;
        }
        if (living instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return (living instanceof Enemy) || (living instanceof Animal);
    }

    /**
     * 刺さっている対象が有効かつ近くにいるか確認する（いなければ残り続ける処理をキャンセル）
     */
    @Nullable
    private LivingEntity resolveNearbyStuckTarget() {
        LivingEntity candidate = null;
        if (this.cachedStuckTarget != null && isValidShardTarget(this.cachedStuckTarget)) {
            candidate = this.cachedStuckTarget;
        } else if (this.stuckTargetUUID != null && this.level() instanceof ServerLevel serverLevel) {
            Entity found = serverLevel.getEntity(this.stuckTargetUUID);
            if (isValidShardTarget(found)) {
                this.cachedStuckTarget = (LivingEntity) found;
                candidate = this.cachedStuckTarget;
            }
        }

        if (candidate == null) {
            return null;
        }
        // 何らかの要因で対象が近くから離れた場合も残留をキャンセルする
        if (candidate.distanceToSqr(this) > MAX_ATTACH_DISTANCE_SQR) {
            return null;
        }
        return candidate;
    }

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide) {
            // 1. 全状態共通の絶対寿命チェック
            if (this.tickCount >= MAX_TOTAL_LIFETIME_TICKS) {
                this.discard();
                return;
            }
            // 2. ロード範囲・プレイヤー距離外チェック（近くにプレイヤーがいなければ即削除）
            if (this.tickCount % 10 == 0 && !this.level().hasNearbyAlivePlayer(this.getX(), this.getY(), this.getZ(), ACTIVE_PLAYER_RANGE)) {
                this.discard();
                return;
            }
        }

        int state = getShardState();
        if (state == STATE_STUCK_MOB) {
            tickStuckInMob();
            return;
        }
        if (state == STATE_PINNED_MOB) {
            tickPinnedMobInBlock();
            return;
        }

        if (!this.level().isClientSide && this.tickCount >= MAX_FLIGHT_TICKS) {
            this.discard();
            return;
        }

        // 落下係数を下げつつ空気抵抗を抑え、遠くまで伸びる放物線で飛翔する
        Vec3 vel = this.getDeltaMovement().scale(AIR_DRAG).add(0.0D, GRAVITY_ACCEL, 0.0D);
        this.setDeltaMovement(vel);
        if (vel.lengthSqr() > 1.0E-6D) {
            this.pullDirection = vel.normalize();
        }

        HitResult hitResult = ProjectileUtil.getHitResultOnMoveVector(this, this::canHitEntity);
        if (hitResult.getType() != HitResult.Type.MISS) {
            this.onHit(hitResult);
            return;
        }

        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);

        if (this.level().isClientSide && this.tickCount % 2 == 0) {
            this.level().addParticle(
                    ParticleTypes.END_ROD,
                    this.getX(), this.getY() + 0.15D, this.getZ(),
                    0.0D, 0.0D, 0.0D
            );
        }
    }

    /**
     * モブに突き刺さった状態：近くに対象がいる間だけ引っ張り続け、いなくなれば即削除
     */
    private void tickStuckInMob() {
        if (this.level().isClientSide) {
            if (this.tickCount % 3 == 0) {
                this.level().addParticle(
                        ParticleTypes.END_ROD,
                        this.getX() + (this.random.nextDouble() - 0.5D) * 0.4D,
                        this.getY() + 0.15D + (this.random.nextDouble() - 0.5D) * 0.4D,
                        this.getZ() + (this.random.nextDouble() - 0.5D) * 0.4D,
                        this.pullDirection.x * 0.12D,
                        this.pullDirection.y * 0.12D,
                        this.pullDirection.z * 0.12D
                );
            }
            return;
        }

        LivingEntity target = resolveNearbyStuckTarget();
        // 近くに当たった対象がいない・死亡した・時間上限に達した場合は残り続ける処理をキャンセルして削除
        if (target == null || this.stateTicks >= MAX_STUCK_MOB_TICKS) {
            shatterAndDiscard();
            return;
        }

        Vec3 prevShardPos = this.position();
        Vec3 embedPos = target.getBoundingBox().getCenter().add(this.stuckOffset);

        // 移動ベクトルにわずかな下向き成分を加え、やがて地面・壁へ到達するようにする
        this.pullDirection = this.pullDirection.add(0.0D, -0.012D, 0.0D).normalize();

        Vec3 currentVel = target.getDeltaMovement();
        double lift = target.onGround() ? 0.05D : 0.0D;
        Vec3 nextVel = currentVel.add(
                this.pullDirection.x * PULL_ACCEL_PER_TICK,
                this.pullDirection.y * PULL_ACCEL_PER_TICK + lift,
                this.pullDirection.z * PULL_ACCEL_PER_TICK
        );

        double speed = nextVel.length();
        if (speed > MAX_PULL_SPEED) {
            nextVel = nextVel.scale(MAX_PULL_SPEED / speed);
        }

        target.setDeltaMovement(nextVel);
        target.fallDistance = 0.0F;
        target.hurtMarked = true;

        this.setPos(embedPos.x, embedPos.y, embedPos.z);
        this.setDeltaMovement(Vec3.ZERO);

        // モブを連行したままブロック（地面・壁）に接触したか判定
        Vec3 probeStart = prevShardPos;
        Vec3 probeEnd = embedPos.add(this.pullDirection.scale(0.65D));
        BlockHitResult blockHit = this.level().clip(new ClipContext(
                probeStart, probeEnd,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this
        ));

        if (blockHit.getType() == HitResult.Type.BLOCK || target.horizontalCollision || target.verticalCollision) {
            Vec3 pinPos = blockHit.getType() == HitResult.Type.BLOCK ? blockHit.getLocation() : embedPos;
            enterPinnedMobState(pinPos, target);
            return;
        }

        // 一定間隔で無敵時間無視の継続ダメージを与える
        if (this.stateTicks > 0 && this.stateTicks % STUCK_DAMAGE_INTERVAL == 0) {
            Entity owner = this.getOwner();
            target.invulnerableTime = 0;
            target.hurt(this.damageSources().indirectMagic(this, owner), STUCK_TICK_DAMAGE);
            target.invulnerableTime = 0;

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        ParticleTypes.END_ROD,
                        embedPos.x, embedPos.y, embedPos.z,
                        3, 0.2D, 0.2D, 0.2D, 0.08D
                );
            }
        }

        this.stateTicks++;
    }

    /**
     * モブを連行してブロックに刺さった状態：スパークを出しながら0.5秒間釘付け（対象がいなくなれば即削除）
     */
    private void tickPinnedMobInBlock() {
        if (this.level().isClientSide) {
            return;
        }

        LivingEntity target = resolveNearbyStuckTarget();
        if (target == null || this.stateTicks >= BLOCK_PIN_DURATION_TICKS) {
            shatterAndDiscard();
            return;
        }

        Vec3 lockCenter = this.pinnedAnchorPos.subtract(this.stuckOffset);
        target.setDeltaMovement(Vec3.ZERO);
        target.setPos(lockCenter.x, lockCenter.y - target.getBbHeight() * 0.5D, lockCenter.z);
        target.fallDistance = 0.0F;
        target.hurtMarked = true;

        this.setPos(this.pinnedAnchorPos.x, this.pinnedAnchorPos.y, this.pinnedAnchorPos.z);
        this.setDeltaMovement(Vec3.ZERO);

        if (this.stateTicks % 2 == 0 && this.level() instanceof ServerLevel serverLevel) {
            spawnImpactSparks(serverLevel, this.pinnedAnchorPos, 4);
        }

        this.stateTicks++;
    }

    private void enterPinnedMobState(Vec3 pinLocation, LivingEntity target) {
        this.entityData.set(SHARD_STATE, STATE_PINNED_MOB);
        this.noPhysics = true;
        this.stateTicks = 0;
        this.pinnedAnchorPos = pinLocation;
        this.setPos(pinLocation.x, pinLocation.y, pinLocation.z);
        this.setDeltaMovement(Vec3.ZERO);

        target.setDeltaMovement(Vec3.ZERO);
        target.hurtMarked = true;

        playDullPierceSound(pinLocation, 0.85F);

        if (this.level() instanceof ServerLevel serverLevel) {
            spawnImpactSparks(serverLevel, pinLocation, 12);
        }
    }

    private void playDullPierceSound(Vec3 pos, float volume) {
        this.level().playSound(
                null, pos.x, pos.y, pos.z,
                SoundEvents.TRIDENT_HIT, SoundSource.HOSTILE,
                volume, 0.56F
        );
        this.level().playSound(
                null, pos.x, pos.y, pos.z,
                SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE,
                volume * 0.9F, 0.62F
        );
    }

    private void spawnImpactSparks(ServerLevel level, Vec3 center, int count) {
        RandomSource rand = level.getRandom();
        for (int i = 0; i < count; i++) {
            double u = rand.nextDouble() * 2.0D - 1.0D;
            double theta = rand.nextDouble() * Mth.TWO_PI;
            double r = Math.sqrt(Math.max(0.0D, 1.0D - u * u));

            double dx = r * Math.cos(theta);
            double dy = Math.abs(u) * 0.85D + 0.15D;
            double dz = r * Math.sin(theta);
            double speed = 0.25D + rand.nextDouble() * 0.45D;

            level.sendParticles(
                    ModParticles.ABYSSAL_SPARK.get(),
                    center.x + dx * 0.2D,
                    center.y + dy * 0.2D,
                    center.z + dz * 0.2D,
                    0,
                    dx * speed,
                    dy * speed,
                    dz * speed,
                    1.0D
            );
        }
    }

    private void shatterAndDiscard() {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(
                    null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE,
                    0.9F, 1.45F
            );
            serverLevel.sendParticles(
                    ParticleTypes.END_ROD,
                    this.getX(), this.getY() + 0.15D, this.getZ(),
                    6, 0.25D, 0.25D, 0.25D, 0.12D
            );
        }
        this.discard();
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (getShardState() != STATE_FLYING) {
            return false;
        }
        return isValidShardTarget(target);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (getShardState() != STATE_FLYING || this.level().isClientSide) {
            return;
        }

        if (!isValidShardTarget(result.getEntity())) {
            this.discard();
            return;
        }

        LivingEntity target = (LivingEntity) result.getEntity();

        Vec3 vel = this.getDeltaMovement();
        if (vel.lengthSqr() > 1.0E-6D) {
            this.pullDirection = vel.normalize();
        }

        this.stuckTargetUUID = target.getUUID();
        this.cachedStuckTarget = target;
        this.stateTicks = 0;

        Vec3 targetCenter = target.getBoundingBox().getCenter();
        Vec3 rawOffset = result.getLocation().subtract(targetCenter);
        double halfW = Math.max(0.25D, target.getBbWidth() * 0.45D);
        double halfH = Math.max(0.25D, target.getBbHeight() * 0.45D);
        this.stuckOffset = new Vec3(
                Mth.clamp(rawOffset.x, -halfW, halfW),
                Mth.clamp(rawOffset.y, -halfH, halfH),
                Mth.clamp(rawOffset.z, -halfW, halfW)
        );

        this.entityData.set(SHARD_STATE, STATE_STUCK_MOB);
        this.noPhysics = true;
        this.setDeltaMovement(Vec3.ZERO);

        Entity owner = this.getOwner();
        target.invulnerableTime = 0;
        target.hurt(this.damageSources().indirectMagic(this, owner), INITIAL_IMPACT_DAMAGE);
        target.invulnerableTime = 0;

        playDullPierceSound(result.getLocation(), 1.15F);

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(
                    ParticleTypes.END_ROD,
                    result.getLocation().x, result.getLocation().y, result.getLocation().z,
                    8, 0.2D, 0.2D, 0.2D, 0.14D
            );
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level().isClientSide) {
            return;
        }
        // 近くに当たったモブがいない（単体でブロックに当たった）場合は残留せず即削除
        if (this.level() instanceof ServerLevel serverLevel) {
            spawnImpactSparks(serverLevel, result.getLocation(), 6);
        }
        this.discard();
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 256.0D * 256.0D;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("ShardState", getShardState());
        tag.putInt("StateTicks", this.stateTicks);
        tag.putDouble("PullX", this.pullDirection.x);
        tag.putDouble("PullY", this.pullDirection.y);
        tag.putDouble("PullZ", this.pullDirection.z);
        tag.putDouble("OffX", this.stuckOffset.x);
        tag.putDouble("OffY", this.stuckOffset.y);
        tag.putDouble("OffZ", this.stuckOffset.z);
        tag.putDouble("PinX", this.pinnedAnchorPos.x);
        tag.putDouble("PinY", this.pinnedAnchorPos.y);
        tag.putDouble("PinZ", this.pinnedAnchorPos.z);
        if (this.stuckTargetUUID != null) {
            tag.putUUID("StuckTarget", this.stuckTargetUUID);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("ShardState")) {
            int st = tag.getInt("ShardState");
            this.entityData.set(SHARD_STATE, st);
            this.noPhysics = (st != STATE_FLYING);
        }
        if (tag.contains("StateTicks")) {
            this.stateTicks = tag.getInt("StateTicks");
        }
        if (tag.contains("PullX")) {
            this.pullDirection = new Vec3(tag.getDouble("PullX"), tag.getDouble("PullY"), tag.getDouble("PullZ"));
        }
        if (tag.contains("OffX")) {
            this.stuckOffset = new Vec3(tag.getDouble("OffX"), tag.getDouble("OffY"), tag.getDouble("OffZ"));
        }
        if (tag.contains("PinX")) {
            this.pinnedAnchorPos = new Vec3(tag.getDouble("PinX"), tag.getDouble("PinY"), tag.getDouble("PinZ"));
        }
        if (tag.hasUUID("StuckTarget")) {
            this.stuckTargetUUID = tag.getUUID("StuckTarget");
        }
    }
}