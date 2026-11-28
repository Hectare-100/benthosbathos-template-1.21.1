package net.hectare100.benthosbathos.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

public class InnocentAbyssEntity extends Monster implements GeoEntity {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private static final int SPAWN_ANIMATION_TICKS = 80;

    // メインゲージの実効モード定数
    public static final int MAIN_MODE_NORMAL = 0;   // 平常時（特殊ペナルティなし）
    public static final int MAIN_MODE_HEAL = 1;     // ヒールモード（差し引き分を回復）
    public static final int MAIN_MODE_ANTI = 2;     // アンチモード（差し引き分を反射）

    // ラストフェーズ（HP25%以下）のローテーション間隔（100 tick = 5秒）
    public static final long LAST_PHASE_ROTATION_TICKS = 100L;

    // サブスライダーの状態定数
    public static final int SUB_MODE_NORMAL = 0;    // 通常（攻撃するとチャンスへ）
    public static final int SUB_MODE_CHANCE = 1;    // チャンス（スライダー停止・倍率固定）
    public static final int SUB_MODE_COOLDOWN = 2;  // ロック受付期間（南京錠表示で移動・攻撃するとロックへ）
    public static final int SUB_MODE_LOCKED = 3;    // ロック（端へスライド後、端到達からカウントダウン）

    // ロック時に端へ寄っていく一定速度
    public static final float SUB_SLIDER_LOCK_STEP_PER_TICK = 1.0F / 12.0F;
    // 中央からの離れ具合による貫通率減衰カーブの指数
    private static final float SUB_SLIDER_CURVE_EXPONENT = 2.5F;
    // HP50%未満時、中央付近で追加される最大加速倍率
    public static final float CENTER_ACCEL_MAX_BOOST = 2.2F;

