package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.entity.innocent_abyss.InnocentAbyssCombatGoal;
import net.hectare100.benthosbathos.entity.innocent_abyss.InnocentAbyssHateManager;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

public class InnocentAbyssEntity extends Monster implements GeoEntity {
    private static final int SPAWN_ANIMATION_TICKS = 80;

    // メインゲージの実効モード定数
    public static final int MAIN_MODE_NORMAL = 0;
    public static final int MAIN_MODE_HEAL = 1;
    public static final int MAIN_MODE_ANTI = 2;

    // ラストフェーズ（HP25%以下）のローテーション間隔（100 tick = 5秒）
    public static final long LAST_PHASE_ROTATION_TICKS = 100L;

    // サブスライダーの状態定数
    public static final int SUB_MODE_NORMAL = 0;
    public static final int SUB_MODE_CHANCE = 1;
    public static final int SUB_MODE_COOLDOWN = 2;
    public static final int SUB_MODE_LOCKED = 3;

    public static final float SUB_SLIDER_LOCK_STEP_PER_TICK = 1.0F / 12.0F;
    public static final float CENTER_ACCEL_MAX_BOOST = 2.2F;

    private static final EntityDataAccessor<Boolean> IS_SPAWNING =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_GAMING_MODE =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> BOSS_BAR_ID =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> NULLIFY_TICKS =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> NULLIFY_ANTI_TICKS =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> ATTACK_ANIM =
            SynchedEntityData.defineId(InnocentAbyssEntity.class, EntityDataSerializers.STRING);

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
    // ワールド（Level）単位で1つだけ存在する共有サブスライダー管理（O(1)アクセス）
    // =========================================================================
    private static final Map<Level, SharedSliderState> SHARED_SLIDERS = new WeakHashMap<>();

    private static class SharedSliderState {
        final Set<InnocentAbyssEntity> activeBosses = Collections.newSetFromMap(new WeakHashMap<>());
        float pos = 0.5F;
        int dir = 1;
        int mode = SUB_MODE_NORMAL;
        int timer = 0;
        float stepPerTick = 1.0F / 30.0F;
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
    private static final float INFLATION_CAP_BASE =
            SOFT_CAP_THRESHOLD + SOFT_CAP_SCALE * (float) Math.log(
                    1.0D + ((INFLATION_CAP_THRESHOLD - SOFT_CAP_THRESHOLD) / SOFT_CAP_SCALE)
            );

    // =========================================================================
    // 3段マルチパート判定のサイズ・位置基準定数（調整したい場合はここを変更）
    // =========================================================================
    private static final float BASE_PART_WIDTH = 17.5F;
    private static final float BASE_PART_HEIGHT = 16.0F;
    private static final double BASE_CENTER_FORWARD_OFFSET = -1.0D;
    // 前面の基準位置（ボス中心から前方へ +7.75m）
    private static final double FRONT_REFERENCE_OFFSET = BASE_CENTER_FORWARD_OFFSET + (BASE_PART_WIDTH * 0.5D);

    // 1. 腰部（基準マルチパートを前面固定で幅1.3倍へ拡張）
    private static final float WAIST_WIDTH = BASE_PART_WIDTH * 1.3F;      // 22.75F
    private static final float WAIST_HEIGHT = BASE_PART_HEIGHT;           // 16.0F
    private static final double WAIST_Y_OFFSET = 20.5D;
    private static final double WAIST_FORWARD_OFFSET = FRONT_REFERENCE_OFFSET - (WAIST_WIDTH * 0.5D); // -3.625D

    // 2. 下部（腰部と同じサイズで、幅の35%分だけ後ろへシフト）
    private static final float LOWER_WIDTH = WAIST_WIDTH;                 // 22.75F
    private static final float LOWER_HEIGHT = WAIST_HEIGHT;               // 16.0F
    private static final double LOWER_Y_OFFSET = WAIST_Y_OFFSET - LOWER_HEIGHT; // 4.5D
    private static final double LOWER_FORWARD_OFFSET = WAIST_FORWARD_OFFSET - (WAIST_WIDTH * 0.35D); // -11.5875D

