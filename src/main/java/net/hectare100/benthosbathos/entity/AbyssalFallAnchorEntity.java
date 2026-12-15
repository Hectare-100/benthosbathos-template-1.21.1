package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.block.StarfallPortalBlock;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

public class AbyssalFallAnchorEntity extends Entity {
    public static final int TOTAL_FALL_TICKS = 360;      // 18.0秒間の落下演出
    public static final int ENCROACH_START_TICK = 140;   // 7.0秒後から下側からの亀裂・崩壊を開始
    public static final int BLACKOUT_START_TICK = 290;   // 14.5秒後から3.5秒かけてじっくり暗転・消音

    private static final EntityDataAccessor<Integer> DATA_FALL_TICKS =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PLAYER_ID =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<BlockPos> DATA_PORTAL_MIN =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<BlockPos> DATA_PORTAL_MAX =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.BLOCK_POS);

    private boolean transferred = false;

    public AbyssalFallAnchorEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_FALL_TICKS, 0);
        builder.define(DATA_PLAYER_ID, -1);
        builder.define(DATA_PORTAL_MIN, BlockPos.ZERO);
        builder.define(DATA_PORTAL_MAX, BlockPos.ZERO);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return false;
    }

    public int getFallTicks() {
        return this.entityData.get(DATA_FALL_TICKS);
    }

    public void setTrackedPlayerId(int id) {
        this.entityData.set(DATA_PLAYER_ID, id);
    }

    public int getTrackedPlayerId() {
        return this.entityData.get(DATA_PLAYER_ID);
    }

    public void setPortalBounds(int minX, int y, int minZ, int maxX, int maxZ) {
        this.entityData.set(DATA_PORTAL_MIN, new BlockPos(minX, y, minZ));
        this.entityData.set(DATA_PORTAL_MAX, new BlockPos(maxX, y, maxZ));
    }

    public BlockPos getPortalMin() {
        return this.entityData.get(DATA_PORTAL_MIN);
    }

    public BlockPos getPortalMax() {
        return this.entityData.get(DATA_PORTAL_MAX);
    }

    public static float computeWallRiseOffset(float ageTicks) {
        float t = Math.max(0.0F, ageTicks);
        return 0.12F * t + 0.0058F * t * t + 0.000022F * t * t * t;
    }

    public static float computeSpeedRatio(float ageTicks) {
        return Mth.clamp(ageTicks / (float) TOTAL_FALL_TICKS, 0.0F, 1.0F);
    }

    /**
     * 視界の残存率（1.0 = 完全に視界あり -> 0.0 = 完全に暗闇へ消失）。
     * 下からの崩壊進行と終盤のじっくり暗転に連動し、音響フェードアウトにも共通使用する。
     */
    public static float computeRemainingVision(float ageTicks) {
        if (ageTicks < ENCROACH_START_TICK) {
            return 1.0F;
        }
        if (ageTicks < BLACKOUT_START_TICK) {
            float collapseSpan = (float) (BLACKOUT_START_TICK - ENCROACH_START_TICK);
            float t = Mth.clamp((ageTicks - ENCROACH_START_TICK) / Math.max(1.0F, collapseSpan), 0.0F, 1.0F);
            float eased = t * t * (3.0F - 2.0F * t);
            return Mth.lerp(eased, 1.0F, 0.24F);
        }
        float blackSpan = (float) (TOTAL_FALL_TICKS - BLACKOUT_START_TICK - 4);
        float b = Mth.clamp((ageTicks - BLACKOUT_START_TICK) / Math.max(1.0F, blackSpan), 0.0F, 1.0F);
        float easedBlack = b * b * (3.0F - 2.0F * b);
        return 0.24F * (1.0F - easedBlack);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.transferred) {
            if (!this.level().isClientSide) {
                this.discard();
            }
            return;
        }

        int ticks = getFallTicks() + 1;
        if (!this.level().isClientSide) {
            this.entityData.set(DATA_FALL_TICKS, ticks);
        }

        Entity tracked = this.level().getEntity(getTrackedPlayerId());
        BlockPos minPos = getPortalMin();
        BlockPos maxPos = getPortalMax();
        boolean hasValidBounds = !(minPos.equals(BlockPos.ZERO) && maxPos.equals(BlockPos.ZERO));

        if (tracked != null && hasValidBounds) {
            this.setPos(tracked.getX(), minPos.getY() + 0.25, tracked.getZ());
            constrainPlayerInsidePortal(tracked, minPos, maxPos);
        }

        if (this.level().isClientSide) {
            return;
        }

        if (!(tracked instanceof ServerPlayer player) || !player.isAlive() || player.level() != this.level()) {
            if (tracked instanceof ServerPlayer sp) {
                restorePlayerState(sp);
            }
            this.discard();
            return;
        }

        player.fallDistance = 0.0F;
        player.setInvisible(true);
        player.setNoGravity(true);

        if (ticks % 22 == 0) {
            float vision = computeRemainingVision(ticks);
            if (vision > 0.02F) {
                float speedRatio = computeSpeedRatio(ticks);
                float pitch = Mth.lerp(speedRatio, 0.50F, 0.78F);
                player.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 0.68F * vision, pitch);
            }
        }

        if (ticks >= TOTAL_FALL_TICKS) {
            this.transferred = true;
            completeDimensionTransfer(player);
            this.discard();
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!this.level().isClientSide) {
            Entity tracked = this.level().getEntity(getTrackedPlayerId());
            if (tracked instanceof ServerPlayer sp) {
                restorePlayerState(sp);
            }
        }
        super.remove(reason);
    }

    public static void constrainPlayerInsidePortal(Entity player, BlockPos minPos, BlockPos maxPos) {
        double margin = 0.42;
        double minX = minPos.getX() + margin;
        double maxX = maxPos.getX() + 1.0 - margin;
        double minZ = minPos.getZ() + margin;
        double maxZ = maxPos.getZ() + 1.0 - margin;
        double fixedY = minPos.getY() + 0.18;

        if (minX > maxX) {
            minX = maxX = (minPos.getX() + maxPos.getX() + 1.0) * 0.5;
        }
        if (minZ > maxZ) {
            minZ = maxZ = (minPos.getZ() + maxPos.getZ() + 1.0) * 0.5;
        }

        double clampedX = Mth.clamp(player.getX(), minX, maxX);
        double clampedZ = Mth.clamp(player.getZ(), minZ, maxZ);

        Vec3 vel = player.getDeltaMovement();
        player.setDeltaMovement(vel.x * 0.22, 0.0, vel.z * 0.22);

        if (Math.abs(player.getX() - clampedX) > 1.0E-4
                || Math.abs(player.getZ() - clampedZ) > 1.0E-4
                || Math.abs(player.getY() - fixedY) > 0.05) {
            player.setPos(clampedX, fixedY, clampedZ);
        }
    }

    private static void restorePlayerState(ServerPlayer player) {
        player.getPersistentData().remove("BenthosAbyssFalling");
        player.setInvisible(false);
        player.setNoGravity(false);
        player.fallDistance = 0.0F;
    }

    private void completeDimensionTransfer(ServerPlayer player) {
        if (!(this.level() instanceof ServerLevel currentLevel)) return;

        restorePlayerState(player);
        BlockPos fallbackPos = getPortalMin();

        // 転移先を星卸し「0層」へ明示指定
        ServerLevel targetLevel = currentLevel.getServer().getLevel(StarfallDimensions.STARFALL_0);
        if (targetLevel == null) {
            player.teleportTo(fallbackPos.getX() + 0.5, fallbackPos.getY() + 1.5, fallbackPos.getZ() + 0.5);
            return;
        }

        player.setPortalCooldown();
        BlockPos arrivalCenter = StarfallPortalBlock.buildArrivalSanctuary(targetLevel, new BlockPos(0, 64, 0));
        Vec3 destination = Vec3.atBottomCenterOf(arrivalCenter);

        DimensionTransition transition = new DimensionTransition(
                targetLevel,
                destination,
                Vec3.ZERO,
                player.getYRot(),
                0.0F,
                moved -> {
                    moved.fallDistance = 0.0F;
                    moved.setInvisible(false);
                    moved.setNoGravity(false);
                    moved.setPortalCooldown();
                    if (moved instanceof ServerPlayer sp) {
                        sp.getPersistentData().remove("BenthosAbyssFalling");
                        sp.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 45, 0, false, false, false));
                        sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 80, 0, true, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, true, false, true));
                    }
                }
        );

        Entity movedEntity = player.changeDimension(transition);
        if (movedEntity instanceof ServerPlayer movedPlayer) {
            restorePlayerState(movedPlayer);
            movedPlayer.setPortalCooldown();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("FallTicks")) {
            this.entityData.set(DATA_FALL_TICKS, tag.getInt("FallTicks"));
        }
        if (tag.contains("MinX")) {
            setPortalBounds(
                    tag.getInt("MinX"), tag.getInt("PortalY"), tag.getInt("MinZ"),
                    tag.getInt("MaxX"), tag.getInt("MaxZ")
            );
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("FallTicks", getFallTicks());
        BlockPos min = getPortalMin();
        BlockPos max = getPortalMax();
        tag.putInt("MinX", min.getX());
        tag.putInt("PortalY", min.getY());
        tag.putInt("MinZ", min.getZ());
        tag.putInt("MaxX", max.getX());
        tag.putInt("MaxZ", max.getZ());
    }
}