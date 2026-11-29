package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.network.TriggerTinnitusPayload;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModParticles;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AbyssalImplosionBubbleEntity extends Entity {
    public static final int MODE_IMPLOSION = 0; // 5連の半透明純白バブル（膨張 -> 固定 -> 急速収縮＆引き寄せ＋浮遊）
    public static final int MODE_EXPLOSION = 1; // フィナーレのほぼ不透明バブル（高速膨張＆超強力上方ノックバック＋強烈弱体化/耳鳴り）

    public static final int EXPAND_TICKS = 60;
    public static final int HOLD_TICKS = 20;
    public static final int SHRINK_TICKS = 12;
    public static final int IMPLOSION_SHRINK_START_TICK = EXPAND_TICKS + HOLD_TICKS; // 80 tick
    public static final int IMPLOSION_TOTAL_TICKS = EXPAND_TICKS + HOLD_TICKS + SHRINK_TICKS; // 92 tick

    public static final int EXPLOSION_EXPAND_TICKS = 16;

    // 収縮引き寄せ時に付与する浮遊時間（1分間 = 1200 tick）
    private static final int LEVITATION_DURATION_TICKS = 1200;
    private static final int LEVITATION_AMPLIFIER = 0; // 浮遊 I

    // 最終大爆発命中時に付与するデバフ（30秒 = 600 tick）
    private static final int EXPLOSION_DEBUFF_DURATION_TICKS = 600;
    private static final int EXPLOSION_WEAKNESS_AMPLIFIER = 4; // 弱体化 V
    private static final int EXPLOSION_SLOWNESS_AMPLIFIER = 0; // 移動速度低下 I

    // 最終大爆発の強化ノックバック定数（外縁〜中心）
    private static final double EXPLOSION_KB_HORIZ_MIN = 1.45D;
    private static final double EXPLOSION_KB_HORIZ_MAX = 4.85D;
    private static final double EXPLOSION_KB_UP_MIN = 1.15D;
    private static final double EXPLOSION_KB_UP_MAX = 3.10D;

    private static final EntityDataAccessor<Integer> MODE =
            SynchedEntityData.defineId(AbyssalImplosionBubbleEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> MAX_RADIUS =
            SynchedEntityData.defineId(AbyssalImplosionBubbleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> CURRENT_RADIUS =
            SynchedEntityData.defineId(AbyssalImplosionBubbleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> CURRENT_ALPHA =
            SynchedEntityData.defineId(AbyssalImplosionBubbleEntity.class, EntityDataSerializers.FLOAT);

    @Nullable
    private UUID ownerUUID;
    @Nullable
    private LivingEntity cachedOwner;

    private float powerValue = 1.15F;
    private boolean pullTriggered = false;
    private final Set<UUID> explosionHitEntities = new HashSet<>();

    public AbyssalImplosionBubbleEntity(EntityType<? extends AbyssalImplosionBubbleEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.noCulling = true;
    }

    public static AbyssalImplosionBubbleEntity createImplosionBubble(
            Level level, InnocentAbyssEntity owner, Vec3 pos, float maxRadius, float pullStrength) {
        AbyssalImplosionBubbleEntity entity = new AbyssalImplosionBubbleEntity(ModEntities.ABYSSAL_IMPLOSION_BUBBLE.get(), level);
        entity.ownerUUID = owner.getUUID();
        entity.cachedOwner = owner;
        entity.entityData.set(MODE, MODE_IMPLOSION);
        entity.entityData.set(MAX_RADIUS, maxRadius);
        entity.entityData.set(CURRENT_RADIUS, 0.5F);
        entity.entityData.set(CURRENT_ALPHA, 0.42F);
        entity.powerValue = pullStrength;
        entity.setPos(pos.x, pos.y, pos.z);
        return entity;
    }

    public static AbyssalImplosionBubbleEntity createExplosionBubble(
            Level level, InnocentAbyssEntity owner, Vec3 pos, float maxRadius, float baseDamage) {
        AbyssalImplosionBubbleEntity entity = new AbyssalImplosionBubbleEntity(ModEntities.ABYSSAL_IMPLOSION_BUBBLE.get(), level);
        entity.ownerUUID = owner.getUUID();
        entity.cachedOwner = owner;
        entity.entityData.set(MODE, MODE_EXPLOSION);
        entity.entityData.set(MAX_RADIUS, maxRadius);
        entity.entityData.set(CURRENT_RADIUS, 1.5F);
        entity.entityData.set(CURRENT_ALPHA, 0.96F);
        entity.powerValue = baseDamage;
        entity.setPos(pos.x, pos.y, pos.z);
        return entity;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(MODE, MODE_IMPLOSION);
        builder.define(MAX_RADIUS, 96.0F);
        builder.define(CURRENT_RADIUS, 0.5F);
        builder.define(CURRENT_ALPHA, 0.42F);
    }

    public int getBubbleMode() {
        return this.entityData.get(MODE);
    }

    public float getMaxRadius() {
        return this.entityData.get(MAX_RADIUS);
    }

    public float getCurrentRadius() {
        return this.entityData.get(CURRENT_RADIUS);
    }

    public float getCurrentAlpha() {
        return this.entityData.get(CURRENT_ALPHA);
    }

    // AbyssalImplosionBubbleRenderer 用の互換ゲッター
    public int getMode() {
        return getBubbleMode();
    }

    public float getRadius() {
        return getCurrentRadius();
    }

    public float getAlpha() {
        return getCurrentAlpha();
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

    @Override
    public void tick() {
        super.tick();

        if (this.level().isClientSide) {
            return;
        }

        int mode = getBubbleMode();
        if (mode == MODE_IMPLOSION) {
            tickImplosionMode();
        } else {
            tickExplosionMode();
        }
    }

    private void tickImplosionMode() {
        int t = this.tickCount;
        float maxR = getMaxRadius();

        if (t <= EXPAND_TICKS) {
            float p = Mth.clamp(t / (float) EXPAND_TICKS, 0.0F, 1.0F);
            float ease = 1.0F - (1.0F - p) * (1.0F - p);
            this.entityData.set(CURRENT_RADIUS, Mth.lerp(ease, 0.5F, maxR));
            this.entityData.set(CURRENT_ALPHA, Mth.lerp(ease, 0.25F, 0.45F));
        } else if (t <= EXPAND_TICKS + HOLD_TICKS) {
            this.entityData.set(CURRENT_RADIUS, maxR);
            this.entityData.set(CURRENT_ALPHA, 0.52F);
        } else if (t <= IMPLOSION_TOTAL_TICKS) {
            if (!this.pullTriggered) {
                this.pullTriggered = true;
                applyImplosionPullAndLevitation(maxR);
            }
            float shrinkProgress = Mth.clamp((t - EXPAND_TICKS - HOLD_TICKS) / (float) SHRINK_TICKS, 0.0F, 1.0F);
            float easeIn = shrinkProgress * shrinkProgress;
            this.entityData.set(CURRENT_RADIUS, Mth.lerp(easeIn, maxR, 0.05F));
            this.entityData.set(CURRENT_ALPHA, Mth.lerp(shrinkProgress, 0.58F, 0.85F));
        } else {
            this.discard();
        }
    }

    private void applyImplosionPullAndLevitation(float radius) {
        LivingEntity owner = resolveOwner();
        Vec3 pullCenter = (owner != null && owner.isAlive())
                ? owner.position().add(0.0D, owner.getBbHeight() * 0.55D, 0.0D)
                : this.position();

        this.level().playSound(
                null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                3.5F, 1.85F
        );

        AABB searchBox = new AABB(this.position(), this.position()).inflate(radius);
        List<LivingEntity> targets = this.level().getEntitiesOfClass(
                LivingEntity.class, searchBox,
                e -> isValidVictim(owner, e) && e.position().distanceToSqr(this.position()) <= radius * radius
        );

        for (LivingEntity victim : targets) {
            Vec3 toBoss = pullCenter.subtract(victim.position());
            double dist = toBoss.length();
            if (dist > 0.1D) {
                Vec3 dir = toBoss.scale(1.0D / dist);
                double falloff = Mth.lerp(Mth.clamp(dist / radius, 0.0D, 1.0D), 1.0D, 0.45D);
                double pullVel = this.powerValue * falloff;

                Vec3 current = victim.getDeltaMovement();
                victim.setDeltaMovement(
                        current.x * 0.35D + dir.x * pullVel,
                        Math.max(current.y * 0.35D, 0.28D) + dir.y * pullVel * 0.65D,
                        current.z * 0.35D + dir.z * pullVel
                );
                victim.fallDistance = 0.0F;
                victim.hurtMarked = true;
            }

            victim.addEffect(new MobEffectInstance(
                    MobEffects.LEVITATION,
                    LEVITATION_DURATION_TICKS,
                    LEVITATION_AMPLIFIER,
                    false,
                    true,
                    true
            ));
        }

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(
                    ParticleTypes.END_ROD,
                    this.getX(), this.getY(), this.getZ(),
                    45, 2.5D, 2.5D, 2.5D, 0.25D
            );
        }
    }

    private void tickExplosionMode() {
        int t = this.tickCount;
        float maxR = getMaxRadius();
        float p = Mth.clamp(t / (float) EXPLOSION_EXPAND_TICKS, 0.0F, 1.0F);
        float easeOut = 1.0F - (1.0F - p) * (1.0F - p);

        float currentR = Mth.lerp(easeOut, 2.0F, maxR);
        float alpha = Mth.lerp(p * p, 0.96F, 0.0F);

        this.entityData.set(CURRENT_RADIUS, currentR);
        this.entityData.set(CURRENT_ALPHA, alpha);

        applyExplosionWaveKnockback(currentR, maxR);

        if (t >= EXPLOSION_EXPAND_TICKS) {
            this.discard();
        }
    }

    private void applyExplosionWaveKnockback(float currentRadius, float maxRadius) {
        LivingEntity owner = resolveOwner();
        Vec3 center = this.position();

        AABB searchBox = new AABB(center, center).inflate(currentRadius + 1.5D);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(
                LivingEntity.class, searchBox,
                e -> isValidVictim(owner, e) && !this.explosionHitEntities.contains(e.getUUID())
        );

        for (LivingEntity victim : candidates) {
            Vec3 diff = victim.getBoundingBox().getCenter().subtract(center);
            double dist = diff.length();
            if (dist > currentRadius + 1.0D) {
                continue;
            }

            this.explosionHitEntities.add(victim.getUUID());

            float ratio = (float) Mth.clamp(dist / Math.max(1.0D, maxRadius), 0.0D, 1.0D);
            float falloff = Mth.lerp(ratio * ratio, 1.0F, 0.20F);

            victim.invulnerableTime = 0;
            victim.hurt(this.damageSources().indirectMagic(this, owner), this.powerValue * falloff);
            victim.invulnerableTime = 0;

            Vec3 horiz = new Vec3(diff.x, 0.0D, diff.z);
            if (horiz.lengthSqr() < 1.0E-4D) {
                double angle = this.random.nextDouble() * Math.PI * 2.0D;
                horiz = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
            } else {
                horiz = horiz.normalize();
            }

            double kbHoriz = Mth.lerp(falloff, EXPLOSION_KB_HORIZ_MIN, EXPLOSION_KB_HORIZ_MAX);
            double kbUp = Mth.lerp(falloff, EXPLOSION_KB_UP_MIN, EXPLOSION_KB_UP_MAX);

            victim.setDeltaMovement(horiz.x * kbHoriz, kbUp, horiz.z * kbHoriz);
            victim.fallDistance = 0.0F;
            victim.hurtMarked = true;

            victim.addEffect(new MobEffectInstance(
                    MobEffects.WEAKNESS,
                    EXPLOSION_DEBUFF_DURATION_TICKS,
                    EXPLOSION_WEAKNESS_AMPLIFIER,
                    false,
                    true,
                    true
            ));
            victim.addEffect(new MobEffectInstance(
                    MobEffects.MOVEMENT_SLOWDOWN,
                    EXPLOSION_DEBUFF_DURATION_TICKS,
                    EXPLOSION_SLOWNESS_AMPLIFIER,
                    false,
                    true,
                    true
            ));

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        ModParticles.ABYSSAL_SPARK.get(),
                        victim.getX(), victim.getY() + victim.getBbHeight() * 0.5D, victim.getZ(),
                        22, 0.6D, 0.8D, 0.6D, 0.55D
                );
            }

            if (victim instanceof ServerPlayer serverPlayer) {
                int tinnitusTicks = Math.round(Mth.lerp(falloff, 90.0F, 210.0F));
                float tinnitusIntensity = Mth.lerp(falloff, 0.55F, 1.0F);
                PacketDistributor.sendToPlayer(
                        serverPlayer,
                        new TriggerTinnitusPayload(tinnitusTicks, tinnitusIntensity)
                );
            }
        }
    }

    private boolean isValidVictim(@Nullable LivingEntity owner, LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isRemoved() || !candidate.isAttackable()) {
            return false;
        }
        if (candidate instanceof InnocentAbyssEntity) {
            return false;
        }
        if (this.ownerUUID != null && candidate.getUUID().equals(this.ownerUUID)) {
            return false;
        }
        if (candidate instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        if (owner instanceof InnocentAbyssEntity abyss) {
            return abyss.getHateManager().isValidCombatTarget(candidate);
        }
        return true;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        float r = getMaxRadius() + 4.0F;
        return new AABB(this.position(), this.position()).inflate(r);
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
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUUID != null) {
            tag.putUUID("Owner", this.ownerUUID);
        }
    }
}