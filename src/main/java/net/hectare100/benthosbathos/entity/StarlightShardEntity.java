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

    // 状態定数
    public static final int STATE_FLYING = 0;       // 飛翔中
    public static final int STATE_STUCK_MOB = 1;    // モブに突き刺さり、ブロックに当たるまで引きずり中
    public static final int STATE_PINNED_BLOCK = 2; // ブロックに突き刺さり、0.5秒間釘付け中

    // 飛翔パラメータ（落下係数を抑えて遠くまで飛ぶ）
    private static final double GRAVITY_ACCEL = -0.0135D;
    private static final double AIR_DRAG = 0.996D;
    private static final int MAX_FLIGHT_TICKS = 260;

    // モブ突き刺さり・牽引パラメータ
    private static final int STUCK_DAMAGE_INTERVAL = 5;      // 0.25秒ごとに継続ダメージ
    private static final float INITIAL_IMPACT_DAMAGE = 5.0F; // 突き刺さり初撃ダメージ
    private static final float STUCK_TICK_DAMAGE = 2.5F;     // 引きずり中の継続ダメージ
    private static final double PULL_ACCEL_PER_TICK = 0.16D; // 進行方向への牽引加速度
    private static final double MAX_PULL_SPEED = 1.25D;      // 牽引による最大移動速度

    // ブロック着弾時の釘付け時間（0.5秒 = 10 tick）
    private static final int BLOCK_PIN_DURATION_TICKS = 10;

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

    @Nullable
    private LivingEntity resolveStuckTarget() {
        if (this.cachedStuckTarget != null && this.cachedStuckTarget.isAlive() && !this.cachedStuckTarget.isRemoved()) {
            return this.cachedStuckTarget;
        }
        if (this.stuckTargetUUID != null && this.level() instanceof ServerLevel serverLevel) {
            Entity found = serverLevel.getEntity(this.stuckTargetUUID);
            if (found instanceof LivingEntity living && living.isAlive()) {
                this.cachedStuckTarget = living;
                return living;
            }
        }
        return null;
    }

    @Override
    public void tick() {
        super.tick();

        int state = getShardState();
        if (state == STATE_STUCK_MOB) {
            tickStuckInMob();
            return;
        }
        if (state == STATE_PINNED_BLOCK) {
            tickPinnedInBlock();
            return;
        }

        if (!this.level().isClientSide && this.tickCount > MAX_FLIGHT_TICKS) {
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
     * モブに突き刺さった状態：ブロックに当たるまで消えずに進行方向へ引っ張り続ける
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

        LivingEntity target = resolveStuckTarget();
        // 連行中のモブが途中で死亡した場合は、元の飛翔方向へ再射出してブロックに当たるまで飛ぶ
        if (target == null || !target.isAlive() || target.isRemoved()) {
            this.stuckTargetUUID = null;
            this.cachedStuckTarget = null;
            this.entityData.set(SHARD_STATE, STATE_FLYING);
            this.noPhysics = false;
            this.setDeltaMovement(this.pullDirection.scale(0.85D));
            return;
        }

        Vec3 prevShardPos = this.position();
        Vec3 embedPos = target.getBoundingBox().getCenter().add(this.stuckOffset);

        // 移動ベクトルにわずかな下向き成分を加え、水平飛行でもやがて地面・壁へ到達するようにする
        this.pullDirection = this.pullDirection.add(0.0D, -0.008D, 0.0D).normalize();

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

        // 子弾またはモブの進行先がブロック（地面・壁）に接触したか判定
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
            enterPinnedInBlockState(pinPos);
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
                        4, 0.2D, 0.2D, 0.2D, 0.08D
                );
            }
        }

        this.stateTicks++;
    }

    /**
     * ブロックに刺さった状態：スパークを出しながら0.5秒間（10 tick）その場に釘付けにする
     */
    private void tickPinnedInBlock() {
        if (this.level().isClientSide) {
            return;
        }

        LivingEntity target = resolveStuckTarget();
        if (target != null && target.isAlive() && !target.isRemoved()) {
            // 0.5秒間、刺さった地点にモブを完全に釘付け固定する
            Vec3 lockCenter = this.pinnedAnchorPos.subtract(this.stuckOffset);
            target.setDeltaMovement(Vec3.ZERO);
            target.setPos(lockCenter.x, lockCenter.y - target.getBbHeight() * 0.5D, lockCenter.z);
            target.fallDistance = 0.0F;
            target.hurtMarked = true;
        }

        this.setPos(this.pinnedAnchorPos.x, this.pinnedAnchorPos.y, this.pinnedAnchorPos.z);
        this.setDeltaMovement(Vec3.ZERO);

        if (this.stateTicks % 2 == 0 && this.level() instanceof ServerLevel serverLevel) {
            spawnImpactSparks(serverLevel, this.pinnedAnchorPos, 5);
        }

        if (this.stateTicks >= BLOCK_PIN_DURATION_TICKS) {
            shatterAndDiscard();
            return;
        }

        this.stateTicks++;
    }

    private void enterPinnedInBlockState(Vec3 pinLocation) {
        this.entityData.set(SHARD_STATE, STATE_PINNED_BLOCK);
        this.noPhysics = true;
        this.stateTicks = 0;
        this.pinnedAnchorPos = pinLocation;
        this.setPos(pinLocation.x, pinLocation.y, pinLocation.z);
        this.setDeltaMovement(Vec3.ZERO);

        LivingEntity target = resolveStuckTarget();
        if (target != null && target.isAlive()) {
            target.setDeltaMovement(Vec3.ZERO);
            target.hurtMarked = true;
        }

        playDullPierceSound(pinLocation, 0.85F);

        if (this.level() instanceof ServerLevel serverLevel) {
            spawnImpactSparks(serverLevel, pinLocation, 14);
        }
    }

    private void playDullPierceSound(Vec3 pos, float volume) {
        // 「ドシュッ」という重く鈍い突き刺さり音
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
                    8, 0.25D, 0.25D, 0.25D, 0.12D
            );
        }
        this.discard();
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (getShardState() != STATE_FLYING) {
            return false;
        }
        if (!(target instanceof LivingEntity living) || !living.isAlive()) {
            return false;
        }
        if (target == this.getOwner() || target instanceof InnocentAbyssEntity) {
            return false;
        }
        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        return true;
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (getShardState() != STATE_FLYING || this.level().isClientSide) {
            return;
        }

        if (!(result.getEntity() instanceof LivingEntity target) || !target.isAlive()) {
            this.discard();
            return;
        }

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

        // 命中時の鈍い刺さり音
        playDullPierceSound(result.getLocation(), 1.15F);

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(
                    ParticleTypes.END_ROD,
                    result.getLocation().x, result.getLocation().y, result.getLocation().z,
                    10, 0.2D, 0.2D, 0.2D, 0.14D
            );
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (getShardState() != STATE_FLYING || this.level().isClientSide) {
            return;
        }
        // モブに当たらず直接ブロックへ刺さった場合もスパークを出して0.5秒間刺さり続ける
        enterPinnedInBlockState(result.getLocation());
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