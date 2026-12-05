package net.hectare100.benthosbathos.entity;

import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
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
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class ConceiterProjectileEntity extends AbstractArrow {

    public static final TagKey<EntityType<?>> OTHERWORLDLY_TAG = TagKey.create(
            Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "otherworldly")
    );

    private static final float MAX_HP_LOSS_DAMAGE = 20.0F;
    private static final float MIN_GUARANTEED_DAMAGE = 0.0F;
    private static final int RANDOM_DEBUFF_DURATION = 160;   // 相手へのランダムデバフ時間（8秒）
    private static final int SELF_REFLECT_DURATION = 30;     // 自分へのトラウマ反射時間（3秒）
    private static final int RANDOM_DEBUFF_BASE_AMP = 0;     // 初回付与時のレベル（0 = Lv.I）
    private static final int SELF_REFLECT_BASE_AMP = 0;      // 自己反映時の初回レベル（0 = Lv.I）
    private static final int MAX_STACK_AMPLIFIER = 254;      // オーバーフロー防止の上限
    private static final int REGEN_INHIBIT_TICKS = 160;
    private static final boolean TRANSFER_DEBUFF_TO_MOBS = true;

    // 刺さってから消滅するまでの時間（5秒 = 100 tick）
    private static final int STUCK_LIFETIME_TICKS = 100;

    // 電撃の軌跡描画用の過去座標履歴
    private final Deque<Vec3> trailPositions = new ArrayDeque<>();
    private static final int MAX_TRAIL_POINTS = 15;

    @Nullable
    private UUID throwerUuid;
    // 貫通時に同じ敵へ多段ヒットしないよう記録するセット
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

    public List<Vec3> getTrailPositions() {
        return new ArrayList<>(this.trailPositions);
    }

    public boolean isStuckInGround() {
        return this.inGround;
    }

    @Override
    public void tick() {
        if (this.inGroundTime > STUCK_LIFETIME_TICKS) {
            this.discard();
            return;
        }
        if (this.level().isClientSide) {
            if (!this.inGround) {
                this.trailPositions.addLast(this.position());
                while (this.trailPositions.size() > MAX_TRAIL_POINTS) {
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
        if (this.hitEntities.contains(entity.getUUID())) {
            return false;
        }
        return super.canHitEntity(entity);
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
            boolean isEmptyEffect = (thrower == null || !thrower.isAlive() || thrower.isRemoved());

            if (isEmptyEffect) {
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
                if (isOtherworldly(target)) {
                    inhibitRegeneration(target, REGEN_INHIBIT_TICKS);
                }
                if (target instanceof Player targetPlayer) {
                    contagionBeneficialEffects(thrower, targetPlayer);
                }
                if (target instanceof Player || TRANSFER_DEBUFF_TO_MOBS) {
                    transferHarmfulEffects(thrower, target);
                }
                applyRandomDebuffWithTrauma(thrower, target);
            }

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.WITCH, targetEntity.getX(), targetEntity.getY(0.5), targetEntity.getZ(), 14, 0.3, 0.3, 0.3, 0.05);
            }
        }

        this.playSound(SoundEvents.TRIDENT_HIT, 1.0F, 0.85F);
    }

    private static boolean isOtherworldly(LivingEntity target) {
        return target.getType().is(OTHERWORLDLY_TAG) || target instanceof InnocentAbyssEntity;
    }

    private static void inhibitRegeneration(LivingEntity target, int durationTicks) {
        target.removeEffect(MobEffects.REGENERATION);
        applyOrStackEffect(target, new MobEffectInstance(MobEffectRegistry.BLIGHT, durationTicks, 1));
        if (target instanceof InnocentAbyssEntity innocentAbyss) {
            innocentAbyss.nullifyHealOnly(durationTicks);
        }
    }

    private static void contagionBeneficialEffects(Player source, Player target) {
        List<MobEffectInstance> activeCopy = new ArrayList<>(source.getActiveEffects());
        for (MobEffectInstance inst : activeCopy) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL) {
                MobEffectInstance copied = new MobEffectInstance(
                        inst.getEffect(),
                        inst.getDuration(),
                        inst.getAmplifier(),
                        inst.isAmbient(),
                        inst.isVisible(),
                        inst.showIcon()
                );
                applyOrStackEffect(target, copied);
            }
        }
    }

    private static void transferHarmfulEffects(Player source, LivingEntity target) {
        List<MobEffectInstance> activeCopy = new ArrayList<>(source.getActiveEffects());
        for (MobEffectInstance inst : activeCopy) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                Holder<MobEffect> holder = inst.getEffect();
                MobEffectInstance moved = new MobEffectInstance(
                        holder,
                        inst.getDuration(),
                        inst.getAmplifier(),
                        inst.isAmbient(),
                        inst.isVisible(),
                        inst.showIcon()
                );
                source.removeEffect(holder);
                applyOrStackEffect(target, moved);
            }
        }
    }

    /**
     * ワールドに登録されている全Modの有害エフェクト（HARMFUL）から1種を抽選して付与する
     */
    private static void applyRandomDebuffWithTrauma(Player thrower, LivingEntity target) {
        List<Holder<MobEffect>> pool = BuiltInRegistries.MOB_EFFECT.holders()
                .filter(holder -> holder.value().getCategory() == MobEffectCategory.HARMFUL)
                // 即時ダメージ系（isInstantenous）は持続時間を与えると毎tick発動して即死級になるため除外
                .filter(holder -> !holder.value().isInstantenous())
                .<Holder<MobEffect>>map(holder -> holder)
                .collect(Collectors.toCollection(ArrayList::new));

        if (pool.isEmpty()) {
            return;
        }

        Holder<MobEffect> chosen = pool.get(target.getRandom().nextInt(pool.size()));

        applyOrStackEffect(target, new MobEffectInstance(chosen, RANDOM_DEBUFF_DURATION, RANDOM_DEBUFF_BASE_AMP));
        applyOrStackEffect(thrower, new MobEffectInstance(chosen, SELF_REFLECT_DURATION, SELF_REFLECT_BASE_AMP));
    }

    /**
     * すでに同じエフェクトが付与されている場合はレベル（amplifier）を +1 し、
     * 持続時間は「既存の残り時間」と「新規時間」の長い方を採用して上書きする
     */
    private static void applyOrStackEffect(LivingEntity entity, MobEffectInstance newEffect) {
        Holder<MobEffect> holder = newEffect.getEffect();
        MobEffectInstance existing = entity.getEffect(holder);

        if (existing != null) {
            int nextAmplifier = Math.min(existing.getAmplifier() + 1, MAX_STACK_AMPLIFIER);
            int nextDuration = Math.max(existing.getDuration(), newEffect.getDuration());
            MobEffectInstance stacked = new MobEffectInstance(
                    holder,
                    nextDuration,
                    nextAmplifier,
                    newEffect.isAmbient(),
                    newEffect.isVisible(),
                    newEffect.showIcon()
            );
            entity.removeEffect(holder);
            entity.addEffect(stacked);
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
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("ThrowerUUID")) {
            this.throwerUuid = tag.getUUID("ThrowerUUID");
        }
    }
}