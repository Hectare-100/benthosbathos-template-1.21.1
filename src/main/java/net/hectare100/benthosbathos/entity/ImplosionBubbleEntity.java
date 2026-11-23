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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public class ImplosionBubbleEntity extends Entity {
    public static final int PHASE_EXPANDING = 0; // 低速バウンド＋コア＆外殻の膨張＋二段階連行
    public static final int PHASE_IMPLODING = 1; // 球殻パーティクル残像＋急速収縮＋反転膨張

    private static final float INITIAL_CORE_RADIUS = 0.65f;
    private static final float INITIAL_OUTER_RADIUS = 0.04f; // 放った最初は見えないほど小さい
    private static final float FINAL_COLLAPSE_RADIUS = 0.12f;
    private static final int IMPLOSION_DURATION_TICKS = 16;  // 前半12tで急速収縮＋後半4tで爆発直前の反転膨張

    private static final EntityDataAccessor<Integer> DATA_PHASE =
            SynchedEntityData.defineId(ImplosionBubbleEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_CORE_RADIUS =
            SynchedEntityData.defineId(ImplosionBubbleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_OUTER_RADIUS =
            SynchedEntityData.defineId(ImplosionBubbleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_IMPLOSION_TICKS =
            SynchedEntityData.defineId(ImplosionBubbleEntity.class, EntityDataSerializers.INT);

    @Nullable
    private UUID ownerUUID;

    private float maxCoreRadius = 3.8f;
    private float maxOuterRadius = 5.9f;
    private int expandDurationTicks = 80;
    private int expandElapsedTicks = 0;
    private float explosionDamage = 24.0f;
    private float knockbackStrength = 2.6f;

    private float prevClientCoreRadius = INITIAL_CORE_RADIUS;
    private float prevClientOuterRadius = INITIAL_OUTER_RADIUS;
    private int prevClientImplosionTicks = 0;
    private int implosionTicks = 0;
    private Vec3 implosionCenter = Vec3.ZERO;

    public ImplosionBubbleEntity(EntityType<? extends ImplosionBubbleEntity> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = false;
        this.setNoGravity(true);
    }

    public ImplosionBubbleEntity(Level level, LivingEntity owner, float maxCoreRadius, float maxOuterRadius, int expandDurationTicks, float explosionDamage, float knockbackStrength) {
        this(ModEntities.IMPLOSION_BUBBLE.get(), level);
        this.ownerUUID = owner.getUUID();
        this.maxCoreRadius = Math.max(1.5f, maxCoreRadius);
        this.maxOuterRadius = Math.max(this.maxCoreRadius * 1.2f, maxOuterRadius);
        this.expandDurationTicks = Math.max(20, expandDurationTicks);
        this.explosionDamage = explosionDamage;
        this.knockbackStrength = knockbackStrength;
        this.setRadii(INITIAL_CORE_RADIUS, INITIAL_OUTER_RADIUS);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_PHASE, PHASE_EXPANDING);
        builder.define(DATA_CORE_RADIUS, INITIAL_CORE_RADIUS);
        builder.define(DATA_OUTER_RADIUS, INITIAL_OUTER_RADIUS);
        builder.define(DATA_IMPLOSION_TICKS, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (DATA_CORE_RADIUS.equals(key)) {
            this.refreshDimensions();
        }
        super.onSyncedDataUpdated(key);
    }

    // バウンドや物理衝突の当たり判定は常に「コア」を基準にする
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float r = Math.max(0.2f, getCoreRadius());
        return EntityDimensions.scalable(r * 2.0f, r * 2.0f);
    }

    public int getPhase() {
        return this.entityData.get(DATA_PHASE);
    }

    private void setPhase(int phase) {
        this.entityData.set(DATA_PHASE, phase);
    }

    public float getCoreRadius() {
        return this.entityData.get(DATA_CORE_RADIUS);
    }

    public float getOuterRadius() {
        return this.entityData.get(DATA_OUTER_RADIUS);
    }

    public int getImplosionTicks() {
        return this.entityData.get(DATA_IMPLOSION_TICKS);
    }

    private void setImplosionTicks(int ticks) {
        this.entityData.set(DATA_IMPLOSION_TICKS, ticks);
    }

    private void setRadii(float coreRadius, float outerRadius) {
        this.entityData.set(DATA_CORE_RADIUS, coreRadius);
        this.entityData.set(DATA_OUTER_RADIUS, outerRadius);
        this.refreshDimensions();
    }

    public float getInterpolatedCoreRadius(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientCoreRadius, this.getCoreRadius());
    }

    public float getInterpolatedOuterRadius(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientOuterRadius, this.getOuterRadius());
    }

    // 収縮フェーズの滑らかな進行率（0.0 = 収縮開始直後 ～ 1.0 = 爆発直前）
    public float getImplosionProgress(float partialTick) {
        if (this.getPhase() != PHASE_IMPLODING) {
            return 0.0f;
        }
        float interpolatedTicks = Mth.lerp(partialTick, (float) this.prevClientImplosionTicks, (float) this.getImplosionTicks());
        return Mth.clamp(interpolatedTicks / (float) IMPLOSION_DURATION_TICKS, 0.0f, 1.0f);
    }

    @Nullable
    private LivingEntity resolveOwner() {
        if (this.ownerUUID == null || !(this.level() instanceof ServerLevel serverLevel)) {
            return null;
        }
        Entity entity = serverLevel.getEntity(this.ownerUUID);
        return (entity instanceof LivingEntity living && living.isAlive()) ? living : null;
    }

    @Override
    public void tick() {
        this.prevClientCoreRadius = this.getCoreRadius();
        this.prevClientOuterRadius = this.getOuterRadius();
        this.prevClientImplosionTicks = this.getImplosionTicks();
        super.tick();

        int phase = this.getPhase();
        float coreRadius = this.getCoreRadius();
        float outerRadius = this.getOuterRadius();
        Vec3 center = this.getBoundingBox().getCenter();

        // クライアント側の常時パーティクル演出
        if (this.level().isClientSide) {
            if (phase == PHASE_EXPANDING) {
                if (this.tickCount % 2 == 0) {
                    float spawnR = Math.max(coreRadius, outerRadius);
                    double theta = this.random.nextDouble() * Math.PI * 2.0;
                    double phi = Math.acos(2.0 * this.random.nextDouble() - 1.0);
                    double px = center.x + spawnR * Math.sin(phi) * Math.cos(theta);
                    double py = center.y + spawnR * Math.cos(phi);
                    double pz = center.z + spawnR * Math.sin(phi) * Math.sin(theta);
                    this.level().addParticle(ParticleTypes.BUBBLE_POP, px, py, pz, 0.0, 0.02, 0.0);
                }
            } else if (phase == PHASE_IMPLODING) {
                for (int i = 0; i < 5; i++) {
                    double theta = this.random.nextDouble() * Math.PI * 2.0;
                    double phi = Math.acos(2.0 * this.random.nextDouble() - 1.0);
                    double spawnR = Math.max(Math.max(outerRadius, coreRadius) * 1.25, 0.8);
                    Vec3 offset = new Vec3(
                            spawnR * Math.sin(phi) * Math.cos(theta),
                            spawnR * Math.cos(phi),
                            spawnR * Math.sin(phi) * Math.sin(theta)
                    );
                    Vec3 spawnPos = center.add(offset);
                    Vec3 pullVel = offset.scale(-0.22);
                    this.level().addParticle(ParticleTypes.END_ROD, spawnPos.x, spawnPos.y, spawnPos.z, pullVel.x, pullVel.y, pullVel.z);
                }
            }
            return;
        }

        // --- サーバー側ロジック ---
        LivingEntity owner = resolveOwner();

        if (phase == PHASE_EXPANDING) {
            tickExpandingPhase(owner);
        } else {
            tickImplodingPhase(owner);
        }
    }

    // フェーズ1：コア基準の低速バウンド ＋ コア＆外殻バブルの膨張 ＋ 二段階連行（コア強・外殻弱）
    private void tickExpandingPhase(@Nullable LivingEntity owner) {
        Vec3 prevVel = this.getDeltaMovement();
        Vec3 nextVel = prevVel.add(0.0, -0.012, 0.0).scale(0.992);
        this.setDeltaMovement(nextVel);

        this.move(MoverType.SELF, this.getDeltaMovement());

        Vec3 afterMoveVel = this.getDeltaMovement();
        double bounceX = afterMoveVel.x;
        double bounceY = afterMoveVel.y;
        double bounceZ = afterMoveVel.z;
        boolean bounced = false;

        if (this.horizontalCollision) {
            if (Math.abs(afterMoveVel.x) < Math.abs(nextVel.x) * 0.5) {
                bounceX = -nextVel.x * 0.86;
                bounced = true;
            }
            if (Math.abs(afterMoveVel.z) < Math.abs(nextVel.z) * 0.5) {
                bounceZ = -nextVel.z * 0.86;
                bounced = true;
            }
        }
        if (this.verticalCollision) {
            bounceY = -nextVel.y * 0.86;
            if (nextVel.y < 0.0 && bounceY < 0.22) {
                bounceY = 0.22;
            }
            bounced = true;
        }

        if (bounced) {
            this.setDeltaMovement(bounceX, bounceY, bounceZ);
            if (this.tickCount % 4 == 0) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_INSIDE, SoundSource.PLAYERS, 0.65f, 1.35f);
            }
        }

        this.expandElapsedTicks++;
        float progress = Mth.clamp(this.expandElapsedTicks / (float) this.expandDurationTicks, 0.0f, 1.0f);

        float nextCoreRadius = Mth.lerp(progress, INITIAL_CORE_RADIUS, this.maxCoreRadius);
        float outerCurve = 1.0f - (float) Math.pow(1.0f - progress, 2.4);
        float nextOuterRadius = Mth.lerp(outerCurve, INITIAL_OUTER_RADIUS, this.maxOuterRadius);

        this.setRadii(nextCoreRadius, nextOuterRadius);

        Vec3 center = this.getBoundingBox().getCenter();
        Vec3 bubbleVel = this.getDeltaMovement();

        double maxSearchRadius = Math.max(nextCoreRadius, nextOuterRadius) + 0.35;
        AABB searchBox = new AABB(center, center).inflate(maxSearchRadius);
        List<LivingEntity> nearbyEntities = this.level().getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                e -> isValidVictim(owner, e)
        );

        for (LivingEntity victim : nearbyEntities) {
            Vec3 victimCenter = victim.getBoundingBox().getCenter();
            Vec3 toCenter = center.subtract(victimCenter);
            double dist = toCenter.length();
            double halfWidth = victim.getBbWidth() * 0.45;
            double touchCoreDist = nextCoreRadius + halfWidth;
            double touchOuterDist = nextOuterRadius + halfWidth;

            if (dist <= touchCoreDist) {
                victim.fallDistance = 0.0f;

                Vec3 dirToCenter = dist > 1.0E-4 ? toCenter.scale(1.0 / dist) : Vec3.ZERO;
                double pullStrength = 0.075 + 0.045 * Mth.clamp(dist / Math.max(0.5, touchCoreDist), 0.0, 1.0);

                Vec3 victimVel = victim.getDeltaMovement();
                Vec3 carriedVel = new Vec3(
                        victimVel.x * 0.72 + bubbleVel.x * 0.42 + dirToCenter.x * pullStrength,
                        victimVel.y * 0.72 + bubbleVel.y * 0.42 + dirToCenter.y * pullStrength + 0.025,
                        victimVel.z * 0.72 + bubbleVel.z * 0.42 + dirToCenter.z * pullStrength
                );
                victim.setDeltaMovement(carriedVel);
                victim.hurtMarked = true;
            } else if (dist <= touchOuterDist) {
                Vec3 dirToCenter = dist > 1.0E-4 ? toCenter.scale(1.0 / dist) : Vec3.ZERO;
                double outerRatio = Mth.clamp((dist - touchCoreDist) / Math.max(0.1, touchOuterDist - touchCoreDist), 0.0, 1.0);

                double carryFactor = Mth.lerp(outerRatio, 0.16, 0.08);
                double gentlePull = Mth.lerp(outerRatio, 0.022, 0.008);

                Vec3 victimVel = victim.getDeltaMovement();
                Vec3 carriedVel = new Vec3(
                        victimVel.x * 0.88 + bubbleVel.x * carryFactor + dirToCenter.x * gentlePull,
                        victimVel.y * 0.92 + bubbleVel.y * (carryFactor * 0.5) + dirToCenter.y * gentlePull + 0.008,
                        victimVel.z * 0.88 + bubbleVel.z * carryFactor + dirToCenter.z * gentlePull
                );
                victim.setDeltaMovement(carriedVel);
                victim.hurtMarked = true;
            }
        }

        if (this.expandElapsedTicks >= this.expandDurationTicks) {
            beginImplosionPhase(center, nextCoreRadius, nextOuterRadius);
        }
    }

    // 急速収縮開始：ピッチの高い軽快な爆発音（破裂音）を鳴らし、高密度球状パーティクルを残す
    private void beginImplosionPhase(Vec3 center, float coreShellRadius, float outerShellRadius) {
        this.setPhase(PHASE_IMPLODING);
        this.implosionTicks = 0;
        this.setImplosionTicks(0);
        this.implosionCenter = center;
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
        this.fallDistance = 0.0f;

        if (this.level() instanceof ServerLevel serverLevel) {
            double goldenAngle = Math.PI * (3.0 - Math.sqrt(5.0));

            // 外殻パーティクル（密度10倍）
            int outerPoints = Math.round((34 + outerShellRadius * 6) * 10);
            for (int i = 0; i < outerPoints; i++) {
                double y = 1.0 - (i / (double) (outerPoints - 1)) * 2.0;
                double rAtY = Math.sqrt(Math.max(0.0, 1.0 - y * y));
                double theta = goldenAngle * i;

                double px = center.x + Math.cos(theta) * rAtY * outerShellRadius;
                double py = center.y + y * outerShellRadius;
                double pz = center.z + Math.sin(theta) * rAtY * outerShellRadius;

                serverLevel.sendParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.0, 0.0, 0.0, 0.0);
            }

            // 内殻パーティクル（密度10倍）
            int corePoints = Math.round((20 + coreShellRadius * 5) * 10);
            for (int i = 0; i < corePoints; i++) {
                double y = 1.0 - (i / (double) (corePoints - 1)) * 2.0;
                double rAtY = Math.sqrt(Math.max(0.0, 1.0 - y * y));
                double theta = goldenAngle * i + 0.5;

                double px = center.x + Math.cos(theta) * rAtY * coreShellRadius;
                double py = center.y + y * coreShellRadius;
                double pz = center.z + Math.sin(theta) * rAtY * coreShellRadius;

                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, py, pz, 1, 0.02, 0.02, 0.02, 0.0);
            }
        }

        this.level().playSound(null, center.x, center.y, center.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.15f, 1.95f);
        this.level().playSound(null, center.x, center.y, center.z,
                SoundEvents.TRIDENT_RETURN, SoundSource.PLAYERS, 0.75f, 0.75f);
    }

    // フェーズ2：外側の泡はより速く収縮し、コアは極限まで急速収縮したのち爆発直前に反転膨張する
    private void tickImplodingPhase(@Nullable LivingEntity owner) {
        this.implosionTicks++;
        this.setImplosionTicks(this.implosionTicks);
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
        this.fallDistance = 0.0f;

        float progress = Mth.clamp(this.implosionTicks / (float) IMPLOSION_DURATION_TICKS, 0.0f, 1.0f);

        // 1. 外側の泡：コアよりも速く（全体の60%時点で）一気に中心へ収縮しきる
        float outerPhase = Mth.clamp(progress / 0.60f, 0.0f, 1.0f);
        float newOuterRadius = Mth.lerp(outerPhase * outerPhase, this.maxOuterRadius, FINAL_COLLAPSE_RADIUS);

        // 2. コア：前半75%で極限まで急速収縮し、爆発直前の後半25%で反転して急膨張する
        float newCoreRadius;
        if (progress < 0.75f) {
            float shrinkPhase = progress / 0.75f;
            newCoreRadius = Mth.lerp(shrinkPhase * shrinkPhase, this.maxCoreRadius, 0.14f);
        } else {
            float reboundPhase = (progress - 0.75f) / 0.25f;
            float easedRebound = 1.0f - (1.0f - reboundPhase) * (1.0f - reboundPhase);
            float reboundPeakRadius = Math.max(1.45f, this.maxCoreRadius * 0.45f);
            newCoreRadius = Mth.lerp(easedRebound, 0.14f, reboundPeakRadius);
        }

        this.setRadii(newCoreRadius, newOuterRadius);

        if (this.implosionCenter.lengthSqr() > 1.0E-5) {
            this.setPos(this.implosionCenter.x, this.implosionCenter.y - newCoreRadius, this.implosionCenter.z);
        }

        Vec3 center = this.implosionCenter.lengthSqr() > 1.0E-5
                ? this.implosionCenter
                : this.getBoundingBox().getCenter();

        double outerRange = this.maxOuterRadius;
        AABB pullBox = new AABB(center, center).inflate(outerRange);
        List<LivingEntity> affected = this.level().getEntitiesOfClass(
                LivingEntity.class,
                pullBox,
                e -> isValidVictim(owner, e) && e.getBoundingBox().getCenter().distanceToSqr(center) <= outerRange * outerRange
        );

        for (LivingEntity victim : affected) {
            Vec3 victimCenter = victim.getBoundingBox().getCenter();
            Vec3 toCenter = center.subtract(victimCenter);
            double dist = toCenter.length();
            if (dist <= 0.05) {
                continue;
            }

            Vec3 dir = toCenter.scale(1.0 / dist);
            if (dist <= this.maxCoreRadius) {
                double strongPullSpeed = Math.min(dist * 0.55, 0.85);
                victim.setDeltaMovement(dir.scale(strongPullSpeed));
            } else {
                double outerRatio = Mth.clamp((dist - this.maxCoreRadius) / Math.max(0.1, outerRange - this.maxCoreRadius), 0.0, 1.0);
                double outerPullAccel = Mth.lerp(outerRatio, 0.20, 0.135);

                Vec3 currentVel = victim.getDeltaMovement();
                victim.setDeltaMovement(
                        currentVel.x * 0.78 + dir.x * outerPullAccel,
                        currentVel.y * 0.78 + dir.y * outerPullAccel + 0.035,
                        currentVel.z * 0.78 + dir.z * outerPullAccel
                );
            }
            victim.fallDistance = 0.0f;
            victim.hurtMarked = true;
        }

        if (this.implosionTicks >= IMPLOSION_DURATION_TICKS) {
            detonateImplosion(owner, center);
        }
    }

    // フェーズ3：完全収縮＆反転膨張直後の大爆発（中心100%から外縁約5%までしっかり減衰）
    private void detonateImplosion(@Nullable LivingEntity owner, Vec3 center) {
        double blastRadius = this.maxOuterRadius;

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 2, 0.3, 0.3, 0.3, 0.0);
            serverLevel.sendParticles(ParticleTypes.FLASH, center.x, center.y, center.z, 1, 0.0, 0.0, 0.0, 0.0);

            int burstCount = Math.round(140 + this.maxOuterRadius * 24);
            for (int i = 0; i < burstCount; i++) {
                double theta = this.random.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * this.random.nextDouble() - 1.0);
                double speed = 0.50 + this.random.nextDouble() * 1.05;

                double vx = Math.sin(phi) * Math.cos(theta) * speed;
                double vy = Math.cos(phi) * speed;
                double vz = Math.sin(phi) * Math.sin(theta) * speed;

                serverLevel.sendParticles(ParticleTypes.END_ROD, center.x, center.y, center.z, 0, vx, vy, vz, 1.0);
            }

            serverLevel.sendParticles(ParticleTypes.POOF, center.x, center.y, center.z, 90, 0.7, 0.7, 0.7, 0.60);
            serverLevel.sendParticles(ParticleTypes.CLOUD, center.x, center.y, center.z, 50, 0.9, 0.9, 0.9, 0.38);
        }

        this.level().playSound(null, center.x, center.y, center.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 2.2f, 0.85f);
        this.level().playSound(null, center.x, center.y, center.z,
                SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 1.8f, 1.25f);

        AABB blastBox = new AABB(center, center).inflate(blastRadius);
        List<LivingEntity> hitEntities = this.level().getEntitiesOfClass(
                LivingEntity.class,
                blastBox,
                e -> isValidVictim(owner, e)
        );

        LivingEntity safeAttacker = (owner != null && owner.level().dimension() == this.level().dimension()) ? owner : null;

        for (LivingEntity victim : hitEntities) {
            Vec3 victimCenter = victim.getBoundingBox().getCenter();
            Vec3 diff = victimCenter.subtract(center);
            double dist = diff.length();

            if (dist <= blastRadius) {
                float damageFalloff;
                if (dist <= this.maxCoreRadius) {
                    float coreRatio = (float) Mth.clamp(dist / Math.max(0.1, this.maxCoreRadius), 0.0, 1.0);
                    damageFalloff = Mth.lerp(coreRatio, 1.0f, 0.55f);
                } else {
                    float outerRatio = (float) Mth.clamp((dist - this.maxCoreRadius) / Math.max(0.1, blastRadius - this.maxCoreRadius), 0.0, 1.0);
                    float easedOuter = outerRatio * outerRatio;
                    damageFalloff = Mth.lerp(easedOuter, 0.55f, 0.05f);
                }

                float finalDamage = this.explosionDamage * damageFalloff;

                victim.invulnerableTime = 0;
                DamageSources.applyDamage(
                        victim,
                        finalDamage,
                        ModSpells.IMPLOSION_COLLAPSE.get().getDamageSource(this, safeAttacker)
                );

                Vec3 horizDir = new Vec3(diff.x, 0.0, diff.z);
                if (horizDir.lengthSqr() < 1.0E-4) {
                    double angle = this.random.nextDouble() * Math.PI * 2.0;
                    horizDir = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
                } else {
                    horizDir = horizDir.normalize();
                }

                float kbFactor = Mth.lerp(damageFalloff, 0.10f, 1.0f);
                double kbHoriz = this.knockbackStrength * kbFactor;
                double kbUp = Mth.lerp(damageFalloff, 0.15, 1.05);

                victim.setDeltaMovement(horizDir.x * kbHoriz, kbUp, horizDir.z * kbHoriz);
                victim.hurtMarked = true;
            }
        }

        this.discard();
    }

    private boolean isValidVictim(@Nullable LivingEntity owner, LivingEntity candidate) {
        if (!candidate.isAlive() || !candidate.isAttackable()) {
            return false;
        }
        if (this.ownerUUID != null && candidate.getUUID().equals(this.ownerUUID)) {
            return false;
        }
        if (owner != null && DamageSources.isFriendlyFireBetween(owner, candidate)) {
            return false;
        }
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("OwnerUUID")) this.ownerUUID = tag.getUUID("OwnerUUID");
        this.maxCoreRadius = tag.getFloat("MaxCoreRadius");
        this.maxOuterRadius = tag.getFloat("MaxOuterRadius");
        this.expandDurationTicks = Math.max(20, tag.getInt("ExpandDuration"));
        this.expandElapsedTicks = tag.getInt("ExpandElapsed");
        this.explosionDamage = tag.getFloat("ExplosionDamage");
        this.knockbackStrength = tag.getFloat("KnockbackStrength");
        this.implosionTicks = tag.getInt("ImplosionTicks");
        this.setImplosionTicks(this.implosionTicks);
        if (tag.contains("CoreRadius") && tag.contains("OuterRadius")) {
            this.setRadii(tag.getFloat("CoreRadius"), tag.getFloat("OuterRadius"));
        }
        if (tag.contains("Phase")) {
            this.setPhase(tag.getInt("Phase"));
        }
        if (tag.contains("ImplosionCenterX")) {
            this.implosionCenter = new Vec3(
                    tag.getDouble("ImplosionCenterX"),
                    tag.getDouble("ImplosionCenterY"),
                    tag.getDouble("ImplosionCenterZ")
            );
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUUID != null) tag.putUUID("OwnerUUID", this.ownerUUID);
        tag.putFloat("MaxCoreRadius", this.maxCoreRadius);
        tag.putFloat("MaxOuterRadius", this.maxOuterRadius);
        tag.putInt("ExpandDuration", this.expandDurationTicks);
        tag.putInt("ExpandElapsed", this.expandElapsedTicks);
        tag.putFloat("ExplosionDamage", this.explosionDamage);
        tag.putFloat("KnockbackStrength", this.knockbackStrength);
        tag.putInt("ImplosionTicks", this.implosionTicks);
        tag.putFloat("CoreRadius", this.getCoreRadius());
        tag.putFloat("OuterRadius", this.getOuterRadius());
        tag.putInt("Phase", this.getPhase());
        tag.putDouble("ImplosionCenterX", this.implosionCenter.x);
        tag.putDouble("ImplosionCenterY", this.implosionCenter.y);
        tag.putDouble("ImplosionCenterZ", this.implosionCenter.z);
    }
}