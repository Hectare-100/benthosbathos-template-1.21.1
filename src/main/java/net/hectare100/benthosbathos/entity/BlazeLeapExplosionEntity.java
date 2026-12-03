package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class BlazeLeapExplosionEntity extends Entity {
    private static final EntityDataAccessor<Float> SCALE =
            SynchedEntityData.defineId(BlazeLeapExplosionEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SEED =
            SynchedEntityData.defineId(BlazeLeapExplosionEntity.class, EntityDataSerializers.FLOAT);

    public static final int MAX_LIFE_TICKS = 26;

    public BlazeLeapExplosionEntity(EntityType<? extends BlazeLeapExplosionEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public BlazeLeapExplosionEntity(Level level, Vec3 pos, float scale) {
        this(ModEntities.BLAZE_LEAP_EXPLOSION.get(), level);
        this.setPos(pos.x, pos.y, pos.z);
        this.setExplosionScale(scale);
        this.entityData.set(SEED, level.random.nextFloat() * 100.0F);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SCALE, 1.0F);
        builder.define(SEED, 0.0F);
    }

    public float getExplosionScale() {
        return this.entityData.get(SCALE);
    }

    public void setExplosionScale(float scale) {
        this.entityData.set(SCALE, scale);
    }

    public float getSeed() {
        return this.entityData.get(SEED);
    }

    @Override
    public void tick() {
        super.tick();

        if (this.tickCount == 1) {
            if (!this.level().isClientSide) {
                float s = this.getExplosionScale();
                // 重厚な爆発音と火薬の破裂音
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS,
                        Math.min(1.6F, 0.9F * s), 0.95F + this.random.nextFloat() * 0.25F);
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS,
                        Math.min(1.4F, 0.85F * s), 0.75F + this.random.nextFloat() * 0.2F);
            } else {
                // クライアント側：3D爆炎の周囲に飛び散る火花・溶岩粒パーティクル
                float s = this.getExplosionScale();
                int sparkCount = (int) (18 * s);
                for (int i = 0; i < sparkCount; i++) {
                    double vx = (this.random.nextDouble() - 0.5) * 0.65 * s;
                    double vy = (this.random.nextDouble() * 0.55 + 0.1) * s;
                    double vz = (this.random.nextDouble() - 0.5) * 0.65 * s;
                    this.level().addParticle(ParticleTypes.FLAME,
                            this.getX(), this.getY() + 0.2, this.getZ(), vx, vy, vz);
                }
                for (int i = 0; i < (int) (6 * s); i++) {
                    double vx = (this.random.nextDouble() - 0.5) * 0.4 * s;
                    double vy = (this.random.nextDouble() * 0.45 + 0.15) * s;
                    double vz = (this.random.nextDouble() - 0.5) * 0.4 * s;
                    this.level().addParticle(ParticleTypes.LAVA,
                            this.getX(), this.getY() + 0.2, this.getZ(), vx, vy, vz);
                }
            }
        }

        if (!this.level().isClientSide && this.tickCount >= MAX_LIFE_TICKS) {
            this.discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("Scale")) {
            this.setExplosionScale(tag.getFloat("Scale"));
        }
        if (tag.contains("Seed")) {
            this.entityData.set(SEED, tag.getFloat("Seed"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("Scale", this.getExplosionScale());
        tag.putFloat("Seed", this.getSeed());
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 16384.0D; // 128ブロック先まで描画
    }
}