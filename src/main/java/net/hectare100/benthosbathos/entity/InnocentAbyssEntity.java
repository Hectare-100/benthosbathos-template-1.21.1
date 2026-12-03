package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.entity.innocent_abyss.InnocentAbyssCombatGoal;
import net.hectare100.benthosbathos.entity.innocent_abyss.InnocentAbyssHateManager;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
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
    private final InnocentAbyssHateManager hateManager = new InnocentAbyssHateManager(this);

    private static final int SPAWN_ANIMATION_TICKS = 80;
    // スポーン演出中の上昇速度（blocks/tick）
    private static final double SPAWN_ASCEND_SPEED = 0.045D;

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

    public static final float SUB_SLIDER_LOCK_STEP_PER_TICK = 1.0F / 12.0F;
    private static final float SUB_SLIDER_CURVE_EXPONENT = 2.5F;
    public static final float CENTER_ACCEL_MAX_BOOST = 2.2F;

    private static final EntityDataAccessor<Boolean> IS_SPAWNING =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_GAMING_MODE =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> BOSS_BAR_ID =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> ATTACK_ANIM =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.STRING);

    // 再生（ヒールモード）・反射（アンチモード）の個別無力化残り時間（tick）
    private static final EntityDataAccessor<Integer> HEAL_NULLIFY_TICKS =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ANTI_NULLIFY_TICKS =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);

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
    private static final float INFLATION_CAP_BASE = SOFT_CAP_THRESHOLD + SOFT_CAP_SCALE * (float) Math.log(
            1.0D + ((INFLATION_CAP_THRESHOLD - SOFT_CAP_THRESHOLD) / SOFT_CAP_SCALE)
    );

    private static final RawAnimation SPAWN_ANIM = RawAnimation.begin().thenPlayAndHold("spawn");

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            this.getDisplayName(),
            BossEvent.BossBarColor.PINK,
            BossEvent.BossBarOverlay.PROGRESS
    );

    private int spawnTimer = 0;

    // 記憶するスポーン定位置（上昇完了後の基準座標）
    @Nullable
    private Vec3 homePosition = null;
    private float homeYaw = 0.0F;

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
                .add(Attributes.FOLLOW_RANGE, 144.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(IS_SPAWNING, true);
        builder.define(IS_GAMING_MODE, false);
        builder.define(BOSS_BAR_ID, Optional.empty());
        builder.define(ATTACK_ANIM, "");
        builder.define(HEAL_NULLIFY_TICKS, 0);
        builder.define(ANTI_NULLIFY_TICKS, 0);
        builder.define(SUB_SLIDER_POS, 0.5F);
        builder.define(SUB_SLIDER_DIR, 1);
        builder.define(SUB_SLIDER_MODE, SUB_MODE_NORMAL);
        builder.define(SUB_SLIDER_STEP, 1.0F / 40.0F);
        builder.define(SUB_SLIDER_HP_RATIO, 1.0F);
    }

    public InnocentAbyssHateManager getHateManager() {
        return this.hateManager;
    }

    // プレイヤーやモブによる物理押し出しを完全に無効化
    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
        // 他エンティティからの押し出しを受けない
    }

    @Override
    public void push(Entity entity) {
        // 衝突時の速度加算を無効化
    }

    public Vec3 getHomePosition() {
        return this.homePosition != null ? this.homePosition : this.position();
    }

    public float getHomeYaw() {
        return this.homeYaw;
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

    public void setAttackAnimation(@Nullable String animName) {
        this.entityData.set(ATTACK_ANIM, animName == null ? "" : animName);
    }

    public String getAttackAnimation() {
        return this.entityData.get(ATTACK_ANIM);
    }

    // =========================================================================
    // 再生・反射効果の無力化制御（愚劣の杭投擲＝再生のみ阻害 / 凋落の稲妻＝両方無力化）
    // =========================================================================
    public void nullifyHealOnly(int ticks) {
        int current = this.entityData.get(HEAL_NULLIFY_TICKS);
        if (ticks > current) {
            this.entityData.set(HEAL_NULLIFY_TICKS, ticks);
        }
    }

    public void nullifyHealAndAnti(int ticks) {
        nullifyHealOnly(ticks);
        int currentAnti = this.entityData.get(ANTI_NULLIFY_TICKS);
        if (ticks > currentAnti) {
            this.entityData.set(ANTI_NULLIFY_TICKS, ticks);
        }
    }

    public boolean isHealNullified() {
        return this.entityData.get(HEAL_NULLIFY_TICKS) > 0;
    }

    public boolean isAntiNullified() {
        return this.entityData.get(ANTI_NULLIFY_TICKS) > 0;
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

    public static int resolveActiveMainMode(float hpRatio, long gameTime) {
        if (hpRatio <= 0.25F) {
            int slot = (int) (Math.floorDiv(gameTime, LAST_PHASE_ROTATION_TICKS) % 3L);
            return switch (slot) {
                case 0 -> MAIN_MODE_HEAL;
                case 1 -> MAIN_MODE_ANTI;
                default -> MAIN_MODE_NORMAL;
            };
        }
        if (hpRatio <= 0.50F) {
            return MAIN_MODE_ANTI;
        }
        if (hpRatio <= 0.75F) {
            return MAIN_MODE_HEAL;
        }
        return MAIN_MODE_NORMAL;
    }

    public int getActiveMainMode() {
        int baseMode = resolveActiveMainMode(getHpRatio(), this.level().getGameTime());
        if (baseMode == MAIN_MODE_HEAL && this.isHealNullified()) {
            return MAIN_MODE_NORMAL;
        }
        if (baseMode == MAIN_MODE_ANTI && this.isAntiNullified()) {
            return MAIN_MODE_NORMAL;
        }
        return baseMode;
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
        compound.putInt("HealNullifyTicks", this.entityData.get(HEAL_NULLIFY_TICKS));
        compound.putInt("AntiNullifyTicks", this.entityData.get(ANTI_NULLIFY_TICKS));
        if (this.homePosition != null) {
            compound.putDouble("HomeX", this.homePosition.x);
            compound.putDouble("HomeY", this.homePosition.y);
            compound.putDouble("HomeZ", this.homePosition.z);
            compound.putFloat("HomeYaw", this.homeYaw);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("GamingMode")) {
            this.setGamingMode(compound.getBoolean("GamingMode"));
        }
        if (compound.contains("HealNullifyTicks")) {
            this.entityData.set(HEAL_NULLIFY_TICKS, compound.getInt("HealNullifyTicks"));
        }
        if (compound.contains("AntiNullifyTicks")) {
            this.entityData.set(ANTI_NULLIFY_TICKS, compound.getInt("AntiNullifyTicks"));
        }
        if (compound.contains("HomeX") && compound.contains("HomeY") && compound.contains("HomeZ")) {
            this.homePosition = new Vec3(
                    compound.getDouble("HomeX"),
                    compound.getDouble("HomeY"),
                    compound.getDouble("HomeZ")
            );
            this.homeYaw = compound.getFloat("HomeYaw");
            this.setSpawning(false);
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
        this.goalSelector.addGoal(1, new InnocentAbyssCombatGoal(this));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 144.0F));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
        // 敵対モブ（カタクリズム等のボスを含む）も自動索敵して攻撃対象にする
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(
                this, Mob.class, 10, false, false,
                target -> this.hateManager.isValidCombatTarget(target)
        ));
    }

    @Override
    public void aiStep() {
        if (this.isSpawning()) {
            // spawnアニメーション再生中にゆっくり上昇する
            this.setDeltaMovement(0.0D, SPAWN_ASCEND_SPEED, 0.0D);
            super.aiStep();
            if (!this.level().isClientSide) {
                this.spawnTimer++;
                if (this.spawnTimer >= SPAWN_ANIMATION_TICKS) {
                    this.setSpawning(false);
                    this.setDeltaMovement(Vec3.ZERO);
                    // 上昇完了時の座標と向きを「スポーン定位置」として記憶
                    this.homePosition = this.position();
                    this.homeYaw = this.getYRot();
                }
            }
            return;
        }

        if (!this.level().isClientSide && this.homePosition == null) {
            this.homePosition = this.position();
            this.homeYaw = this.getYRot();
        }

        super.aiStep();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());

        // 無力化タイマーのカウントダウン
        int currentHealNullify = this.entityData.get(HEAL_NULLIFY_TICKS);
        if (currentHealNullify > 0) {
            this.entityData.set(HEAL_NULLIFY_TICKS, currentHealNullify - 1);
        }
        int currentAntiNullify = this.entityData.get(ANTI_NULLIFY_TICKS);
        if (currentAntiNullify > 0) {
            this.entityData.set(ANTI_NULLIFY_TICKS, currentAntiNullify - 1);
        }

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

    public float getHpRatio() {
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
        return normalized * normalized * Mth.sqrt(normalized);
    }

    // =========================================================================
    // 被弾時のサブスライダー判定（プレイヤー限定）・メイン形態効果・軽減チェーン
    // =========================================================================
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide && !this.isSpawning() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (amount > 0.0F) {
                if (source.getEntity() instanceof LivingEntity attacker) {
                    this.hateManager.addThreat(attacker, amount);
                }

                // プレイヤーからの攻撃のみサブゲージのシステムを適用する（モブの攻撃は対象外）
                if (source.getEntity() instanceof Player) {
                    SharedSliderState state = getSharedSlider(this.level());
                    float worldHpRatio = getLowestWorldBossHpRatio();
                    boolean isValidHitFrame = (this.invulnerableTime <= 10 || amount > this.lastHurt);

                    if (state.mode == SUB_MODE_LOCKED) {
                        state.timer = getLockDurationTicks(worldHpRatio);
                        syncFromSharedSlider(state);
                        if (isValidHitFrame) {
                            applyMainModePhaseEffects(source, amount, 0.0F);
                        }
                        return false;
                    }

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

                    if (isValidHitFrame) {
                        applyMainModePhaseEffects(source, amount, subMult);
                    }

                    if (state.mode == SUB_MODE_NORMAL && subMult <= 0.0F) {
                        return false;
                    }
                }
            }
        }
        return super.hurt(source, amount);
    }

    private void applyMainModePhaseEffects(DamageSource source, float rawPlayerDamage, float subPassMultiplier) {
        if (rawPlayerDamage <= 0.0F || source.is(DamageTypes.THORNS)) {
            return;
        }

        // getActiveMainMode() は無力化中の対象モードを自動的に MAIN_MODE_NORMAL へ変換する
        int activeMode = getActiveMainMode();
        if (activeMode == MAIN_MODE_NORMAL) {
            return;
        }

        float deductedRatio = Mth.clamp(1.0F - subPassMultiplier, 0.0F, 1.0F);
        if (deductedRatio <= 0.0F) {
            return;
        }

        if (activeMode == MAIN_MODE_HEAL && this.isAlive()) {
            float healAmount = deductedRatio * rawPlayerDamage;
            if (healAmount > 0.0F) {
                this.heal(healAmount);
                this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
            }
        }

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
            // プレイヤーからの攻撃のみサブスライダー倍率とチャンス移行を適用（モブは対象外）
            if (damageSource.getEntity() instanceof Player) {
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
            }

            damageAmount = applyDamageCaps(damageAmount);
        }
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
        float inflationExcess = damage - INFLATION_CAP_THRESHOLD;
        return INFLATION_CAP_BASE + INFLATION_CAP_SCALE * (float) Math.log(1.0D + (inflationExcess / INFLATION_CAP_SCALE));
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
        controllers.add(new AnimationController<>(this, "main_controller", 2, state -> {
            if (this.isSpawning()) {
                return state.setAndContinue(SPAWN_ANIM);
            }
            String attackAnim = this.getAttackAnimation();
            if (!attackAnim.isEmpty()) {
                return state.setAndContinue(RawAnimation.begin().thenPlay(attackAnim));
            }
            return PlayState.STOP;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}