    // 3. 上半身（高さ2倍・幅80%で、前面を腰部の前面と一致させて配置）
    private static final float UPPER_WIDTH = WAIST_WIDTH * 0.8F;          // 18.2F
    private static final float UPPER_HEIGHT = WAIST_HEIGHT * 2.0F;        // 32.0F
    private static final double UPPER_Y_OFFSET = WAIST_Y_OFFSET + WAIST_HEIGHT; // 36.5D
    private static final double UPPER_FORWARD_OFFSET = FRONT_REFERENCE_OFFSET - (UPPER_WIDTH * 0.5D); // -1.35D

    private static final RawAnimation SPAWN_ANIM = RawAnimation.begin().thenPlayAndHold("spown");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final InnocentAbyssHateManager hateManager = new InnocentAbyssHateManager(this);
    @Nullable
    private InnocentAbyssCombatGoal combatGoal;

    // =========================================================================
    // 3段構成マルチパート（下部・腰部・上半身）
    // =========================================================================
    private final InnocentAbyssPartEntity lowerPart;
    private final InnocentAbyssPartEntity waistPart;
    private final InnocentAbyssPartEntity upperPart;
    private final InnocentAbyssPartEntity[] parts;

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            this.getDisplayName(),
            BossEvent.BossBarColor.PINK,
            BossEvent.BossBarOverlay.PROGRESS
    );

    private int spawnTimer = 0;
    private Vec3 homePosition = Vec3.ZERO;
    private float homeYaw = 0.0F;
    private boolean hasHomePosition = false;
    private float lastSyncedBossBarProgress = -1.0F;

    // 貫通弾や範囲攻撃による同一tick内の多重ヒット防止用
    private long lastPartHitGameTime = -1L;
    @Nullable
    private UUID lastPartAttackerUuid = null;

    public InnocentAbyssEntity(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 200;
        this.setNoGravity(true);
        this.noPhysics = true;

        this.lowerPart = new InnocentAbyssPartEntity(this, "lower", LOWER_WIDTH, LOWER_HEIGHT);
        this.waistPart = new InnocentAbyssPartEntity(this, "waist", WAIST_WIDTH, WAIST_HEIGHT);
        this.upperPart = new InnocentAbyssPartEntity(this, "upper", UPPER_WIDTH, UPPER_HEIGHT);
        this.parts = new InnocentAbyssPartEntity[]{ this.lowerPart, this.waistPart, this.upperPart };

        if (!level.isClientSide) {
            this.entityData.set(BOSS_BAR_ID, Optional.of(this.bossEvent.getId()));
            SharedSliderState shared = getSharedSlider(level);
            shared.activeBosses.add(this);
            syncFromSharedSlider(shared);
        }
    }

    /**
     * 渡されたEntityがボス本体または子パーツのいずれであっても、ボス本体を返す
     */
    @Nullable
    public static InnocentAbyssEntity unwrap(@Nullable Entity entity) {
        if (entity instanceof InnocentAbyssEntity boss) {
            return boss;
        }
        if (entity instanceof InnocentAbyssPartEntity part) {
            return part.getParent();
        }
        return null;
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
        builder.define(NULLIFY_TICKS, 0);
        builder.define(NULLIFY_ANTI_TICKS, 0);
        builder.define(ATTACK_ANIM, "");
        builder.define(SUB_SLIDER_POS, 0.5F);
        builder.define(SUB_SLIDER_DIR, 1);
        builder.define(SUB_SLIDER_MODE, SUB_MODE_NORMAL);
        builder.define(SUB_SLIDER_STEP, 1.0F / 30.0F);
        builder.define(SUB_SLIDER_HP_RATIO, 1.0F);
    }

    @Override
    protected void registerGoals() {
        // 索敵と注視は InnocentAbyssCombatGoal / HateManager が担うため、144mバニラプレイヤー走査は登録しない
        this.combatGoal = new InnocentAbyssCombatGoal(this);
        this.goalSelector.addGoal(1, this.combatGoal);
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
    }

