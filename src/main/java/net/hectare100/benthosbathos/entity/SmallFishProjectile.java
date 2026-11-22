package net.hectare100.benthosbathos.entity;

import io.redspace.ironsspellbooks.damage.DamageSources;
import io.redspace.ironsspellbooks.entity.spells.AbstractMagicProjectile;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public class SmallFishProjectile extends AbstractMagicProjectile {
    private static final EntityDataAccessor<Float> DATA_ROLL_ANGLE =
            SynchedEntityData.defineId(SmallFishProjectile.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_FISH_SCALE =
            SynchedEntityData.defineId(SmallFishProjectile.class, EntityDataSerializers.FLOAT);

    private static final int MAX_BOUNCES = 4;
    private static final int MAX_LIFETIME = 70; // 3.5秒で自動消滅

    private int bounceCount = 0;
    private final Set<UUID> hitEntities = new HashSet<>();

    public SmallFishProjectile(EntityType<? extends Projectile> entityType, Level level) {
        super(entityType, level);
        this.setNoGravity(true);
    }

    public SmallFishProjectile(Level level, LivingEntity shooter) {
        this(ModEntities.SMALL_FISH.get(), level);
        this.setOwner(shooter);
        // 発射時にロール角（-28° ～ +28°）と大きさ（0.75 ～ 1.30倍）をランダム設定
        this.setRollAngle((this.random.nextFloat() * 2.0f - 1.0f) * 28.0f);
        this.setFishScale(0.75f + this.random.nextFloat() * 0.55f);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ROLL_ANGLE, 0.0f);
        builder.define(DATA_FISH_SCALE, 1.0f);
    }

    public float getRollAngle() {
        return this.entityData.get(DATA_ROLL_ANGLE);
    }

    public void setRollAngle(float roll) {
        this.entityData.set(DATA_ROLL_ANGLE, roll);
    }

    public float getFishScale() {
        return this.entityData.get(DATA_FISH_SCALE);
    }

    public void setFishScale(float scale) {
        this.entityData.set(DATA_FISH_SCALE, scale);
        this.refreshDimensions(); // サイズ変更時に当たり判定を再計算
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_FISH_SCALE.equals(key)) {
            this.refreshDimensions(); // クライアント側でも同期されたサイズを当たり判定に反映
        }
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float scale = this.getFishScale();
        // 横幅: モデル平面の一辺 (1.35 * scale)、厚み: 平面に少し厚みを持たせた高さ (0.30 * scale)
        return EntityDimensions.scalable(1.35f * scale, 0.30f * scale);
    }

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide && this.tickCount > MAX_LIFETIME) {
            this.discard();
            return;
        }

        // 水流のように緩やかに弧を描くためのわずかな重力落下
        Vec3 motion = this.getDeltaMovement();
        this.setDeltaMovement(motion.x, motion.y - 0.08, motion.z);
        this.updateRotation();
    }

    @Override
    public void trailParticles() {
        if (this.level().isClientSide && this.random.nextFloat() < 0.25f) {
            this.level().addParticle(
                    ParticleTypes.BUBBLE,
                    this.getX(), this.getY(), this.getZ(),
                    0.0, 0.0, 0.0
            );
        }
    }

    @Override
    public void impactParticles(double x, double y, double z) {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SPLASH, x, y, z, 4, 0.12, 0.12, 0.12, 0.05);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, x, y, z, 2, 0.1, 0.1, 0.1, 0.03);
        }
    }

    @Override
    public float getSpeed() {
        return 1.35f;
    }

    @Override
    public Optional<Holder<SoundEvent>> getImpactSound() {
        return Optional.empty();
    }

    // 衝突対象フィルタ：術者本人と他の魚弾を除外し、同じ敵への二重ヒットを防止（PvP有効）
    @Override
    protected boolean canHitEntity(Entity target) {
        if (target == this.getOwner() || target instanceof SmallFishProjectile) {
            return false;
        }
        if (!(target instanceof LivingEntity living) || !living.isAlive() || !living.isAttackable()) {
            return false;
        }
        if (this.hitEntities.contains(target.getUUID())) {
            return false;
        }
        return super.canHitEntity(target);
    }

    // モブ命中時の処理：フレーム無視ダメージ＋50%で消滅（50%で貫通）
    // モブ命中時の処理：フレーム無視ダメージ＋低ピッチ死亡音＋50%で消滅（50%で貫通）
    @Override
    protected void onHitEntity(EntityHitResult hitResult) {
        if (!this.level().isClientSide) {
            Entity target = hitResult.getEntity();
            this.hitEntities.add(target.getUUID());

            // ダメージ前後で無敵時間をリセットし、弾幕の多段ヒットをすべて通す
            target.invulnerableTime = 0;
            DamageSources.applyDamage(
                    target,
                    this.getDamage(),
                    ModSpells.TORRENT_OF_LIFE.get().getDamageSource(this, this.getOwner())
            );
            target.invulnerableTime = 0;

            // ヒット時にピッチを下げた魚の死亡音を再生（ピッチ: 0.55 ～ 0.75）
            this.level().playSound(
                    null,
                    this.getX(), this.getY(), this.getZ(),
                    SoundEvents.COD_DEATH,
                    SoundSource.PLAYERS,
                    0.4f,
                    0.55f + this.random.nextFloat() * 0.2f
            );

            if (this.random.nextFloat() < 0.50f) {
                this.impactParticles(this.getX(), this.getY(), this.getZ());
                this.discard();
            }
        }
    }

    // ブロック命中時の処理：25%で消滅、75%で壁面反射
    @Override
    protected void onHitBlock(BlockHitResult hitResult) {
        if (!this.level().isClientSide) {
            if (this.random.nextFloat() < 0.05f || this.bounceCount >= MAX_BOUNCES) {
                this.impactParticles(hitResult.getLocation().x, hitResult.getLocation().y, hitResult.getLocation().z);
                this.discard();
                return;
            }

            this.bounceCount++;
            Direction face = hitResult.getDirection();
            Vec3 vel = this.getDeltaMovement();

            vel = switch (face.getAxis()) {
                case X -> new Vec3(-vel.x, vel.y, vel.z);
                case Y -> new Vec3(vel.x, -vel.y, vel.z);
                case Z -> new Vec3(vel.x, vel.y, -vel.z);
            };

            // 反発減衰（0.75倍）＋壁へのめり込み防止オフセット
            vel = vel.scale(0.75);
            Vec3 pushOut = Vec3.atLowerCornerOf(face.getNormal()).scale(0.06);
            this.setPos(this.getX() + pushOut.x, this.getY() + pushOut.y, this.getZ() + pushOut.z);
            this.setDeltaMovement(vel);
            this.updateRotation();

            if (this.bounceCount == 1) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.COD_FLOP, SoundSource.NEUTRAL, 0.35f, 1.2f + this.random.nextFloat() * 0.3f);
            }
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("RollAngle", this.getRollAngle());
        tag.putFloat("FishScale", this.getFishScale());
        tag.putInt("BounceCount", this.bounceCount);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("RollAngle")) this.setRollAngle(tag.getFloat("RollAngle"));
        if (tag.contains("FishScale")) this.setFishScale(tag.getFloat("FishScale"));
        this.bounceCount = tag.getInt("BounceCount");
    }
}