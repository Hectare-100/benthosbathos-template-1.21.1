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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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

public class StarlightShockwaveEntity extends Entity {
    private static final EntityDataAccessor<Float> CURRENT_RADIUS =
            SynchedEntityData.defineId(StarlightShockwaveEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> MAX_RADIUS =
            SynchedEntityData.defineId(StarlightShockwaveEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> WAVE_INDEX =
            SynchedEntityData.defineId(StarlightShockwaveEntity.class, EntityDataSerializers.INT);

    private static final float EXPAND_SPEED_PER_TICK = 3.85F;
    private static final double CLOSE_SLOW_RADIUS = 18.0D;

    @Nullable
    private UUID ownerUuid = null;
    @Nullable
    private Entity cachedOwner = null;
    private final Set<UUID> hitEntities = new HashSet<>();
    private float prevRadius = 1.0F;

    public StarlightShockwaveEntity(EntityType<? extends StarlightShockwaveEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public StarlightShockwaveEntity(Level level, @Nullable Entity owner,
                                    Vec3 center, float maxRadius, int waveIndex) {
        this(ModEntities.STARLIGHT_SHOCKWAVE.get(), level);
        this.setPos(center.x, center.y, center.z);
        if (owner != null) {
            this.ownerUuid = owner.getUUID();
            this.cachedOwner = owner;
        }
        this.entityData.set(CURRENT_RADIUS, 1.5F);
        this.entityData.set(MAX_RADIUS, maxRadius);
        this.entityData.set(WAVE_INDEX, waveIndex);
        this.prevRadius = 1.5F;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CURRENT_RADIUS, 1.5F);
        builder.define(MAX_RADIUS, 62.0F);
        builder.define(WAVE_INDEX, 0);
    }

    public float getCurrentRadius() {
        return this.entityData.get(CURRENT_RADIUS);
    }

    public float getMaxRadius() {
        return this.entityData.get(MAX_RADIUS);
    }

    public int getWaveIndex() {
        return this.entityData.get(WAVE_INDEX);
    }

    @Nullable
    private Entity resolveOwner() {
        if (this.cachedOwner != null && !this.cachedOwner.isRemoved()) {
            return this.cachedOwner;
        }
        if (this.ownerUuid != null && this.level() instanceof ServerLevel serverLevel) {
            this.cachedOwner = serverLevel.getEntity(this.ownerUuid);
            return this.cachedOwner;
        }
        return null;
    }

    @Override
    public void tick() {
        super.tick();

        float current = this.getCurrentRadius();
        float max = this.getMaxRadius();
        this.prevRadius = current;

        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            if (this.tickCount == 1) {
                float pitch = 0.48F + this.getWaveIndex() * 0.08F;
                serverLevel.playSound(
                        null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                        12.0F, pitch
                );
                serverLevel.playSound(
                        null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE,
                        10.0F, 0.55F + this.getWaveIndex() * 0.07F
                );
            }

            applyShockwaveImpact(serverLevel, this.prevRadius, current);

            float next = current + EXPAND_SPEED_PER_TICK;
            if (next >= max) {
                this.discard();
                return;
            }
            this.entityData.set(CURRENT_RADIUS, next);
        } else {
            float next = Math.min(max, current + EXPAND_SPEED_PER_TICK);
            this.entityData.set(CURRENT_RADIUS, next);
            spawnRingParticles(next);
        }
    }

    private void applyShockwaveImpact(ServerLevel serverLevel, float innerR, float outerR) {
        double scanRadius = outerR + 3.0D;
        AABB box = new AABB(
                this.getX() - scanRadius, this.getY() - 6.0D, this.getZ() - scanRadius,
                this.getX() + scanRadius, this.getY() + 14.0D, this.getZ() + scanRadius
        );

        Entity owner = resolveOwner();
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
                LivingEntity.class, box,
                e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
        );

        double minHitDist = Math.max(0.0D, innerR - 2.5D);
        double maxHitDist = outerR + 2.5D;

        for (LivingEntity victim : targets) {
            if (this.hitEntities.contains(victim.getUUID())) {
                continue;
            }

            double dx = victim.getX() - this.getX();
            double dz = victim.getZ() - this.getZ();
            double horizDist = Math.sqrt(dx * dx + dz * dz);

            if (horizDist >= minHitDist && horizDist <= maxHitDist) {
                this.hitEntities.add(victim.getUUID());

                Vec3 pushDir = horizDist > 0.05D
                        ? new Vec3(dx / horizDist, 0.0D, dz / horizDist)
                        : new Vec3(1.0D, 0.0D, 0.0D);

                double knockbackHoriz = 3.25D;
                double knockbackVert = 0.95D;
                victim.setDeltaMovement(
                        victim.getDeltaMovement().x * 0.1D + pushDir.x * knockbackHoriz,
                        Math.max(victim.getDeltaMovement().y, knockbackVert),
                        victim.getDeltaMovement().z * 0.1D + pushDir.z * knockbackHoriz
                );
                victim.hurtMarked = true;

                victim.hurt(this.damageSources().indirectMagic(this, owner), 12.0F);

                if (horizDist <= CLOSE_SLOW_RADIUS) {
                    victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 2));
                }
            }
        }
    }

    private void spawnRingParticles(float radius) {
        int points = Mth.clamp((int) (radius * 1.4F), 16, 72);
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2.0D * i) / points + (this.tickCount * 0.15D);
            double px = this.getX() + Math.cos(angle) * radius;
            double pz = this.getZ() + Math.sin(angle) * radius;
            this.level().addParticle(
                    ParticleTypes.END_ROD,
                    px, this.getY() + 0.5D, pz,
                    Math.cos(angle) * 0.25D, 0.08D, Math.sin(angle) * 0.25D
            );
        }
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 256.0D * 256.0D;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("CurrentRadius")) this.entityData.set(CURRENT_RADIUS, tag.getFloat("CurrentRadius"));
        if (tag.contains("MaxRadius")) this.entityData.set(MAX_RADIUS, tag.getFloat("MaxRadius"));
        if (tag.contains("WaveIndex")) this.entityData.set(WAVE_INDEX, tag.getInt("WaveIndex"));
        if (tag.hasUUID("Owner")) this.ownerUuid = tag.getUUID("Owner");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("CurrentRadius", this.getCurrentRadius());
        tag.putFloat("MaxRadius", this.getMaxRadius());
        tag.putInt("WaveIndex", this.getWaveIndex());
        if (this.ownerUuid != null) {
            tag.putUUID("Owner", this.ownerUuid);
        }
    }
}