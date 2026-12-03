package net.hectare100.benthosbathos.entity;

import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class ConceiterProjectileEntity extends AbstractArrow {

    public static final TagKey<EntityType<?>> OTHERWORLDLY_TAG = TagKey.create(
            Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "otherworldly")
    );

    private static final float MAX_HP_LOSS_DAMAGE = 20.0F;
    private static final float MIN_GUARANTEED_DAMAGE = 0.0F;
    private static final int RANDOM_DEBUFF_DURATION = 160;
    private static final int SELF_REFLECT_DURATION = 60;
    private static final int REGEN_INHIBIT_TICKS = 160;
    private static final int EXISTING_DEBUFF_EXTEND_TICKS = 20;
    private static final boolean TRANSFER_DEBUFF_TO_MOBS = true;

    // 刺さってから消滅するまでの時間（5秒 = 100 tick）
    private static final int STUCK_LIFETIME_TICKS = 100;
    // 地面に刺さらず飛翔し続けた場合の最大生存時間（10秒 = 200 tick）
    private static final int MAX_TOTAL_LIFETIME_TICKS = 200;

    // ランダムデバフ抽選用の不変プール（ヒットごとのリスト生成・シャッフルを廃止）
    private static final List<Holder<MobEffect>> DEBUFF_POOL = List.of(
            MobEffects.WEAKNESS,
            MobEffects.MOVEMENT_SLOWDOWN,
            MobEffects.DIG_SLOWDOWN,
            MobEffects.WITHER,
            MobEffects.DARKNESS,
            MobEffects.BLINDNESS,
            MobEffects.HUNGER,
            MobEffectRegistry.REND,
            MobEffectRegistry.BLIGHT
    );

    // 電撃の軌跡描画用の過去座標履歴
    private final Deque<Vec3> trailPositions = new ArrayDeque<>(16);
    private static final int MAX_TRAIL_POINTS = 15;

    @Nullable
    private UUID throwerUuid;
    private final Set<UUID> hitEntities = new HashSet<>();

    public ConceiterProjectileEntity(EntityType<? extends ConceiterProjectileEntity> type, Level level) {
        super(type, level);
        this.pickup = Pickup.DISALLOWED;
    }

    public ConceiterProjectileEntity(Level level, Player thrower) {
        super(ModEntities.CONCEITER_PROJECTILE.get(), thrower, level, new ItemStack(ModItems.CONCEITER.get()), null);
        this.throwerUuid = thrower.getUUID();
        this.pickup = Pickup.DISALLOWED;
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(ModItems.CONCEITER.get());
    }

    @Override
    public byte getPierceLevel() {
        return (byte) 127;
    }

    /**
     * 毎フレームの ArrayList コピーを避けるため、読み取り専用ビューを直接返す
     */
    public Collection<Vec3> getTrailPositions() {
        return Collections.unmodifiableCollection(this.trailPositions);
    }

    public boolean isStuckInGround() {
        return this.inGround;
    }

    @Override
    public void tick() {
        if (this.inGroundTime > STUCK_LIFETIME_TICKS || this.tickCount > MAX_TOTAL_LIFETIME_TICKS) {
            this.discard();
            return;
        }
        if (this.level().isClientSide) {
            if (!this.inGround) {
                this.trailPositions.addLast(this.position());
                if (this.trailPositions.size() > MAX_TRAIL_POINTS) {
                    this.trailPositions.removeFirst();
                }
            } else if (!this.trailPositions.isEmpty()) {
                this.trailPositions.removeFirst();
            }
        }
        super.tick();
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        return !this.hitEntities.contains(entity.getUUID()) && super.canHitEntity(entity);
    }

    @Nullable
    @Override
    protected EntityHitResult findHitEntity(Vec3 startVec, Vec3 endVec) {
        return ProjectileUtil.getEntityHitResult(
                this.level(),
                this,
                startVec,
                endVec,
                this.getBoundingBox().expandTowards(this.getDeltaMovement()).inflate(0.15D),
                this::canHitEntity
        );
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        Entity targetEntity = result.getEntity();
        if (!this.hitEntities.add(targetEntity.getUUID())) {
            return;
        }

        if (!this.level().isClientSide) {
            Player thrower = (this.throwerUuid != null) ? this.level().getPlayerByUUID(this.throwerUuid) : null;
            if (thrower == null || !thrower.isAlive() || thrower.isRemoved()) {
                this.playSound(SoundEvents.TRIDENT_HIT, 0.8F, 0.7F);
                return;
            }

            float maxHp = Math.max(1.0F, thrower.getMaxHealth());
            float currentHp = Mth.clamp(thrower.getHealth(), 0.0F, maxHp);
            float lossRatio = Mth.clamp((maxHp - currentHp) / maxHp, 0.0F, 1.0F);
            float damage = Mth.clamp(MAX_HP_LOSS_DAMAGE * lossRatio, MIN_GUARANTEED_DAMAGE, MAX_HP_LOSS_DAMAGE);

            DamageSource damageSource = this.damageSources().trident(this, thrower);
            targetEntity.hurt(damageSource, damage);

            if (targetEntity instanceof LivingEntity target && target != thrower) {
                // 1. 相手にすでにかかっているデバフの残り時間を延長
                extendExistingHarmfulEffects(target, EXISTING_DEBUFF_EXTEND_TICKS);

                // 2. 異界の敵への再生阻害
                if (isOtherworldly(target)) {
                    inhibitRegeneration(target, REGEN_INHIBIT_TICKS);
                }

                // 3 & 4. 術者のアクティブ効果を1回の走査で伝染・押し付け処理
                processThrowerEffects(thrower, target);

                // 5. ランダムデバフ付与＆術者反射
                applyRandomDebuffWithTrauma(thrower, target, this.random);
            }

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.WITCH, targetEntity.getX(), targetEntity.getY(0.5), targetEntity.getZ(), 14, 0.3, 0.3, 0.3, 0.05);
            }
        }

        this.playSound(SoundEvents.TRIDENT_HIT, 1.0F, 0.85F);
    }

    private static void extendExistingHarmfulEffects(LivingEntity target, int extraTicks) {
        if (extraTicks <= 0 || target.getActiveEffects().isEmpty()) {
            return;
        }
        List<MobEffectInstance> toUpdate = null;
        for (MobEffectInstance inst : target.getActiveEffects()) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                if (toUpdate == null) {
                    toUpdate = new ArrayList<>();
                }
                toUpdate.add(new MobEffectInstance(
                        inst.getEffect(),
                        inst.getDuration() + extraTicks,
                        inst.getAmplifier(),
                        inst.isAmbient(),
                        inst.isVisible(),
                        inst.showIcon()
                ));
            }
        }
        if (toUpdate != null) {
            for (MobEffectInstance extended : toUpdate) {
                target.removeEffect(extended.getEffect());
                target.addEffect(extended);
            }
        }
    }

    private static boolean isOtherworldly(LivingEntity target) {
        return target.getType().is(OTHERWORLDLY_TAG) || target instanceof InnocentAbyssEntity;
    }

    private static void inhibitRegeneration(LivingEntity target, int durationTicks) {
        target.removeEffect(MobEffects.REGENERATION);
        addOrAccumulateEffect(target, new MobEffectInstance(MobEffectRegistry.BLIGHT, durationTicks, 1));
        if (target instanceof InnocentAbyssEntity innocentAbyss) {
            innocentAbyss.nullifyHealOnly(durationTicks);
        }
    }

    /**
     * 術者のバフ伝染（対プレイヤー）とデバフ押し付けを1回の走査でまとめて処理する
     */
    private static void processThrowerEffects(Player source, LivingEntity target) {
        Collection<MobEffectInstance> sourceEffects = source.getActiveEffects();
        if (sourceEffects.isEmpty()) {
            return;
        }

        boolean canContagion = target instanceof Player;
        boolean canTransfer = canContagion || TRANSFER_DEBUFF_TO_MOBS;
        if (!canContagion && !canTransfer) {
            return;
        }

        List<MobEffectInstance> toApply = null;
        List<Holder<MobEffect>> toRemoveFromSource = null;

        for (MobEffectInstance inst : sourceEffects) {
            MobEffectCategory category = inst.getEffect().value().getCategory();
            if (canContagion && category == MobEffectCategory.BENEFICIAL) {
                if (toApply == null) toApply = new ArrayList<>();
                toApply.add(copyEffect(inst));
            } else if (canTransfer && category == MobEffectCategory.HARMFUL) {
                if (toApply == null) toApply = new ArrayList<>();
                if (toRemoveFromSource == null) toRemoveFromSource = new ArrayList<>();
                toApply.add(copyEffect(inst));
                toRemoveFromSource.add(inst.getEffect());
            }
        }

        if (toRemoveFromSource != null) {
            for (Holder<MobEffect> holder : toRemoveFromSource) {
                source.removeEffect(holder);
            }
        }
        if (toApply != null) {
            for (MobEffectInstance effect : toApply) {
                addOrAccumulateEffect(target, effect);
            }
        }
    }

    private static MobEffectInstance copyEffect(MobEffectInstance inst) {
        return new MobEffectInstance(
                inst.getEffect(),
                inst.getDuration(),
                inst.getAmplifier(),
                inst.isAmbient(),
                inst.isVisible(),
                inst.showIcon()
        );
    }

    private static void applyRandomDebuffWithTrauma(Player thrower, LivingEntity target, RandomSource random) {
        Holder<MobEffect> chosen = DEBUFF_POOL.get(random.nextInt(DEBUFF_POOL.size()));
        addOrAccumulateEffect(target, new MobEffectInstance(chosen, RANDOM_DEBUFF_DURATION, 1));
        addOrAccumulateEffect(thrower, new MobEffectInstance(chosen, SELF_REFLECT_DURATION, 0));
    }

    private static void addOrAccumulateEffect(LivingEntity entity, MobEffectInstance newEffect) {
        Holder<MobEffect> holder = newEffect.getEffect();
        MobEffectInstance existing = entity.getEffect(holder);

        if (existing != null) {
            int combinedDuration = existing.getDuration() + newEffect.getDuration();
            int mergedAmplifier = Math.max(existing.getAmplifier(), newEffect.getAmplifier());
            MobEffectInstance merged = new MobEffectInstance(
                    holder,
                    combinedDuration,
                    mergedAmplifier,
                    newEffect.isAmbient() && existing.isAmbient(),
                    newEffect.isVisible() || existing.isVisible(),
                    newEffect.showIcon() || existing.showIcon()
            );
            entity.removeEffect(holder);
            entity.addEffect(merged);
        } else {
            entity.addEffect(newEffect);
        }
    }

    @Override
    protected SoundEvent getDefaultHitGroundSoundEvent() {
        return SoundEvents.TRIDENT_HIT_GROUND;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.throwerUuid != null) {
            tag.putUUID("ThrowerUUID", this.throwerUuid);
        }
        if (!this.hitEntities.isEmpty()) {
            ListTag hitList = new ListTag();
            for (UUID uuid : this.hitEntities) {
                hitList.add(NbtUtils.createUUID(uuid));
            }
            tag.put("HitEntities", hitList);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("ThrowerUUID")) {
            this.throwerUuid = tag.getUUID("ThrowerUUID");
        }
        this.hitEntities.clear();
        if (tag.contains("HitEntities", Tag.TAG_LIST)) {
            ListTag hitList = tag.getList("HitEntities", Tag.TAG_INT_ARRAY);
            for (Tag element : hitList) {
                this.hitEntities.add(NbtUtils.loadUUID(element));
            }
        }
    }
}