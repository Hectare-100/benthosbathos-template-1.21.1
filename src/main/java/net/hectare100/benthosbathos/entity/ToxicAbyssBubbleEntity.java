package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.core.particles.ColorParticleOption;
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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class ToxicAbyssBubbleEntity extends Projectile {
    // 固着から破裂までの総時間（90 tick = 4.5秒）
    public static final int STUCK_TOTAL_TICKS = 90;
    // 膨張・透明化が始まるタイミング（35 tick以降、残り55 tick = 2.75秒かけてゆっくり大きく膨張）
    public static final int EXPAND_START_TICK = 35;

    private static final EntityDataAccessor<Float> BASE_SCALE =
            SynchedEntityData.defineId(ToxicAbyssBubbleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> IS_STUCK =
            SynchedEntityData.defineId(ToxicAbyssBubbleEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> STUCK_TICKS =
            SynchedEntityData.defineId(ToxicAbyssBubbleEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> WOBBLE_SEED =
            SynchedEntityData.defineId(ToxicAbyssBubbleEntity.class, EntityDataSerializers.FLOAT);

    private Vec3 baseFlightDir = new Vec3(0.0D, 0.0D, 1.0D);
    private double constantSpeed = 0.42D;
    private int flightTicks = 0;

    public ToxicAbyssBubbleEntity(EntityType<? extends ToxicAbyssBubbleEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    public ToxicAbyssBubbleEntity(Level level, LivingEntity owner, Vec3 shootDir, double speed, float scale) {
        this(ModEntities.TOXIC_ABYSS_BUBBLE.get(), level);
        this.setOwner(owner);
        this.baseFlightDir = shootDir.lengthSqr() > 1.0E-5D ? shootDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        this.constantSpeed = speed;
        this.entityData.set(BASE_SCALE, scale);
        this.entityData.set(WOBBLE_SEED, level.random.nextFloat() * 100.0F);
        this.setDeltaMovement(this.baseFlightDir.scale(this.constantSpeed));
        this.refreshDimensions();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(BASE_SCALE, 7.0F);
        builder.define(IS_STUCK, false);
        builder.define(STUCK_TICKS, 0);
        builder.define(WOBBLE_SEED, 0.0F);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BASE_SCALE.equals(key) || STUCK_TICKS.equals(key) || IS_STUCK.equals(key)) {
            this.refreshDimensions();
        }
    }

    public float getBaseScale() {
        return this.entityData.get(BASE_SCALE);
    }

    public boolean isStuck() {
        return this.entityData.get(IS_STUCK);
    }

    public int getStuckTicks() {
        return this.entityData.get(STUCK_TICKS);
    }

    public float getWobbleSeed() {
        return this.entityData.get(WOBBLE_SEED);
    }

    public float getCurrentVisualScale(float partialTick) {
        float base = this.getBaseScale();
        if (!this.isStuck()) {
            return base;
        }
        float t = this.getStuckTicks() + partialTick;
        if (t < EXPAND_START_TICK) {
            float pulse = 1.0F + 0.05F * Mth.sin(t * 0.4F);
            return base * pulse;
        }
        float progress = Mth.clamp((t - EXPAND_START_TICK) / (float) (STUCK_TOTAL_TICKS - EXPAND_START_TICK), 0.0F, 1.0F);
        float smooth = progress * progress * (3.0F - 2.0F * progress);
        return base * Mth.lerp(smooth, 1.0F, 1.75F);
    }

    public float getCurrentAlpha(float partialTick) {
        if (!this.isStuck()) {
            return 0.84F;
        }
        float t = this.getStuckTicks() + partialTick;
        if (t < EXPAND_START_TICK) {
            return 0.84F;
        }
        float progress = Mth.clamp((t - EXPAND_START_TICK) / (float) (STUCK_TOTAL_TICKS - EXPAND_START_TICK), 0.0F, 1.0F);
        return Mth.lerp(progress, 0.84F, 0.0F);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float scale = getCurrentVisualScale(0.0F);
        return EntityDimensions.scalable(1.25F * scale, 1.25F * scale);
    }

    @Override
    public void tick() {
        super.tick();

        // 1. 飛行中・固着中を問わず、4tickおきに周囲へ1秒（20tick）の超強力非致命毒を付与
        if (!this.level().isClientSide && this.tickCount % 4 == 0) {
            applyToxicAura();
        }

        // 2. ブロック着弾後の固着・膨張・破裂フェーズ
        if (this.isStuck()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide) {
                int nextStuck = this.getStuckTicks() + 1;
                this.entityData.set(STUCK_TICKS, nextStuck);

                if (nextStuck % 5 == 0 && this.level() instanceof ServerLevel serverLevel) {
                    spawnToxicParticles(serverLevel, 4, 0.35D * getCurrentVisualScale(0.0F));
                }

                if (nextStuck >= STUCK_TOTAL_TICKS) {
                    explodeAndDiscard();
                }
            }
            return;
        }

        // 3. 飛行フェーズ：やわらかい弾道 ＋ わずかに下へ沈み込む落下成分
        this.flightTicks++;
        if (!this.level().isClientSide) {
            if (this.flightTicks > 200) {
                this.discard();
                return;
            }

            Vec3 side = this.baseFlightDir.cross(new Vec3(0.0D, 1.0D, 0.0D));
            if (side.lengthSqr() < 1.0E-4D) {
                side = new Vec3(1.0D, 0.0D, 0.0D);
            } else {
                side = side.normalize();
            }
            Vec3 up = side.cross(this.baseFlightDir).normalize();

            float seed = this.getWobbleSeed();
            double phase = this.flightTicks * 0.16D + seed;
            double gravityDrop = Math.min(0.42D, 0.06D + this.flightTicks * 0.0045D);

            Vec3 swayedDir = this.baseFlightDir
                    .add(side.scale(Math.sin(phase) * 0.20D))
                    .add(up.scale(Math.cos(phase * 0.85D) * 0.14D))
                    .add(0.0D, -gravityDrop, 0.0D)
                    .normalize();
            this.setDeltaMovement(swayedDir.scale(this.constantSpeed));
        }

        HitResult hitResult = ProjectileUtil.getHitResultOnMoveVector(this, entity -> false);
        if (hitResult.getType() == HitResult.Type.BLOCK) {
            this.onHitBlock((BlockHitResult) hitResult);
        }

        Vec3 vel = this.getDeltaMovement();
        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);

        if (this.level().isClientSide && this.flightTicks % 2 == 0) {
            double spread = this.getBaseScale() * 0.25D;
            this.level().addParticle(
                    ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF28B838),
                    this.getX() + (this.random.nextDouble() - 0.5D) * spread,
                    this.getY() + this.getBbHeight() * 0.5D + (this.random.nextDouble() - 0.5D) * spread,
                    this.getZ() + (this.random.nextDouble() - 0.5D) * spread,
                    0.0D, 0.02D, 0.0D
            );
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.isStuck()) {
            return;
        }
        Vec3 hitPos = result.getLocation();
        this.setPos(hitPos.x, hitPos.y - this.getBbHeight() * 0.45D, hitPos.z);
        this.setDeltaMovement(Vec3.ZERO);

        if (!this.level().isClientSide) {
            this.entityData.set(IS_STUCK, true);
            this.entityData.set(STUCK_TICKS, 0);
            this.level().playSound(
                    null, this.blockPosition(),
                    SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE,
                    1.6F, 0.55F
            );
        }
    }

    /**
     * 範囲内のモブに4tickおきに1秒（20tick）の超強烈な非致命毒を付与し、瞬時に瀕死（HP 1.0）まで削る
     */
    private void applyToxicAura() {
        double radius = 0.72D * getCurrentVisualScale(0.0F);
        Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
        AABB box = new AABB(center, center).inflate(radius);
        Entity owner = this.getOwner();

        List<LivingEntity> targets = this.level().getEntitiesOfClass(
                LivingEntity.class, box,
                e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
        );

        for (LivingEntity target : targets) {
            inflictLethalBrinkPoison(target);
        }
    }

    /**
     * 非致命（必ずHP 1.0を残す）のまま、毎tick毒スリップ＋割合急減で瞬時に瀕死まで追い込む
     */
    private void inflictLethalBrinkPoison(LivingEntity target) {
        // 1. Poison XXXII（Amplifier 31）：毎tick 1ダメージ（秒間20ダメージ）かつバニラ仕様でHP 1.0未満にはならない
        target.addEffect(new MobEffectInstance(MobEffects.POISON, 20, 31, false, true, true));

        // 2. 高HPの相手でも即座に瀕死へ落とす非致命割合ドレイン（現在HPの45%または6.0のいずれか大きい方を削るが、必ずHP 1.0を残す）
        float currentHp = target.getHealth();
        if (currentHp > 1.0F) {
            float maxSafeDrain = currentHp - 1.0F;
            float desiredDrain = Math.max(6.0F, currentHp * 0.45F);
            float actualDrain = Math.min(maxSafeDrain, desiredDrain);
            if (actualDrain > 0.0F) {
                target.hurt(this.damageSources().magic(), actualDrain);
                // 防具等で軽減されずに確実に瀕死ラインへ近づけるため、1.0Fを下回らない範囲で直接HPも補正
                if (target.isAlive() && target.getHealth() > 1.0F) {
                    float postHp = target.getHealth();
                    float residualDrain = Math.min(postHp - 1.0F, desiredDrain * 0.65F);
                    if (residualDrain > 0.0F) {
                        target.setHealth(Math.max(1.0F, postHp - residualDrain));
                    }
                }
            }
        }
    }

    private void explodeAndDiscard() {
        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
            float visualScale = getCurrentVisualScale(0.0F);

            serverLevel.playSound(
                    null, center.x, center.y, center.z,
                    SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                    2.4F, 0.75F
            );
            serverLevel.playSound(
                    null, center.x, center.y, center.z,
                    SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.HOSTILE,
                    2.8F, 0.45F
            );

            spawnToxicParticles(serverLevel, 45, 0.32D * visualScale);
            serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);

            double blastRadius = Math.max(8.5D, 1.15D * visualScale);
            AABB blastBox = new AABB(center, center).inflate(blastRadius);
            Entity owner = this.getOwner();

            List<LivingEntity> victims = serverLevel.getEntitiesOfClass(
                    LivingEntity.class, blastBox,
                    e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
            );

            for (LivingEntity victim : victims) {
                Vec3 victimCenter = victim.position().add(0.0D, victim.getBbHeight() * 0.5D, 0.0D);
                Vec3 delta = victimCenter.subtract(center);
                double dist = delta.length();
                if (dist > blastRadius) {
                    continue;
                }

                Vec3 pushDir = dist > 0.01D ? delta.normalize() : new Vec3(0.0D, 1.0D, 0.0D);
                double falloff = 1.0D - (dist / blastRadius) * 0.45D;
                double knockbackStrength = 2.8D * falloff;

                victim.setDeltaMovement(
                        victim.getDeltaMovement().x * 0.2D + pushDir.x * knockbackStrength,
                        Math.max(0.80D, pushDir.y * knockbackStrength + 0.60D),
                        victim.getDeltaMovement().z * 0.2D + pushDir.z * knockbackStrength
                );
                victim.hurtMarked = true;
                inflictLethalBrinkPoison(victim);
            }
        }
        this.discard();
    }

    private void spawnToxicParticles(ServerLevel serverLevel, int count, double spread) {
        Vec3 center = this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D);
        serverLevel.sendParticles(
                ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF1FA62E),
                center.x, center.y, center.z,
                count, spread, spread, spread, 0.08D
        );
        serverLevel.sendParticles(
                ParticleTypes.ITEM_SLIME,
                center.x, center.y, center.z,
                count / 2, spread, spread, spread, 0.12D
        );
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("BaseScale", this.getBaseScale());
        tag.putBoolean("IsStuck", this.isStuck());
        tag.putInt("StuckTicks", this.getStuckTicks());
        tag.putFloat("WobbleSeed", this.getWobbleSeed());
        tag.putDouble("Speed", this.constantSpeed);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("BaseScale")) this.entityData.set(BASE_SCALE, tag.getFloat("BaseScale"));
        if (tag.contains("IsStuck")) this.entityData.set(IS_STUCK, tag.getBoolean("IsStuck"));
        if (tag.contains("StuckTicks")) this.entityData.set(STUCK_TICKS, tag.getInt("StuckTicks"));
        if (tag.contains("WobbleSeed")) this.entityData.set(WOBBLE_SEED, tag.getFloat("WOBbleSeed"));
        if (tag.contains("Speed")) this.constantSpeed = tag.getDouble("Speed");
    }
}