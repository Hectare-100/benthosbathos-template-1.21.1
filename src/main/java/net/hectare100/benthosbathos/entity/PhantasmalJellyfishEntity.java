package net.hectare100.benthosbathos.entity;

import io.redspace.ironsspellbooks.damage.DamageSources;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class PhantasmalJellyfishEntity extends PathfinderMob implements GeoEntity {
    // 4つの行動ステート
    public static final int STATE_COOLDOWN = 0; // デフォルト浮遊（idle）＆クールダウン待機
    public static final int STATE_WINDUP = 1;   // 攻撃開始前アニメーション（attack_start）
    public static final int STATE_FIRING = 2;   // ビーム照射中アニメーション（attack_beam）
    public static final int STATE_WINDDOWN = 3; // ビーム照射後アニメーション（attack_end）

    // =========================================================================
    // ★ ビーム発射位置・環状演出・距離調整用定数
    // =========================================================================
    private static final double BEAM_OFFSET_UP = 1.55;         // 海月の足元（Y=0）からのビーム発射高さ
    private static final double BEAM_OFFSET_FORWARD = 1.85;    // 海月本体から照射方向（前方）へ離す距離
    private static final double BEAM_RING_RADIUS = 1.45;       // 攻撃開始・撃ち始めに展開する環状パーティクルの基本半径

    private static final int WINDUP_TICKS = 14;                // 攻撃開始前アニメ時間（0.7秒）
    private static final int FIRING_TICKS = 50;                // ビーム照射時間（2.5秒）
    private static final int WINDDOWN_TICKS = 12;              // ビーム照射後アニメ時間（0.6秒）
    private static final int DAMAGE_INTERVAL_TICKS = 5;        // 0.25秒ごとに多段ヒット

    private static final double TARGET_LOCK_RANGE = 42.0;      // ターゲットをロック・追尾する有効距離
    private static final double MAX_BEAM_RANGE = 96.0;         // ビームが地面・ブロックに当たるまで伸びる最大距離
    private static final double TOO_CLOSE_DISTANCE = 9.5;      // 標的がこれより近いと斜め上方へ移動しながら照射する距離
    private static final double AIM_TRACK_SPEED = 0.16;        // 照準の低速追尾速度（blocks/tick）

    // GeckoLib アニメーション定義（4種類）
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation ANIM_ATTACK_START = RawAnimation.begin().thenPlay("attack_start");
    private static final RawAnimation ANIM_ATTACK_BEAM = RawAnimation.begin().thenLoop("attack_beam");
    private static final RawAnimation ANIM_ATTACK_END = RawAnimation.begin().thenPlay("attack_end");

    private static final EntityDataAccessor<Integer> DATA_AI_STATE =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_IS_FIRING =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_HIT_BLOCK =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_BEAM_START_X =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_START_Y =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_START_Z =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_END_X =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_END_Y =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_END_Z =
            SynchedEntityData.defineId(PhantasmalJellyfishEntity.class, EntityDataSerializers.FLOAT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerUUID;
    @Nullable
    private UUID targetUUID;

    private float beamDamagePerHit = 1.5f;
    private int maxLifetimeTicks = 300;
    private int stateTicks = 0;
    private int cooldownDuration = 30;

    // 召喚位置から積極的に発散するための方向ベクトル＆浮遊位相
    private double driftDirX = 0.0;
    private double driftDirY = 0.0;
    private double driftDirZ = 0.0;
    private float floatPhaseOffset = 0.0f;

    // ビーム照準の現在位置（低速追尾用）とクライアント補間・演出用変数
    private Vec3 currentAimPos = Vec3.ZERO;
    private Vec3 prevClientBeamStart = Vec3.ZERO;
    private Vec3 currentClientBeamStart = Vec3.ZERO;
    private Vec3 prevClientBeamEnd = Vec3.ZERO;
    private Vec3 currentClientBeamEnd = Vec3.ZERO;
    private int prevClientAiState = STATE_COOLDOWN;
    private int clientStateTicks = 0;

    public PhantasmalJellyfishEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.setNoGravity(true);
        this.noPhysics = false;
    }

    public PhantasmalJellyfishEntity(Level level, LivingEntity owner, @Nullable LivingEntity initialTarget, float maxHp, float beamDamagePerHit, int durationTicks, int spawnIndex, Vec3 outwardDir) {
        this(ModEntities.PHANTASMAL_JELLYFISH.get(), level);
        this.ownerUUID = owner.getUUID();
        if (initialTarget != null) {
            this.targetUUID = initialTarget.getUUID();
            this.currentAimPos = initialTarget.getBoundingBox().getCenter();
        }
        this.beamDamagePerHit = beamDamagePerHit;
        this.maxLifetimeTicks = Math.max(40, durationTicks);
        this.floatPhaseOffset = this.random.nextFloat() * (float) (Math.PI * 2.0);

        Vec3 horizOut = new Vec3(outwardDir.x, 0.0, outwardDir.z);
        if (horizOut.lengthSqr() < 1.0E-4) {
            double randAngle = this.random.nextDouble() * Math.PI * 2.0;
            horizOut = new Vec3(Math.cos(randAngle), 0.0, Math.sin(randAngle));
        } else {
            horizOut = horizOut.normalize();
        }
        this.driftDirX = horizOut.x;
        this.driftDirY = 0.015 + this.random.nextDouble() * 0.035;
        this.driftDirZ = horizOut.z;

        // 召喚直後は個体ごとに発射タイミングを少しずらす（12～35tick）
        this.cooldownDuration = 12 + spawnIndex * 5 + this.random.nextInt(12);

        var maxHealthAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            maxHealthAttr.setBaseValue(maxHp);
        }
        this.setHealth(maxHp);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9);
    }

    @SubscribeEvent
    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.PHANTASMAL_JELLYFISH.get(), createAttributes().build());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_AI_STATE, STATE_COOLDOWN);
        builder.define(DATA_IS_FIRING, false);
        builder.define(DATA_HIT_BLOCK, false);
        builder.define(DATA_BEAM_START_X, 0.0f);
        builder.define(DATA_BEAM_START_Y, 0.0f);
        builder.define(DATA_BEAM_START_Z, 0.0f);
        builder.define(DATA_BEAM_END_X, 0.0f);
        builder.define(DATA_BEAM_END_Y, 0.0f);
        builder.define(DATA_BEAM_END_Z, 0.0f);
    }

    public int getAiState() {
        return this.entityData.get(DATA_AI_STATE);
    }

    private void setAiState(int state) {
        this.entityData.set(DATA_AI_STATE, state);
        this.stateTicks = 0;
    }

    public boolean isFiring() {
        return this.entityData.get(DATA_IS_FIRING);
    }

    public boolean isHitBlock() {
        return this.entityData.get(DATA_HIT_BLOCK);
    }

    @Nullable
    public UUID getOwnerUUID() {
        return this.ownerUUID;
    }

    // ターゲットの再設定（クールダウン中・通常使用時のどちらでも呼び出される）
    public void assignNewTarget(LivingEntity newTarget) {
        this.targetUUID = newTarget.getUUID();
        this.currentAimPos = newTarget.getBoundingBox().getCenter();
        if (this.getAiState() == STATE_COOLDOWN) {
            this.cooldownDuration = Math.min(this.cooldownDuration, this.stateTicks + 6 + this.random.nextInt(8));
        }
    }

    private void setBeamPoints(Vec3 start, Vec3 end, boolean hitBlock) {
        this.entityData.set(DATA_BEAM_START_X, (float) start.x);
        this.entityData.set(DATA_BEAM_START_Y, (float) start.y);
        this.entityData.set(DATA_BEAM_START_Z, (float) start.z);
        this.entityData.set(DATA_BEAM_END_X, (float) end.x);
        this.entityData.set(DATA_BEAM_END_Y, (float) end.y);
        this.entityData.set(DATA_BEAM_END_Z, (float) end.z);
        this.entityData.set(DATA_HIT_BLOCK, hitBlock);
    }

    public Vec3 getSyncedBeamStartPos() {
        return new Vec3(
                this.entityData.get(DATA_BEAM_START_X),
                this.entityData.get(DATA_BEAM_START_Y),
                this.entityData.get(DATA_BEAM_START_Z)
        );
    }

    public Vec3 getSyncedBeamEndPos() {
        return new Vec3(
                this.entityData.get(DATA_BEAM_END_X),
                this.entityData.get(DATA_BEAM_END_Y),
                this.entityData.get(DATA_BEAM_END_Z)
        );
    }

    public Vec3 getInterpolatedBeamStartPos(float partialTick) {
        if (this.prevClientBeamStart.lengthSqr() < 1.0E-5) {
            return getSyncedBeamStartPos();
        }
        return this.prevClientBeamStart.lerp(this.currentClientBeamStart, partialTick);
    }

    public Vec3 getInterpolatedBeamEndPos(float partialTick) {
        if (this.prevClientBeamEnd.lengthSqr() < 1.0E-5) {
            return getSyncedBeamEndPos();
        }
        return this.prevClientBeamEnd.lerp(this.currentClientBeamEnd, partialTick);
    }

    // 海月本体から少し上＋前方へ離した空間発射位置を計算する
    private Vec3 computeBeamOriginWorld(Vec3 aimDir) {
        Vec3 baseCenter = new Vec3(this.getX(), this.getY() + BEAM_OFFSET_UP, this.getZ());
        Vec3 safeDir = aimDir.lengthSqr() > 1.0E-5 ? aimDir.normalize() : this.getLookAngle().normalize();
        Vec3 desiredOrigin = baseCenter.add(safeDir.scale(BEAM_OFFSET_FORWARD));

        BlockHitResult clip = this.level().clip(new ClipContext(
                baseCenter,
                desiredOrigin,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this
        ));
        return clip.getType() != HitResult.Type.MISS ? clip.getLocation() : desiredOrigin;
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
    public boolean hurt(DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker != null && this.ownerUUID != null) {
            if (attacker.getUUID().equals(this.ownerUUID)) {
                return false;
            }
            if (attacker instanceof PhantasmalJellyfishEntity otherJelly && this.ownerUUID.equals(otherJelly.ownerUUID)) {
                return false;
            }
        }
        return super.hurt(source, amount);
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public void tick() {
        super.tick();

        // クライアント側：ビーム補間・撃ち始めの環状発散リング・着弾爆発（爆発のみ）
        if (this.level().isClientSide) {
            int aiState = this.getAiState();
            if (aiState != this.prevClientAiState) {
                this.prevClientAiState = aiState;
                this.clientStateTicks = 0;
            } else {
                this.clientStateTicks++;
            }

            Vec3 syncedStart = getSyncedBeamStartPos();
            Vec3 syncedEnd = getSyncedBeamEndPos();

            if (this.isFiring()) {
                if (this.prevClientBeamEnd.lengthSqr() < 1.0E-5) {
                    this.prevClientBeamStart = syncedStart;
                    this.currentClientBeamStart = syncedStart;
                    this.prevClientBeamEnd = syncedEnd;
                    this.currentClientBeamEnd = syncedEnd;
                } else {
                    this.prevClientBeamStart = this.currentClientBeamStart;
                    this.currentClientBeamStart = syncedStart;
                    this.prevClientBeamEnd = this.currentClientBeamEnd;
                    this.currentClientBeamEnd = syncedEnd;
                }

                // 撃ち始め（照射開始から6tick＝0.3秒間）に広い環状パーティクルを外側へ発散させる
                Vec3 beamDir = syncedEnd.subtract(syncedStart);
                if (beamDir.lengthSqr() > 1.0E-5 && this.clientStateTicks <= 6) {
                    spawnExpandingRingParticles(syncedStart, beamDir.normalize(), true);
                }

                // ブロック（地面・壁）に当たっている場合は中くらいの爆発のみを発生
                if (this.isHitBlock()) {
                    spawnBlockMediumExplosionParticles(syncedEnd);
                }

                // ビームが命中しているエンティティ上に小さな爆発のみを発生
                spawnEntitySmallExplosionParticles(syncedStart, syncedEnd);
            } else {
                this.prevClientBeamStart = Vec3.ZERO;
                this.currentClientBeamStart = Vec3.ZERO;
                this.prevClientBeamEnd = Vec3.ZERO;
                this.currentClientBeamEnd = Vec3.ZERO;

                // 攻撃開始アニメーション（attack_start）中にも広い環状パーティクルを外側へ発散させる
                if (aiState == STATE_WINDUP && this.clientStateTicks % 2 == 0) {
                    Vec3 lookDir = this.getLookAngle().normalize();
                    Vec3 windupOrigin = computeBeamOriginWorld(lookDir);
                    spawnExpandingRingParticles(windupOrigin, lookDir, false);
                }
            }
            return;
        }

        // サーバー側：決められた持続時間が過ぎるまで漂い続け、時間切れで泡となって消滅
        if (this.tickCount >= this.maxLifetimeTicks) {
            this.vanishWithBubbles();
            return;
        }

        LivingEntity owner = resolveLivingEntity(this.ownerUUID);

        // ロック対象が死亡・消滅・別ディメンション移動したらターゲットをクリア（海月自体は漂い続ける）
        LivingEntity target = resolveLivingEntity(this.targetUUID);
        if (target == null || target.level().dimension() != this.level().dimension()) {
            this.targetUUID = null;
            target = null;
        }

        // 召喚されてから積極的に発散＋標的が近すぎる場合は斜め上方へ移動しながら照射する処理
        updateDispersingFloatMovement(target);

        // 対象がいる場合は、待機・予備動作・照射・照射後の全状態で常に対象の方向を凝視する
        if (target != null) {
            lookAtPoint(target.getBoundingBox().getCenter());
        } else {
            Vec3 vel = this.getDeltaMovement();
            if (vel.lengthSqr() > 1.0E-5) {
                float targetYaw = (float) (Mth.atan2(-vel.x, vel.z) * (180.0 / Math.PI));
                this.setYRot(Mth.rotLerp(0.08f, this.getYRot(), targetYaw));
                this.setXRot(Mth.lerp(0.10f, this.getXRot(), 0.0f));
                this.yBodyRot = this.getYRot();
                this.yHeadRot = this.getYRot();
            }
        }

        // 攻撃ステートマシン更新
        this.stateTicks++;
        switch (this.getAiState()) {
            case STATE_COOLDOWN -> tickCooldownState(target);
            case STATE_WINDUP -> tickWindupState(target);
            case STATE_FIRING -> tickFiringState(owner, target);
            case STATE_WINDDOWN -> tickWinddownState();
            default -> setAiState(STATE_COOLDOWN);
        }
    }

    // 召喚地点から外側へ積極的に発散しつつ、標的が近すぎると斜め上方へすこし移動する処理
    private void updateDispersingFloatMovement(@Nullable LivingEntity target) {
        double decay = Math.exp(-this.tickCount * 0.011);
        double outwardSpeed = 0.048 + 0.127 * decay;

        double swaySide = Mth.sin(this.tickCount * 0.06f + this.floatPhaseOffset) * 0.032;
        double sideX = -this.driftDirZ * swaySide;
        double sideZ = this.driftDirX * swaySide;

        double verticalSpread = this.tickCount < 50
                ? this.driftDirY * (1.0 - (this.tickCount / 50.0)) * 1.4
                : 0.0;
        double bobbingY = Mth.cos(this.tickCount * 0.08f + this.floatPhaseOffset) * 0.034;

        double moveX = this.driftDirX * outwardSpeed + sideX;
        double moveY = verticalSpread + bobbingY;
        double moveZ = this.driftDirZ * outwardSpeed + sideZ;

        // 標的が近すぎる場合（特にビーム照射中）、標的から離れる斜め上方方向へすこし移動しながら照射する
        if (target != null) {
            double dist = this.distanceTo(target);
            if (dist < TOO_CLOSE_DISTANCE) {
                double closeness = 1.0 - (dist / TOO_CLOSE_DISTANCE); // 近いほど 0.0〜1.0 で強まる
                // 照射中は斜め上方への回避移動を強調
                double stateScale = (this.getAiState() == STATE_FIRING) ? 1.0 : 0.45;

                Vec3 awayFromTarget = this.position().subtract(target.position());
                Vec3 awayHoriz = new Vec3(awayFromTarget.x, 0.0, awayFromTarget.z);
                if (awayHoriz.lengthSqr() < 1.0E-4) {
                    awayHoriz = new Vec3(this.driftDirX, 0.0, this.driftDirZ);
                } else {
                    awayHoriz = awayHoriz.normalize();
                }

                double retreatHorizSpeed = 0.095 * closeness * stateScale;
                double retreatUpSpeed = 0.085 * closeness * stateScale;

                moveX += awayHoriz.x * retreatHorizSpeed;
                moveY += retreatUpSpeed;
                moveZ += awayHoriz.z * retreatHorizSpeed;
            }
        }

        Vec3 desiredVel = new Vec3(moveX, moveY, moveZ);
        this.setDeltaMovement(this.getDeltaMovement().lerp(desiredVel, 0.25));
    }

    // 1. デフォルト浮遊（idle）＆クールダウン待機
    private void tickCooldownState(@Nullable LivingEntity target) {
        this.entityData.set(DATA_IS_FIRING, false);
        this.entityData.set(DATA_HIT_BLOCK, false);

        if (this.stateTicks >= this.cooldownDuration) {
            if (target != null && target.distanceToSqr(this) <= TARGET_LOCK_RANGE * TARGET_LOCK_RANGE) {
                this.currentAimPos = target.getBoundingBox().getCenter();
                this.setAiState(STATE_WINDUP);
            } else {
                this.stateTicks = Math.max(0, this.cooldownDuration - 8);
            }
        }
    }

    // 2. 攻撃開始前アニメーション（attack_start）再生 → 終わったらビーム照射へ
    private void tickWindupState(@Nullable LivingEntity target) {
        if (target == null || target.distanceToSqr(this) > TARGET_LOCK_RANGE * TARGET_LOCK_RANGE) {
            this.cooldownDuration = 15 + this.random.nextInt(15);
            this.setAiState(STATE_COOLDOWN);
            return;
        }

        this.currentAimPos = target.getBoundingBox().getCenter();

        if (this.stateTicks >= WINDUP_TICKS) {
            this.entityData.set(DATA_IS_FIRING, true);
            this.setAiState(STATE_FIRING);

            // ビーム発射時に ISS のサンビーム（sunbeam_impact）の強烈な音を鳴らす
            SoundEvent sunbeamSound = BuiltInRegistries.SOUND_EVENT
                    .getOptional(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "sunbeam_impact"))
                    .orElse(SoundEvents.BEACON_ACTIVATE);
            Vec3 soundOrigin = computeBeamOriginWorld(this.getLookAngle());
            this.level().playSound(null, soundOrigin.x, soundOrigin.y, soundOrigin.z,
                    sunbeamSound, SoundSource.PLAYERS, 1.45f, 1.0f);
        }
    }

    // 3. ビーム照射中（attack_beam）＆地面に当たるまで長く伸びる直線白ビーム
    private void tickFiringState(@Nullable LivingEntity owner, @Nullable LivingEntity target) {
        if (target == null || target.distanceToSqr(this) > TARGET_LOCK_RANGE * TARGET_LOCK_RANGE) {
            this.entityData.set(DATA_IS_FIRING, false);
            this.entityData.set(DATA_HIT_BLOCK, false);
            this.setAiState(STATE_WINDDOWN);
            return;
        }

        Vec3 desiredAim = target.getBoundingBox().getCenter();
        Vec3 toDesired = desiredAim.subtract(this.currentAimPos);
        double dist = toDesired.length();
        if (dist > AIM_TRACK_SPEED) {
            this.currentAimPos = this.currentAimPos.add(toDesired.scale(AIM_TRACK_SPEED / dist));
        } else {
            this.currentAimPos = desiredAim;
        }

        Vec3 baseCenter = new Vec3(this.getX(), this.getY() + BEAM_OFFSET_UP, this.getZ());
        Vec3 roughDir = this.currentAimPos.subtract(baseCenter);
        Vec3 beamDir = roughDir.lengthSqr() > 1.0E-5 ? roughDir.normalize() : this.getLookAngle().normalize();

        Vec3 beamOrigin = computeBeamOriginWorld(beamDir);

        // 地面やブロックにぶつかるまで MAX_BEAM_RANGE（96m）までビームを伸ばす
        Vec3 maxEnd = beamOrigin.add(beamDir.scale(MAX_BEAM_RANGE));
        BlockHitResult blockHit = this.level().clip(new ClipContext(
                beamOrigin,
                maxEnd,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this
        ));
        boolean hitBlock = blockHit.getType() != HitResult.Type.MISS;
        Vec3 actualEnd = hitBlock ? blockHit.getLocation() : maxEnd;

        this.setBeamPoints(beamOrigin, actualEnd, hitBlock);

        if (this.stateTicks % DAMAGE_INTERVAL_TICKS == 1) {
            applyBeamDamageAlongLine(owner, beamOrigin, actualEnd);
        }

        if (this.stateTicks >= FIRING_TICKS) {
            this.entityData.set(DATA_IS_FIRING, false);
            this.entityData.set(DATA_HIT_BLOCK, false);
            this.setAiState(STATE_WINDDOWN);
        }
    }

    // 4. ビーム照射後アニメーション（attack_end）再生 → 終わったらデフォルトの idle へ戻る
    private void tickWinddownState() {
        this.entityData.set(DATA_IS_FIRING, false);
        this.entityData.set(DATA_HIT_BLOCK, false);
        if (this.stateTicks >= WINDDOWN_TICKS) {
            this.cooldownDuration = 25 + this.random.nextInt(31);
            this.setAiState(STATE_COOLDOWN);
        }
    }

    private void applyBeamDamageAlongLine(@Nullable LivingEntity owner, Vec3 start, Vec3 end) {
        AABB lineBox = new AABB(start, end).inflate(1.0);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(
                LivingEntity.class,
                lineBox,
                e -> isValidTarget(owner, e)
        );

        LivingEntity safeAttacker = (owner != null && owner.level().dimension() == this.level().dimension()) ? owner : null;

        for (LivingEntity victim : candidates) {
            AABB expanded = victim.getBoundingBox().inflate(0.85);
            Optional<Vec3> hitClip = expanded.clip(start, end);
            if (expanded.contains(start) || hitClip.isPresent()) {
                victim.invulnerableTime = 0;
                DamageSources.applyDamage(
                        victim,
                        this.beamDamagePerHit,
                        ModSpells.PHANTASMAL_LIGHT_AXIS.get().getDamageSource(this, safeAttacker)
                );
                victim.invulnerableTime = 0;
            }
        }
    }

    // 敵に命中した際の「小さな爆発のみ」パーティクル（白い粒は出さない）
    private void spawnEntitySmallExplosionParticles(Vec3 start, Vec3 end) {
        AABB lineBox = new AABB(start, end).inflate(1.0);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(
                LivingEntity.class,
                lineBox,
                e -> e != this && e.isAlive() && e.isAttackable()
                        && (this.ownerUUID == null || !e.getUUID().equals(this.ownerUUID))
                        && !(e instanceof PhantasmalJellyfishEntity otherJelly
                        && this.ownerUUID != null && this.ownerUUID.equals(otherJelly.ownerUUID))
        );

        for (LivingEntity victim : candidates) {
            AABB expanded = victim.getBoundingBox().inflate(0.85);
            Optional<Vec3> hitClip = expanded.clip(start, end);
            Vec3 hitPos = null;
            if (expanded.contains(start)) {
                hitPos = victim.getBoundingBox().getCenter();
            } else if (hitClip.isPresent()) {
                hitPos = hitClip.get();
            }

            if (hitPos != null && this.tickCount % 3 == 0) {
                double ox = (this.random.nextDouble() - 0.5) * 0.45;
                double oy = (this.random.nextDouble() - 0.5) * 0.45;
                double oz = (this.random.nextDouble() - 0.5) * 0.45;
                this.level().addParticle(
                        ParticleTypes.EXPLOSION,
                        hitPos.x + ox, hitPos.y + oy, hitPos.z + oz,
                        1.0, 0.0, 0.0
                );
            }
        }
    }

    // 地面・ブロックに当たった際の「中くらいの爆発のみ」パーティクル（白い粒や煙は出さない）
    private void spawnBlockMediumExplosionParticles(Vec3 endPos) {
        if (this.tickCount % 3 == 0) {
            for (int i = 0; i < 4; i++) {
                double ox = (this.random.nextDouble() - 0.5) * 1.15;
                double oy = (this.random.nextDouble() - 0.5) * 1.15;
                double oz = (this.random.nextDouble() - 0.5) * 1.15;
                this.level().addParticle(
                        ParticleTypes.EXPLOSION,
                        endPos.x + ox, endPos.y + oy, endPos.z + oz,
                        1.0, 0.0, 0.0
                );
            }
        }
    }

    private boolean isValidTarget(@Nullable LivingEntity owner, LivingEntity candidate) {
        if (candidate == this || candidate == owner || !candidate.isAlive() || !candidate.isAttackable()) {
            return false;
        }
        if (this.ownerUUID != null && candidate.getUUID().equals(this.ownerUUID)) {
            return false;
        }
        if (candidate instanceof PhantasmalJellyfishEntity otherJelly
                && this.ownerUUID != null
                && this.ownerUUID.equals(otherJelly.ownerUUID)) {
            return false;
        }
        return true;
    }

    private void lookAtPoint(Vec3 point) {
        Vec3 eyeCenter = new Vec3(this.getX(), this.getY() + BEAM_OFFSET_UP, this.getZ());
        Vec3 diff = point.subtract(eyeCenter);
        double horiz = Math.sqrt(diff.x * diff.x + diff.z * diff.z);
        float yaw = (float) (Mth.atan2(-diff.x, diff.z) * (180.0 / Math.PI));
        float pitch = (float) (Mth.atan2(-diff.y, horiz) * (180.0 / Math.PI));
        this.setYRot(Mth.rotLerp(0.35f, this.getYRot(), yaw));
        this.setXRot(Mth.lerp(0.35f, this.getXRot(), pitch));
        this.yBodyRot = this.getYRot();
        this.yHeadRot = this.getYRot();
    }

    // 攻撃開始・撃ち始めに広い環状パーティクルを生成し、放射状に外側へ発散させる
    private void spawnExpandingRingParticles(Vec3 origin, Vec3 dir, boolean isFiringBurst) {
        Vec3 ref = Math.abs(dir.y) < 0.99 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = dir.cross(ref).normalize();
        Vec3 up = right.cross(dir).normalize();

        double spin = this.tickCount * 0.25;

        if (!isFiringBurst) {
            double radius = BEAM_RING_RADIUS * 0.95;
            double outwardSpeed = 0.085;
            int points = 14;
            for (int i = 0; i < points; i++) {
                double angle = spin + (2.0 * Math.PI * i) / points;
                Vec3 radialDir = right.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
                Vec3 pos = origin.add(radialDir.scale(radius));
                Vec3 vel = radialDir.scale(outwardSpeed).add(dir.scale(0.02));
                this.level().addParticle(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z);
            }
        } else {
            double outerRadius = BEAM_RING_RADIUS * 1.15;
            double innerRadius = BEAM_RING_RADIUS * 0.72;
            double outerSpeed = 0.16;
            double innerSpeed = 0.11;

            int outerPoints = 18;
            for (int i = 0; i < outerPoints; i++) {
                double angle = spin + (2.0 * Math.PI * i) / outerPoints;
                Vec3 radialDir = right.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
                Vec3 pos = origin.add(radialDir.scale(outerRadius));
                Vec3 vel = radialDir.scale(outerSpeed).add(dir.scale(0.04));
                this.level().addParticle(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z);
            }

            int innerPoints = 12;
            for (int i = 0; i < innerPoints; i++) {
                double angle = -spin * 1.3 + (2.0 * Math.PI * i) / innerPoints;
                Vec3 radialDir = right.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
                Vec3 pos = origin.add(radialDir.scale(innerRadius));
                Vec3 vel = radialDir.scale(innerSpeed).add(dir.scale(0.03));
                this.level().addParticle(ParticleTypes.GLOW, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z);
            }
        }
    }

    private void vanishWithBubbles() {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.END_ROD,
                    this.getX(), this.getY() + BEAM_OFFSET_UP, this.getZ(),
                    18, 0.75, 0.75, 0.75, 0.06);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP,
                    this.getX(), this.getY() + BEAM_OFFSET_UP, this.getZ(),
                    15, 0.75, 0.75, 0.75, 0.05);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.PLAYERS, 0.9f, 1.1f);
        this.discard();
    }

    @Override
    protected void tickDeath() {
        if (!this.level().isClientSide) {
            this.vanishWithBubbles();
        }
    }

    // --- GeckoLib アニメーション制御 ---
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", 3, this::animationPredicate));
    }

    private PlayState animationPredicate(AnimationState<PhantasmalJellyfishEntity> state) {
        return switch (this.getAiState()) {
            case STATE_WINDUP -> state.setAndContinue(ANIM_ATTACK_START);
            case STATE_FIRING -> state.setAndContinue(ANIM_ATTACK_BEAM);
            case STATE_WINDDOWN -> state.setAndContinue(ANIM_ATTACK_END);
            default -> state.setAndContinue(ANIM_IDLE);
        };
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.ownerUUID != null) tag.putUUID("OwnerUUID", this.ownerUUID);
        if (this.targetUUID != null) tag.putUUID("TargetUUID", this.targetUUID);
        tag.putFloat("BeamDamage", this.beamDamagePerHit);
        tag.putInt("MaxLifetime", this.maxLifetimeTicks);
        tag.putDouble("DriftDirX", this.driftDirX);
        tag.putDouble("DriftDirY", this.driftDirY);
        tag.putDouble("DriftDirZ", this.driftDirZ);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("OwnerUUID")) this.ownerUUID = tag.getUUID("OwnerUUID");
        if (tag.hasUUID("TargetUUID")) this.targetUUID = tag.getUUID("TargetUUID");
        this.beamDamagePerHit = tag.getFloat("BeamDamage");
        this.maxLifetimeTicks = tag.getInt("MaxLifetime");
        this.driftDirX = tag.getDouble("DriftDirX");
        this.driftDirY = tag.getDouble("DriftDirY");
        this.driftDirZ = tag.getDouble("DriftDirZ");
    }
}