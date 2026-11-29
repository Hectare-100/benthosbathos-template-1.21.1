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
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class DismantlingRayEntity extends Entity {
    public static final int STATE_STANDBY  = 0; // 全13個が展開しきるまで空中で回転待機
    public static final int STATE_CHARGING = 1; // 標的ロック後・無追尾チャージ（1.0秒 = 20 tick）
    public static final int STATE_FIRING   = 2; // 立体展開＆距離連動の低速旋回追尾照射（3.0秒 = 60 tick）

    public static final int DEPLOY_ANIM_TICKS = 20;     // 召喚直後に魔法陣が開ききる時間（1.0秒）
    public static final int CHARGE_DURATION_TICKS = 20; // ロック後の無追尾時間（1.0秒）
    public static final int FIRE_DURATION_TICKS = 60;   // ビーム照射時間（3.0秒）

    private static final double MAX_BEAM_RANGE = 240.0D;
    // ビーム判定半径（3.60 ブロック）
    private static final double BEAM_HIT_RADIUS = 3.60D;

    // 地面上でのビーム追尾速度（blocks/tick）：5.5m/s 一定で掃引
    private static final double TARGET_SWEEP_SPEED_PER_TICK = 0.275D;
    private static final double MIN_TURN_RADIANS_PER_TICK = Math.toRadians(0.08D);
    private static final double MAX_TURN_RADIANS_PER_TICK = Math.toRadians(1.10D);

    // 無敵時間無視 ＆ 最大体力ベース割合ダメージ ＆ 50%アーマー貫通設定（4 tickごとにヒット）
    private static final int DAMAGE_INTERVAL_TICKS = 4;
    private static final float MAX_HP_DAMAGE_RATIO_PER_HIT = 0.12F; // 1ヒットあたり最大体力の12%
    private static final float MIN_DAMAGE_PER_HIT = 4.0F;           // 低HPモブ向けの最低保証ダメージ
    private static final float ARMOR_PENETRATION_RATIO = 0.50F;     // アーマー貫通率 50%

    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STATE_TICKS =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DIR_X =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DIR_Y =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DIR_Z =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> BEAM_LENGTH =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ROT_SEED =
            SynchedEntityData.defineId(DismantlingRayEntity.class, EntityDataSerializers.FLOAT);

    @Nullable
    private UUID ownerUUID;
    @Nullable
    private LivingEntity cachedOwner;

    @Nullable
    private UUID targetUUID;
    @Nullable
    private LivingEntity cachedTarget;

    private boolean finished = false;

    public DismantlingRayEntity(EntityType<? extends DismantlingRayEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.noCulling = true;
    }

    public DismantlingRayEntity(Level level, InnocentAbyssEntity owner, @Nullable LivingEntity target, Vec3 initialDir) {
        this(ModEntities.DISMANTLING_RAY.get(), level);
        this.ownerUUID = owner.getUUID();
        this.cachedOwner = owner;
        if (target != null) {
            this.targetUUID = target.getUUID();
            this.cachedTarget = target;
        }
        Vec3 norm = initialDir.lengthSqr() > 1.0E-6D ? initialDir.normalize() : new Vec3(0.0D, -1.0D, 0.0D);
        setRayDirection(norm);
        this.entityData.set(ROT_SEED, level.random.nextFloat() * 360.0F);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STATE, STATE_STANDBY);
        builder.define(STATE_TICKS, 0);
        builder.define(DIR_X, 0.0F);
        builder.define(DIR_Y, -1.0F);
        builder.define(DIR_Z, 0.0F);
        builder.define(BEAM_LENGTH, 75.0F);
        builder.define(ROT_SEED, 0.0F);
    }

    public int getRayState() {
        return this.entityData.get(STATE);
    }

    public int getStateTicks() {
        return this.entityData.get(STATE_TICKS);
    }

    public Vec3 getRayDirection() {
        return new Vec3(
                this.entityData.get(DIR_X),
                this.entityData.get(DIR_Y),
                this.entityData.get(DIR_Z)
        );
    }

    public void setRayDirection(Vec3 dir) {
        this.entityData.set(DIR_X, (float) dir.x);
        this.entityData.set(DIR_Y, (float) dir.y);
        this.entityData.set(DIR_Z, (float) dir.z);
    }

    public float getBeamLength() {
        return this.entityData.get(BEAM_LENGTH);
    }

    public float getRotSeed() {
        return this.entityData.get(ROT_SEED);
    }

    public boolean isFinished() {
        return this.finished || this.isRemoved();
    }

    public void triggerLockAndFire(@Nullable LivingEntity fallbackTarget) {
        if (getRayState() != STATE_STANDBY || this.finished) {
            return;
        }

        LivingEntity target = resolveTarget();
        if (target == null && fallbackTarget != null && fallbackTarget.isAlive() && !fallbackTarget.isRemoved()) {
            target = fallbackTarget;
            this.targetUUID = fallbackTarget.getUUID();
            this.cachedTarget = fallbackTarget;
        }
        if (target == null) {
            target = findNearestCombatTarget();
            if (target != null) {
                this.targetUUID = target.getUUID();
                this.cachedTarget = target;
            }
        }

        if (target != null && target.isAlive()) {
            Vec3 aimPoint = target.position().add(0.0D, 0.25D, 0.0D);
            Vec3 toTarget = aimPoint.subtract(this.position());
            if (toTarget.lengthSqr() > 1.0E-4D) {
                setRayDirection(toTarget.normalize());
            }
        }

        updateRayLength(getRayDirection());
        this.entityData.set(STATE, STATE_CHARGING);
        this.entityData.set(STATE_TICKS, 0);

        Vec3 pos = this.position();
        this.level().playSound(
                null, pos.x, pos.y, pos.z,
                SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE,
                5.0F, 1.55F
        );
    }

    @Nullable
    private LivingEntity findNearestCombatTarget() {
        LivingEntity owner = resolveOwner();
        AABB box = this.getBoundingBox().inflate(160.0D);
        List<LivingEntity> list = this.level().getEntitiesOfClass(
                LivingEntity.class, box,
                e -> {
                    if (!e.isAlive() || e.isRemoved() || e == owner || e instanceof InnocentAbyssEntity) {
                        return false;
                    }
                    if (e instanceof Player p) {
                        return !p.isCreative() && !p.isSpectator();
                    }
                    return owner instanceof InnocentAbyssEntity abyss
                            && abyss.getHateManager().isValidCombatTarget(e);
                }
        );
        return list.stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(this)))
                .orElse(null);
    }

    @Nullable
    private LivingEntity resolveOwner() {
        if (this.cachedOwner != null && !this.cachedOwner.isRemoved()) {
            return this.cachedOwner;
        }
        if (this.ownerUUID != null && this.level() instanceof ServerLevel serverLevel) {
            Entity entity = serverLevel.getEntity(this.ownerUUID);
            if (entity instanceof LivingEntity living) {
                this.cachedOwner = living;
                return living;
            }
        }
        return null;
    }

    @Nullable
    private LivingEntity resolveTarget() {
        if (this.cachedTarget != null && this.cachedTarget.isAlive() && !this.cachedTarget.isRemoved()) {
            return this.cachedTarget;
        }
        if (this.targetUUID != null && this.level() instanceof ServerLevel serverLevel) {
            Entity entity = serverLevel.getEntity(this.targetUUID);
            if (entity instanceof LivingEntity living && living.isAlive()) {
                this.cachedTarget = living;
                return living;
            }
        }
        return null;
    }

    @Override
    public void tick() {
        super.tick();

        if (this.level().isClientSide) {
            return;
        }

        LivingEntity owner = resolveOwner();
        if (owner != null && !owner.isAlive()) {
            this.finished = true;
            this.discard();
            return;
        }

        int currentState = getRayState();
        int ticks = getStateTicks();

        if (currentState == STATE_STANDBY) {
            LivingEntity target = resolveTarget();
            if (target != null && target.isAlive()) {
                Vec3 aimPoint = target.position().add(0.0D, 0.25D, 0.0D);
                Vec3 diff = aimPoint.subtract(this.position());
                if (diff.lengthSqr() > 1.0E-4D) {
                    setRayDirection(diff.normalize());
                }
            }

            if (ticks >= 360) {
                triggerLockAndFire(null);
                return;
            }
            if (ticks > 1200) {
                this.finished = true;
                this.discard();
                return;
            }
            this.entityData.set(STATE_TICKS, ticks + 1);
            return;
        }

        if (currentState == STATE_CHARGING) {
            if (ticks + 1 >= CHARGE_DURATION_TICKS) {
                this.entityData.set(STATE, STATE_FIRING);
                this.entityData.set(STATE_TICKS, 0);
                onBeginFiring();
            } else {
                this.entityData.set(STATE_TICKS, ticks + 1);
            }
            return;
        }

        // STATE_FIRING：3秒（60 tick）間、標的までの距離に応じた角速度で地面をなでるように追尾照射
        LivingEntity target = resolveTarget();
        Vec3 currentDir = getRayDirection();
        if (target != null) {
            Vec3 aimPoint = target.position().add(0.0D, 0.25D, 0.0D);
            Vec3 toTarget = aimPoint.subtract(this.position());
            double distanceToTarget = toTarget.length();
            if (distanceToTarget > 1.0E-2D) {
                Vec3 desiredDir = toTarget.scale(1.0D / distanceToTarget);
                // 距離 d が遠いほど角速度を小さくし、地面上での掃引速度を 5.5m/s 一定に保つ
                double adaptiveMaxRadians = Mth.clamp(
                        TARGET_SWEEP_SPEED_PER_TICK / distanceToTarget,
                        MIN_TURN_RADIANS_PER_TICK,
                        MAX_TURN_RADIANS_PER_TICK
                );
                currentDir = rotateTowards(currentDir, desiredDir, adaptiveMaxRadians);
                setRayDirection(currentDir);
            }
        }

        double actualLength = updateRayLength(currentDir);
        Vec3 start = this.position();
        Vec3 end = start.add(currentDir.scale(actualLength));

        if (ticks % DAMAGE_INTERVAL_TICKS == 0) {
            applyBeamDamage(start, end);
        }

        if (ticks % 6 == 0 && this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(
                    ParticleTypes.END_ROD,
                    end.x, end.y + 0.1D, end.z,
                    1, 0.05D, 0.05D, 0.05D, 0.01D
            );
        }

        if (ticks + 1 >= FIRE_DURATION_TICKS) {
            this.finished = true;
            this.discard();
        } else {
            this.entityData.set(STATE_TICKS, ticks + 1);
        }
    }

    private void onBeginFiring() {
        Vec3 pos = this.position();
        this.level().playSound(
                null, pos.x, pos.y, pos.z,
                SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE,
                6.0F, 1.65F
        );
        this.level().playSound(
                null, pos.x, pos.y, pos.z,
                SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE,
                4.5F, 1.45F
        );
    }

    private static Vec3 rotateTowards(Vec3 current, Vec3 target, double maxRadians) {
        double dot = Mth.clamp(current.dot(target), -1.0D, 1.0D);
        double angle = Math.acos(dot);
        if (angle <= maxRadians || angle < 1.0E-6D) {
            return target;
        }
        double t = maxRadians / angle;
        double sinAngle = Math.sin(angle);
        double w1 = Math.sin((1.0D - t) * angle) / sinAngle;
        double w2 = Math.sin(t * angle) / sinAngle;
        return current.scale(w1).add(target.scale(w2)).normalize();
    }

    private double updateRayLength(Vec3 dir) {
        Vec3 start = this.position();
        Vec3 maxEnd = start.add(dir.scale(MAX_BEAM_RANGE));
        BlockHitResult hit = this.level().clip(new ClipContext(
                start, maxEnd,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this
        ));
        double len = hit.getType() != HitResult.Type.MISS
                ? hit.getLocation().distanceTo(start)
                : MAX_BEAM_RANGE;
        this.entityData.set(BEAM_LENGTH, (float) len);
        return len;
    }

    private void applyBeamDamage(Vec3 start, Vec3 end) {
        LivingEntity owner = resolveOwner();
        boolean isGaming = (owner instanceof InnocentAbyssEntity abyss) && abyss.isGamingMode();
        float ratio = isGaming ? MAX_HP_DAMAGE_RATIO_PER_HIT * 1.25F : MAX_HP_DAMAGE_RATIO_PER_HIT;

        DamageSource armorCalcSource = owner != null
                ? this.damageSources().mobAttack(owner)
                : this.damageSources().generic();
        DamageSource bypassArmorSource = this.damageSources().sonicBoom(owner != null ? owner : this);

        AABB searchBox = new AABB(start, end).inflate(BEAM_HIT_RADIUS + 2.0D);
        List<LivingEntity> entities = this.level().getEntitiesOfClass(
                LivingEntity.class, searchBox,
                e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
        );

        for (LivingEntity target : entities) {
            if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
                continue;
            }
            AABB hitBox = target.getBoundingBox().inflate(BEAM_HIT_RADIUS);
            Optional<Vec3> clip = hitBox.clip(start, end);
            if (clip.isPresent() || hitBox.contains(start)) {
                target.invulnerableTime = 0;

                // 対象の最大体力をベースにした割合ダメージを算出
                float rawDamage = Math.max(MIN_DAMAGE_PER_HIT, target.getMaxHealth() * ratio);

                // アーマー値および防具強度を50%貫通した状態でダメージ軽減を計算
                float remainingArmorFactor = 1.0F - ARMOR_PENETRATION_RATIO;
                float effectiveArmor = target.getArmorValue() * remainingArmorFactor;
                float effectiveToughness = (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS) * remainingArmorFactor;
                float penetratedDamage = CombatRules.getDamageAfterAbsorb(
                        target, rawDamage, armorCalcSource, effectiveArmor, effectiveToughness
                );

                // 重複アーマー減算を防ぐため、防具貫通属性ソースで貫通後ダメージを適用
                target.hurt(bypassArmorSource, penetratedDamage);
                target.invulnerableTime = 0;
            }
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        Vec3 start = this.position();
        Vec3 end = start.add(getRayDirection().scale(getBeamLength()));
        return new AABB(start, end).inflate(30.0D);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 384.0D * 384.0D;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            this.ownerUUID = tag.getUUID("Owner");
        }
        if (tag.hasUUID("Target")) {
            this.targetUUID = tag.getUUID("Target");
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUUID != null) {
            tag.putUUID("Owner", this.ownerUUID);
        }
        if (this.targetUUID != null) {
            tag.putUUID("Target", this.targetUUID);
        }
    }
}