    private static final EntityDataAccessor<Boolean> IS_SPAWNING =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_GAMING_MODE =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> BOSS_BAR_ID =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    // ワールド共通サブスライダー同期データ
    private static final EntityDataAccessor<Float> SUB_SLIDER_POS =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> SUB_SLIDER_DIR =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SUB_SLIDER_MODE =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> SUB_SLIDER_STEP =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SUB_SLIDER_HP_RATIO =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.FLOAT);

    // =========================================================================
    // ワールド（Level）単位で1つだけ存在する共有サブスライダー管理
    // =========================================================================
    private static final Map<Level, SharedSliderState> SHARED_SLIDERS = new WeakHashMap<>();

    private static class SharedSliderState {
        float pos = 0.5F;
        int dir = 1;
        int mode = SUB_MODE_NORMAL;
        int timer = 0;
        float stepPerTick = 1.0F / 40.0F;
        float hpRatio = 1.0F;
        long lastUpdatedGameTime = -1L;
    }

    private static SharedSliderState getSharedSlider(Level level) {
        return SHARED_SLIDERS.computeIfAbsent(level, k -> new SharedSliderState());
    }

    // =========================================================================
    // ダメージ下打ち制限 ＆ 2段階ソフトキャップ（インフレキラー）設定
    // =========================================================================
    private static final float LOW_DAMAGE_THRESHOLD = 15.0F;
    private static final float LOW_DAMAGE_EXPONENT = 1.2F;
    private static final float SOFT_CAP_THRESHOLD = 25.0F;
    private static final float SOFT_CAP_SCALE = 7.5F;
    private static final float INFLATION_CAP_THRESHOLD = 160.0F;
    private static final float INFLATION_CAP_SCALE = 1.0F;

    private static final RawAnimation SPAWN_ANIM = RawAnimation.begin().thenPlayAndHold("spown");

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            this.getDisplayName(),
            BossEvent.BossBarColor.PINK,
            BossEvent.BossBarOverlay.PROGRESS
    );

    private int spawnTimer = 0;

    public InnocentAbyssEntity(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 200;
        this.setNoGravity(true);

        if (!level.isClientSide) {
            this.entityData.set(BOSS_BAR_ID, Optional.of(this.bossEvent.getId()));
            syncFromSharedSlider(getSharedSlider(level));
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 600.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.35D)
                .add(Attributes.FLYING_SPEED, 0.5D)
                .add(Attributes.ATTACK_DAMAGE, 14.0D)
                .add(Attributes.ARMOR, 28.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 12.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.FOLLOW_RANGE, 64.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(IS_SPAWNING, true);
        builder.define(IS_GAMING_MODE, false);
        builder.define(BOSS_BAR_ID, Optional.empty());
        builder.define(SUB_SLIDER_POS, 0.5F);
        builder.define(SUB_SLIDER_DIR, 1);
        builder.define(SUB_SLIDER_MODE, SUB_MODE_NORMAL);
        builder.define(SUB_SLIDER_STEP, 1.0F / 40.0F);
        builder.define(SUB_SLIDER_HP_RATIO, 1.0F);
    }

    public boolean isSpawning() {
        return this.entityData.get(IS_SPAWNING);
    }

    public void setSpawning(boolean spawning) {
        this.entityData.set(IS_SPAWNING, spawning);
    }

    public boolean isGamingMode() {
        return this.entityData.get(IS_GAMING_MODE);
    }

    public void setGamingMode(boolean gaming) {
        this.entityData.set(IS_GAMING_MODE, gaming);
    }

    public Optional<UUID> getBossBarId() {
        return this.entityData.get(BOSS_BAR_ID);
    }

    public float getSubSliderPos() {
        return this.entityData.get(SUB_SLIDER_POS);
    }

    public int getSubSliderDir() {
        return this.entityData.get(SUB_SLIDER_DIR);
    }

    public int getSubSliderMode() {
        return this.entityData.get(SUB_SLIDER_MODE);
    }

    public float getSubSliderStepPerTick() {
        return this.entityData.get(SUB_SLIDER_STEP);
    }

    /**
     * 二重の判断基準（①HP割合フェーズ ＋ ②ラストフェーズ時の1秒ごとの時間ローテーション）から、
     * この瞬間に有効なメインモード（HEAL / ANTI / NORMAL）を返す。
     */
    public static int resolveActiveMainMode(float hpRatio, long gameTime) {
        // 第1基準：HP25%以下のラストフェーズ
        if (hpRatio <= 0.25F) {
            // 第2基準：1秒（20 tick）おきに「ヒール -> アンチ -> 平常」の3モードを循環
            int slot = (int) (Math.floorDiv(gameTime, LAST_PHASE_ROTATION_TICKS) % 3L);
            return switch (slot) {
                case 0 -> MAIN_MODE_HEAL;
                case 1 -> MAIN_MODE_ANTI;
                default -> MAIN_MODE_NORMAL;
            };
        }
        // HP25%超：従来のHP割合固定フェーズ
        if (hpRatio <= 0.50F) {
            return MAIN_MODE_ANTI;
        }
        if (hpRatio <= 0.75F) {
            return MAIN_MODE_HEAL;
        }
        return MAIN_MODE_NORMAL;
    }

    public int getActiveMainMode() {
        return resolveActiveMainMode(getHpRatio(), this.level().getGameTime());
    }

    public static float computeDynamicStep(float baseStepPerTick, float pos, float hpRatio) {
        if (hpRatio >= 0.50F) {
            return baseStepPerTick;
        }
        float belowHalfFactor = Mth.clamp((0.50F - hpRatio) / 0.50F, 0.0F, 1.0F);
        float distFromCenter = Math.abs(pos - 0.50F);
        float normalizedCenter = Mth.clamp(1.0F - (distFromCenter / 0.40F), 0.0F, 1.0F);
        float centerWeight = normalizedCenter * normalizedCenter;

        float speedMultiplier = 1.0F + (CENTER_ACCEL_MAX_BOOST * belowHalfFactor * centerWeight);
        return baseStepPerTick * speedMultiplier;
    }

    public float getEffectiveSubSliderStepPerTick() {
        return computeDynamicStep(
                this.getSubSliderStepPerTick(),
                this.getSubSliderPos(),
                this.entityData.get(SUB_SLIDER_HP_RATIO)
        );
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putBoolean("GamingMode", this.isGamingMode());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("GamingMode")) {
            this.setGamingMode(compound.getBoolean("GamingMode"));
        }
    }

    public float getHueShift(float partialTick) {
        if (!this.isGamingMode()) {
            return 0.0F;
        }
        return ((this.tickCount + partialTick) * 0.005F) % 1.0F;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 32.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    @Override
    public void aiStep() {
        if (this.isSpawning()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide) {
                this.spawnTimer++;
                if (this.spawnTimer >= SPAWN_ANIMATION_TICKS) {
                    this.setSpawning(false);
                }
            }
            return;
        }
        super.aiStep();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());

        SharedSliderState state = getSharedSlider(this.level());
        long gameTime = this.level().getGameTime();
        if (state.lastUpdatedGameTime != gameTime) {
            state.lastUpdatedGameTime = gameTime;
            tickSharedSubSlider(state);
        }
        syncFromSharedSlider(state);
    }

    private void syncFromSharedSlider(SharedSliderState state) {
        this.entityData.set(SUB_SLIDER_POS, state.pos);
        this.entityData.set(SUB_SLIDER_DIR, state.dir);
        this.entityData.set(SUB_SLIDER_MODE, state.mode);
        this.entityData.set(SUB_SLIDER_STEP, state.stepPerTick);
        this.entityData.set(SUB_SLIDER_HP_RATIO, state.hpRatio);
    }

    // =========================================================================
    // ワールド共通サブスライダーの毎tick更新・状態遷移
    // =========================================================================
    private void tickSharedSubSlider(SharedSliderState state) {
        float hpRatio = getLowestWorldBossHpRatio();
        state.hpRatio = hpRatio;
        float cycleSeconds = 2.0F + 2.0F * hpRatio;
        state.stepPerTick = 1.0F / (cycleSeconds * 10.0F);

        if (state.mode == SUB_MODE_CHANCE) {
            state.timer--;

            if (state.timer == 30 || state.timer == 20 || state.timer == 10) {
                float pitch = 0.9F + (30 - state.timer) * 0.015F;
                playBossSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 3.5F, pitch);
            }

            if (state.timer <= 0) {
                state.mode = SUB_MODE_COOLDOWN;
                state.timer = Math.max(1, Math.round((5.0F - 2.0F * hpRatio) * 20.0F));
            }
            return;
        }

        if (state.mode == SUB_MODE_LOCKED) {
            if (state.pos > 0.0F && state.pos < 1.0F) {
                state.pos = Mth.clamp(state.pos + state.dir * SUB_SLIDER_LOCK_STEP_PER_TICK, 0.0F, 1.0F);
                return;
            }

            if (--state.timer <= 0) {
                state.dir = state.pos <= 0.0F ? 1 : -1;
                state.mode = SUB_MODE_NORMAL;
            }
            return;
        }

        if (state.mode == SUB_MODE_COOLDOWN) {
            if (--state.timer <= 0) {
                state.mode = SUB_MODE_NORMAL;
            }
        }

        float dynamicStep = computeDynamicStep(state.stepPerTick, state.pos, hpRatio);
        state.pos += state.dir * dynamicStep;
        if (state.pos >= 1.0F) {
            state.pos = 2.0F - state.pos;
            state.dir = -1;
        } else if (state.pos <= 0.0F) {
            state.pos = -state.pos;
            state.dir = 1;
        }
        state.pos = Mth.clamp(state.pos, 0.0F, 1.0F);
    }

    private float getLowestWorldBossHpRatio() {
        float minRatio = getHpRatio();
        if (this.level() instanceof ServerLevel serverLevel) {
            for (var entity : serverLevel.getAllEntities()) {
                if (entity instanceof InnocentAbyssEntity other && other.isAlive()) {
                    minRatio = Math.min(minRatio, other.getHpRatio());
                }
            }
        }
        return minRatio;
    }

    private void playBossSound(SoundEvent sound, float volume, float pitch) {
        if (!this.level().isClientSide) {
            Vec3 center = this.getBoundingBox().getCenter();
            this.level().playSound(null, center.x, center.y, center.z, sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    private float getHpRatio() {
        return Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F);
    }

    private int getChanceDurationTicks(float hpRatio) {
        return Math.max(1, Math.round((2.0F + 2.0F * hpRatio) * 20.0F));
    }

    private int getLockDurationTicks(float hpRatio) {
        return Math.max(1, Math.round((3.0F - 2.0F * hpRatio) * 20.0F));
    }

    public float getSubSliderDamageMultiplier() {
        int mode = this.level().isClientSide ? this.getSubSliderMode() : getSharedSlider(this.level()).mode;
        float pos = this.level().isClientSide ? this.getSubSliderPos() : getSharedSlider(this.level()).pos;

        if (mode == SUB_MODE_LOCKED) {
            return 0.0F;
        }
        if (pos <= 0.10F || pos >= 0.90F) {
            return 0.0F;
        }
        float distFromCenter = Math.abs(pos - 0.50F);
        float normalized = Mth.clamp(1.0F - (distFromCenter / 0.40F), 0.0F, 1.0F);
        return (float) Math.pow(normalized, SUB_SLIDER_CURVE_EXPONENT);
    }

    // =========================================================================
    // 被弾時のサブスライダー判定・メイン形態効果（ヒール／アンチ／平常）・軽減チェーン
    // =========================================================================
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide && !this.isSpawning() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (amount > 0.0F) {
                SharedSliderState state = getSharedSlider(this.level());
                float worldHpRatio = getLowestWorldBossHpRatio();

                boolean isValidHitFrame = (this.invulnerableTime <= 10 || amount > this.lastHurt);

                // 1. ロック中に攻撃を受けた場合
                if (state.mode == SUB_MODE_LOCKED) {
                    state.timer = getLockDurationTicks(worldHpRatio);
                    syncFromSharedSlider(state);
                    if (isValidHitFrame) {
                        applyMainModePhaseEffects(source, amount, 0.0F);
                    }
                    return false;
                }

                // 2. ロック受付期間中にダメージを与えた場合
                if (state.mode == SUB_MODE_COOLDOWN) {
                    state.dir = state.pos < 0.5F ? -1 : 1;
                    state.mode = SUB_MODE_LOCKED;
                    state.timer = getLockDurationTicks(worldHpRatio);
                    syncFromSharedSlider(state);
                    playBossSound(SoundEvents.WITHER_BREAK_BLOCK, 4.0F, 1.0F);
                    if (isValidHitFrame) {
                        applyMainModePhaseEffects(source, amount, 0.0F);
                    }
                    return false;
                }

                float subMult = getSubSliderDamageMultiplier();

                // 3. 有効なヒットフレームであれば、その瞬間の実効メインモードの効果を処理
                if (isValidHitFrame) {
                    applyMainModePhaseEffects(source, amount, subMult);
                }

                // 4. 通常モードで両端10%の無効範囲を殴った場合：ダメージ0（チャンスへは移行しない）
                if (state.mode == SUB_MODE_NORMAL && subMult <= 0.0F) {
                    return false;
                }
            }
        }
        return super.hurt(source, amount);
    }

    /**
     * 二重の判断基準（HPフェーズ＋ラストフェーズ時の1秒周期）で決定された現在のモードのみを適用する。
     * @param source 攻撃ソース
     * @param rawPlayerDamage 防御・キャップ等を一切考慮しない素の与ダメージ
     * @param subPassMultiplier サブゲージの透過率（0.0F 〜 1.0F）
     */
    private void applyMainModePhaseEffects(DamageSource source, float rawPlayerDamage, float subPassMultiplier) {
        if (rawPlayerDamage <= 0.0F || source.is(DamageTypes.THORNS)) {
            return;
        }

        int activeMode = getActiveMainMode();
        if (activeMode == MAIN_MODE_NORMAL) {
            return;
        }

        // サブゲージによって差し引かれたダメージ割合（0.0F 〜 1.0F）
        float deductedRatio = Mth.clamp(1.0F - subPassMultiplier, 0.0F, 1.0F);
        if (deductedRatio <= 0.0F) {
            return;
        }

        // 1. ヒールモード：差し引かれた割合 × 素の与ダメージ
        if (activeMode == MAIN_MODE_HEAL && this.isAlive()) {
            float healAmount = deductedRatio * rawPlayerDamage;
            if (healAmount > 0.0F) {
                this.heal(healAmount);
                this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
            }
        }

        // 2. アンチモード：差し引いた理論ダメージを攻撃プレイヤーへ返す
        if (activeMode == MAIN_MODE_ANTI) {
            float reflectedDamage = deductedRatio * rawPlayerDamage;
            if (reflectedDamage > 0.0F) {
                Entity attacker = source.getEntity();
                if (attacker instanceof Player player && player.isAlive()) {
                    player.hurt(this.damageSources().thorns(this), reflectedDamage);
                }
            }
        }
    }

    @Override
    protected void actuallyHurt(DamageSource damageSource, float damageAmount) {
        if (!damageSource.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            // 1. 一番最初のダメージ軽減処理：サブスライダー倍率を適用
            float subMult = getSubSliderDamageMultiplier();
            damageAmount *= subMult;

            if (!this.level().isClientSide && damageAmount > 0.0F) {
                SharedSliderState state = getSharedSlider(this.level());
                if (state.mode == SUB_MODE_NORMAL) {
                    state.mode = SUB_MODE_CHANCE;
                    state.timer = getChanceDurationTicks(getLowestWorldBossHpRatio());
                    syncFromSharedSlider(state);
                    playBossSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 1.0F);
                    playBossSound(SoundEvents.PLAYER_LEVELUP, 4.0F, 1.0F);
                }
            }

            // 2. 下打ち制限 ＆ ソフトキャップ ＆ インフレキラー
            damageAmount = applyDamageCaps(damageAmount);
        }
        // 3. バニラ防御力・防具強度軽減およびHP減算
        super.actuallyHurt(damageSource, damageAmount);
    }

    private float applyDamageCaps(float damage) {
        if (damage <= 0.0F) {
            return 0.0F;
        }
        if (damage < LOW_DAMAGE_THRESHOLD) {
            float ratio = damage / LOW_DAMAGE_THRESHOLD;
            return LOW_DAMAGE_THRESHOLD * (float) Math.pow(ratio, LOW_DAMAGE_EXPONENT);
        }
        if (damage <= SOFT_CAP_THRESHOLD) {
            return damage;
        }
        if (damage <= INFLATION_CAP_THRESHOLD) {
            float excess = damage - SOFT_CAP_THRESHOLD;
            return SOFT_CAP_THRESHOLD + SOFT_CAP_SCALE * (float) Math.log(1.0D + (excess / SOFT_CAP_SCALE));
        }
        float baseAtThreshold = SOFT_CAP_THRESHOLD + SOFT_CAP_SCALE * (float) Math.log(
                1.0D + ((INFLATION_CAP_THRESHOLD - SOFT_CAP_THRESHOLD) / SOFT_CAP_SCALE)
        );
        float inflationExcess = damage - INFLATION_CAP_THRESHOLD;
        return baseAtThreshold + INFLATION_CAP_SCALE * (float) Math.log(1.0D + (inflationExcess / INFLATION_CAP_SCALE));
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (this.isSpawning() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        this.bossEvent.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossEvent.removePlayer(player);
    }

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        this.bossEvent.setName(this.getDisplayName());
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", 0, state -> {
            if (this.isSpawning()) {
                return state.setAndContinue(SPAWN_ANIM);
            }
            return PlayState.STOP;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}