    // =========================================================================
    // マルチパート当たり判定の公開とID同期
    // =========================================================================
    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public PartEntity<?>[] getParts() {
        return this.parts;
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        this.lowerPart.setId(id + 1);
        this.waistPart.setId(id + 2);
        this.upperPart.setId(id + 3);
    }

    /**
     * マルチパートが攻撃を受けたときの集約ハンドラ（同一tick内の多重判定を防止）
     */
    public boolean hurtFromPart(InnocentAbyssPartEntity part, DamageSource source, float amount) {
        if (!this.level().isClientSide) {
            long gameTime = this.level().getGameTime();
            Entity attacker = source.getEntity();
            UUID attackerId = attacker != null ? attacker.getUUID() : null;
            if (this.lastPartHitGameTime == gameTime
                    && ((attackerId == null && this.lastPartAttackerUuid == null)
                    || (attackerId != null && attackerId.equals(this.lastPartAttackerUuid)))) {
                return false;
            }
            this.lastPartHitGameTime = gameTime;
            this.lastPartAttackerUuid = attackerId;
        }
        return this.hurt(source, amount);
    }

    // =========================================================================
    // 軽量化のための物理押し出し・ブロック内走査の無効化
    // =========================================================================
    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    protected void checkInsideBlocks() {
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return this.getBoundingBox().inflate(18.0D, 26.0D, 18.0D);
    }

    // =========================================================================
    // 各種ゲッター・セッター
    // =========================================================================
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

    public InnocentAbyssHateManager getHateManager() {
        return this.hateManager;
    }

    /**
     * デバッグアイテム用：指定した技IDを強制的に発動させる
     */
    public boolean forceTriggerAttack(String actionId, LivingEntity target) {
        if (this.combatGoal == null) {
            return false;
        }
        if (this.isSpawning()) {
            this.setSpawning(false);
        }
        return this.combatGoal.forceStartAction(actionId, target);
    }

    public Vec3 getHomePosition() {
        return this.hasHomePosition ? this.homePosition : this.position();
    }

    public float getHomeYaw() {
        return this.hasHomePosition ? this.homeYaw : this.getYRot();
    }

    public void setAttackAnimation(String animName) {
        String safe = animName != null ? animName : "";
        if (!safe.equals(this.entityData.get(ATTACK_ANIM))) {
            this.entityData.set(ATTACK_ANIM, safe);
        }
    }

    public String getAttackAnimation() {
        return this.entityData.get(ATTACK_ANIM);
    }

    public float getHueShift(float partialTick) {
        if (!isGamingMode()) {
            return 0.0F;
        }
        return ((this.tickCount + partialTick) * 0.0045F) % 1.0F;
    }

    public void nullifyHealOnly(int ticks) {
        int current = this.entityData.get(NULLIFY_TICKS);
        if (ticks > current) {
            this.entityData.set(NULLIFY_TICKS, ticks);
        }
    }

    public void nullifyHealAndAnti(int ticks) {
        nullifyHealOnly(ticks);
        int currentAnti = this.entityData.get(NULLIFY_ANTI_TICKS);
        if (ticks > currentAnti) {
            this.entityData.set(NULLIFY_ANTI_TICKS, ticks);
        }
    }

    public boolean isHealNullified() {
        return this.entityData.get(NULLIFY_TICKS) > 0;
    }

    public boolean isAntiNullified() {
        return this.entityData.get(NULLIFY_ANTI_TICKS) > 0;
    }

    public boolean isHealAndAntiNullified() {
        return isHealNullified() && isAntiNullified();
    }

