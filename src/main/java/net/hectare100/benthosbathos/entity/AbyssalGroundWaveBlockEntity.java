package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class AbyssalGroundWaveBlockEntity extends Entity {

    private static final EntityDataAccessor<BlockState> DATA_BLOCK_STATE =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.BLOCK_STATE);
    private static final EntityDataAccessor<Integer> DATA_DURATION =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_MAX_HEIGHT =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TILT_X =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TILT_Z =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BLOCK_SCALE =
            SynchedEntityData.defineId(AbyssalGroundWaveBlockEntity.class, EntityDataSerializers.FLOAT);

    public AbyssalGroundWaveBlockEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
    }

    public AbyssalGroundWaveBlockEntity(Level level, double x, double y, double z,
                                        BlockState state, int durationTicks,
                                        float maxHeight, float tiltXDeg, float tiltZDeg, float scale) {
        this(ModEntities.ABYSSAL_GROUND_WAVE_BLOCK.get(), level);
        this.setPos(x, y, z);
        this.xo = x;
        this.yo = y;
        this.zo = z;
        this.entityData.set(DATA_BLOCK_STATE, state);
        this.entityData.set(DATA_DURATION, Math.max(4, durationTicks));
        this.entityData.set(DATA_MAX_HEIGHT, maxHeight);
        this.entityData.set(DATA_TILT_X, tiltXDeg);
        this.entityData.set(DATA_TILT_Z, tiltZDeg);
        this.entityData.set(DATA_BLOCK_SCALE, scale);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_BLOCK_STATE, Blocks.STONE.defaultBlockState());
        builder.define(DATA_DURATION, 14);
        builder.define(DATA_MAX_HEIGHT, 0.95F);
        builder.define(DATA_TILT_X, 0.0F);
        builder.define(DATA_TILT_Z, 0.0F);
        builder.define(DATA_BLOCK_SCALE, 1.02F);
    }

    @Override
    public void tick() {
        this.baseTick();
        if (!this.level().isClientSide && this.tickCount >= getDuration()) {
            this.discard();
        }
    }

    public BlockState getBlockState() {
        return this.entityData.get(DATA_BLOCK_STATE);
    }

    public int getDuration() {
        return Math.max(1, this.entityData.get(DATA_DURATION));
    }

    public float getMaxHeight() {
        return this.entityData.get(DATA_MAX_HEIGHT);
    }

    public float getTiltX() {
        return this.entityData.get(DATA_TILT_X);
    }

    public float getTiltZ() {
        return this.entityData.get(DATA_TILT_Z);
    }

    public float getBlockScale() {
        return this.entityData.get(DATA_BLOCK_SCALE);
    }

    /**
     * 0.0（出現） -> 0.5（頂点） -> 1.0（沈降完了）の補間進行度を返す
     */
    public float getProgress(float partialTick) {
        return Mth.clamp((this.tickCount + partialTick) / (float) getDuration(), 0.0F, 1.0F);
    }

    /**
     * sin波による隆起量（-0.85からせり上がり、頂点で +maxHeight まで飛び出し、再び地中へ沈む）
     */
    public float getVerticalOffset(float partialTick) {
        float progress = getProgress(partialTick);
        float wave = Mth.sin(progress * Mth.PI);
        return -0.85F + wave * (0.85F + getMaxHeight());
    }

    /**
     * 隆起の頂点に向かって傾きが強まり、沈降時に戻る係数
     */
    public float getTiltFactor(float partialTick) {
        float progress = getProgress(partialTick);
        return Mth.sin(progress * Mth.PI);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("BlockState")) {
            this.entityData.set(DATA_BLOCK_STATE, NbtUtils.readBlockState(this.level().holderLookup(Registries.BLOCK), tag.getCompound("BlockState")));
        }
        if (tag.contains("Duration")) {
            this.entityData.set(DATA_DURATION, tag.getInt("Duration"));
        }
        if (tag.contains("MaxHeight")) {
            this.entityData.set(DATA_MAX_HEIGHT, tag.getFloat("MaxHeight"));
        }
        if (tag.contains("TiltX")) {
            this.entityData.set(DATA_TILT_X, tag.getFloat("TiltX"));
        }
        if (tag.contains("TiltZ")) {
            this.entityData.set(DATA_TILT_Z, tag.getFloat("TiltZ"));
        }
        if (tag.contains("Scale")) {
            this.entityData.set(DATA_BLOCK_SCALE, tag.getFloat("Scale"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.put("BlockState", NbtUtils.writeBlockState(getBlockState()));
        tag.putInt("Duration", getDuration());
        tag.putFloat("MaxHeight", getMaxHeight());
        tag.putFloat("TiltX", getTiltX());
        tag.putFloat("TiltZ", getTiltZ());
        tag.putFloat("Scale", getBlockScale());
    }
}