    public float getHpRatio() {
        float maxHp = this.getMaxHealth();
        return maxHp > 0.0F ? Mth.clamp(this.getHealth() / maxHp, 0.0F, 1.0F) : 0.0F;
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

    public float getSubSliderHpRatio() {
        return this.entityData.get(SUB_SLIDER_HP_RATIO);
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

    public static int resolveActiveMainMode(float hpRatio, long gameTime) {
        if (hpRatio > 0.75F) {
            return MAIN_MODE_NORMAL;
        }
        if (hpRatio > 0.50F) {
            return MAIN_MODE_HEAL;
        }
        if (hpRatio > 0.25F) {
            return MAIN_MODE_ANTI;
        }
        long cycle = Math.floorMod(gameTime / LAST_PHASE_ROTATION_TICKS, 2L);
        return cycle == 0L ? MAIN_MODE_HEAL : MAIN_MODE_ANTI;
    }

    public int getActiveMainMode() {
        int baseMode = resolveActiveMainMode(getHpRatio(), this.level().getGameTime());
        if (this.isHealNullified() && baseMode == MAIN_MODE_HEAL) {
            return MAIN_MODE_NORMAL;
        }
        if (this.isAntiNullified() && baseMode == MAIN_MODE_ANTI) {
            return MAIN_MODE_NORMAL;
        }
        return baseMode;
    }

    // =========================================================================
    // 毎tick更新・3段マルチパート位置同期・共有サブスライダー進行
    // =========================================================================
    @Override
    public void aiStep() {
        super.aiStep();

        if (!this.hasHomePosition) {
            this.homePosition = this.position();
            this.homeYaw = this.getYRot();
            this.hasHomePosition = true;
        }

        // クライアント・サーバー双方で3段マルチパート（下部・腰部・上半身）の位置を同期
        updateMultipartPositions();

        if (this.level().isClientSide) {
            return;
        }

        if (this.isSpawning()) {
            this.setDeltaMovement(Vec3.ZERO);
            this.spawnTimer++;
            if (this.spawnTimer >= SPAWN_ANIMATION_TICKS) {
                this.setSpawning(false);
            }
        }

        int currentNullify = this.entityData.get(NULLIFY_TICKS);
        if (currentNullify > 0) {
            this.entityData.set(NULLIFY_TICKS, currentNullify - 1);
        }

        int currentAntiNullify = this.entityData.get(NULLIFY_ANTI_TICKS);
        if (currentAntiNullify > 0) {
            this.entityData.set(NULLIFY_ANTI_TICKS, currentAntiNullify - 1);
        }

        SharedSliderState shared = getSharedSlider(this.level());
        shared.activeBosses.add(this);
        tickSharedSliderIfNeeded(shared);
        syncFromSharedSlider(shared);

        float hpRatio = getHpRatio();
        if (hpRatio != this.lastSyncedBossBarProgress) {
            this.lastSyncedBossBarProgress = hpRatio;
            this.bossEvent.setProgress(hpRatio);
        }
    }

    private void updateMultipartPositions() {
        float yawRad = this.yBodyRot * Mth.DEG_TO_RAD;
        double forwardX = -Math.sin(yawRad);
        double forwardZ = Math.cos(yawRad);

        positionPart(this.lowerPart, forwardX, forwardZ, LOWER_FORWARD_OFFSET, LOWER_Y_OFFSET);
        positionPart(this.waistPart, forwardX, forwardZ, WAIST_FORWARD_OFFSET, WAIST_Y_OFFSET);
        positionPart(this.upperPart, forwardX, forwardZ, UPPER_FORWARD_OFFSET, UPPER_Y_OFFSET);
    }

    private void positionPart(InnocentAbyssPartEntity part, double forwardX, double forwardZ,
                              double forwardOffset, double yOffset) {
        part.setOldPosAndRot();
        part.setPos(
                this.getX() + forwardX * forwardOffset,
                this.getY() + yOffset,
                this.getZ() + forwardZ * forwardOffset
        );
    }

    private void tickSharedSliderIfNeeded(SharedSliderState state) {
        long gameTime = this.level().getGameTime();
        if (state.lastUpdatedGameTime == gameTime) {
            return;
        }
        state.lastUpdatedGameTime = gameTime;

        float lowestHpRatio = 1.0F;
        for (InnocentAbyssEntity boss : state.activeBosses) {
            if (boss != null && boss.isAlive() && !boss.isRemoved()) {
                lowestHpRatio = Math.min(lowestHpRatio, boss.getHpRatio());
            }
        }
        state.hpRatio = lowestHpRatio;

        float cycleSeconds = 2.0F + 2.0F * lowestHpRatio;
        state.stepPerTick = 1.0F / (cycleSeconds * 10.0F);

        if (state.mode == SUB_MODE_CHANCE) {
            state.timer--;
            if (state.timer == 30 || state.timer == 20 || state.timer == 10) {
                float pitch = 0.9F + (30 - state.timer) * 0.015F;
                playBossSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 3.5F, pitch);
            }
            if (state.timer <= 0) {
                state.mode = SUB_MODE_COOLDOWN;
                state.timer = getCooldownDurationTicks(lowestHpRatio);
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

        float dynamicStep = computeDynamicStep(state.stepPerTick, state.pos, lowestHpRatio);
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

    private void syncFromSharedSlider(SharedSliderState state) {
        if (this.entityData.get(SUB_SLIDER_POS) != state.pos) {
            this.entityData.set(SUB_SLIDER_POS, state.pos);
        }
        if (this.entityData.get(SUB_SLIDER_DIR) != state.dir) {
            this.entityData.set(SUB_SLIDER_DIR, state.dir);
        }
        if (this.entityData.get(SUB_SLIDER_MODE) != state.mode) {
            this.entityData.set(SUB_SLIDER_MODE, state.mode);
        }
        if (this.entityData.get(SUB_SLIDER_STEP) != state.stepPerTick) {
            this.entityData.set(SUB_SLIDER_STEP, state.stepPerTick);
        }
        if (this.entityData.get(SUB_SLIDER_HP_RATIO) != state.hpRatio) {
            this.entityData.set(SUB_SLIDER_HP_RATIO, state.hpRatio);
        }
    }

    private int getChanceDurationTicks(float hpRatio) {
        return Math.max(1, Math.round((2.0F + 2.0F * hpRatio) * 20.0F));
    }

    private int getCooldownDurationTicks(float hpRatio) {
        return Math.max(1, Math.round((5.0F - 2.0F * hpRatio) * 20.0F));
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
    // 被弾時のサブスライダー判定 ＆ ダメージ軽減チェーン
    // =========================================================================
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide && !this.isSpawning() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (amount > 0.0F) {
                SharedSliderState state = getSharedSlider(this.level());
                float worldHpRatio = state.hpRatio;
                int mode = state.mode;

                if (mode == SUB_MODE_LOCKED) {
                    state.timer = getLockDurationTicks(worldHpRatio);
                    syncFromSharedSlider(state);
                    playBossSound(SoundEvents.ANVIL_LAND, 2.0F, 0.75F);
                    return false;
                }

                if (mode == SUB_MODE_COOLDOWN) {
                    state.dir = state.pos < 0.5F ? -1 : 1;
                    state.mode = SUB_MODE_LOCKED;
                    state.timer = getLockDurationTicks(worldHpRatio);
                    syncFromSharedSlider(state);
                    playBossSound(SoundEvents.ANVIL_LAND, 2.5F, 0.75F);
                    return false;
                }

                if (mode == SUB_MODE_NORMAL && getSubSliderDamageMultiplier() <= 0.0F) {
                    return false;
                }
            }
        }
        return super.hurt(source, amount);
    }

    @Override
    protected void actuallyHurt(DamageSource damageSource, float damageAmount) {
        if (this.isInvulnerableTo(damageSource)) {
            return;
        }

        boolean isBypassesInvul = damageSource.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || damageSource.is(DamageTypes.GENERIC_KILL);

        if (!isBypassesInvul) {
            float passRatio = getSubSliderDamageMultiplier();
            float rawIncoming = damageAmount;
            float deducted = rawIncoming * (1.0F - passRatio);
            damageAmount = rawIncoming * passRatio;

            if (!this.level().isClientSide) {
                SharedSliderState state = getSharedSlider(this.level());

                int activeMode = getActiveMainMode();
                if (activeMode == MAIN_MODE_HEAL && deducted > 0.0F) {
                    this.heal(deducted);
                } else if (activeMode == MAIN_MODE_ANTI && deducted > 0.0F) {
                    if (damageSource.getEntity() instanceof LivingEntity attacker && attacker != this) {
                        attacker.hurt(this.damageSources().thorns(this), deducted);
                    }
                }

                if (damageAmount > 0.0F && state.mode == SUB_MODE_NORMAL) {
                    state.mode = SUB_MODE_CHANCE;
                    state.timer = getChanceDurationTicks(state.hpRatio);
                    syncFromSharedSlider(state);
                    playBossSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 1.0F);
                    playBossSound(SoundEvents.PLAYER_LEVELUP, 4.0F, 1.0F);
                }

                if (damageSource.getEntity() instanceof LivingEntity attacker) {
                    this.hateManager.addThreat(attacker, rawIncoming);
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

    private void playBossSound(SoundEvent sound, float volume, float pitch) {
        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 center = this.getBoundingBox().getCenter();
            serverLevel.playSound(null, center.x, center.y, center.z, sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (this.isSpawning() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("GamingMode", isGamingMode());
        tag.putInt("NullifyTicks", this.entityData.get(NULLIFY_TICKS));
        tag.putInt("NullifyAntiTicks", this.entityData.get(NULLIFY_ANTI_TICKS));
        tag.putInt("SpawnTimer", this.spawnTimer);
        tag.putBoolean("IsSpawning", isSpawning());
        if (this.hasHomePosition) {
            tag.putBoolean("HasHome", true);
            tag.putDouble("HomeX", this.homePosition.x);
            tag.putDouble("HomeY", this.homePosition.y);
            tag.putDouble("HomeZ", this.homePosition.z);
            tag.putFloat("HomeYaw", this.homeYaw);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("GamingMode")) {
            setGamingMode(tag.getBoolean("GamingMode"));
        }
        if (tag.contains("NullifyTicks")) {
            this.entityData.set(NULLIFY_TICKS, tag.getInt("NullifyTicks"));
        }
        if (tag.contains("NullifyAntiTicks")) {
            this.entityData.set(NULLIFY_ANTI_TICKS, tag.getInt("NullifyAntiTicks"));
        }
        if (tag.contains("SpawnTimer")) {
            this.spawnTimer = tag.getInt("SpawnTimer");
        }
        if (tag.contains("IsSpawning")) {
            setSpawning(tag.getBoolean("IsSpawning"));
        }
        if (tag.getBoolean("HasHome")) {
            this.homePosition = new Vec3(tag.getDouble("HomeX"), tag.getDouble("HomeY"), tag.getDouble("HomeZ"));
            this.homeYaw = tag.getFloat("HomeYaw");
            this.hasHomePosition = true;
        }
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
                return state.setAndContinue(RawAnimation.begin().thenLoop(attackAnim));
            }
            return PlayState.STOP;
        }));
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);

        int dropCount = 16;
        for (int i = 0; i < dropCount; i++) {
            double angle = (Math.PI * 2.0 * i / dropCount) + (this.random.nextDouble() - 0.5) * 0.25;
            double speed = 0.25 + this.random.nextDouble() * 0.20;
            double vx = Math.cos(angle) * speed;
            double vy = 0.35 + this.random.nextDouble() * 0.20;
            double vz = Math.sin(angle) * speed;

            ItemStack stack = new ItemStack(ModItems.DECOMPOSER_FASCIA.get());
            ItemEntity itemEntity = new ItemEntity(
                    level,
                    this.getX(),
                    this.getY() + this.getBbHeight() * 0.5,
                    this.getZ(),
                    stack
            );
            itemEntity.setDeltaMovement(vx, vy, vz);
            itemEntity.setDefaultPickUpDelay();
            level.addFreshEntity(itemEntity);
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}