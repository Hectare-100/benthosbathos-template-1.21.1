package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.block.StarfallPortalBlock;
import net.hectare100.benthosbathos.world.AbyssalShaftManager;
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
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.Set;

public class AbyssalFallAnchorEntity extends Entity {
    public static final int TOTAL_FALL_TICKS  = 300; // 15秒落下
    public static final int VORTEX_START_TICK = 230; // 11.5秒目から視界飲み込み演出

    private static final EntityDataAccessor<Integer> DATA_FALL_TICKS =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PLAYER_ID =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<BlockPos> DATA_PORTAL_CENTER =
            SynchedEntityData.defineId(AbyssalFallAnchorEntity.class, EntityDataSerializers.BLOCK_POS);

    public AbyssalFallAnchorEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_FALL_TICKS, 0);
        builder.define(DATA_PLAYER_ID, -1);
        builder.define(DATA_PORTAL_CENTER, BlockPos.ZERO);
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

    public void setPortalCenter(BlockPos pos) {
        this.entityData.set(DATA_PORTAL_CENTER, pos.immutable());
    }

    public BlockPos getPortalCenter() {
        return this.entityData.get(DATA_PORTAL_CENTER);
    }

    @Override
    public void tick() {
        super.tick();
        int ticks = getFallTicks() + 1;
        if (!this.level().isClientSide) {
            this.entityData.set(DATA_FALL_TICKS, ticks);
        }

        Entity tracked = this.level().getEntity(getTrackedPlayerId());
        if (tracked != null) {
            this.setPos(tracked.getX(), tracked.getY(), tracked.getZ());
        }

        if (this.level().isClientSide) {
            return;
        }

        if (!(tracked instanceof ServerPlayer player) || !player.isAlive() || player.level() != this.level()) {
            if (this.level() instanceof ServerLevel serverLevel && !getPortalCenter().equals(BlockPos.ZERO)) {
                AbyssalShaftManager.cleanupShaft(serverLevel, getPortalCenter());
            }
            this.discard();
            return;
        }

        player.fallDistance = 0.0F;

        // 縦穴の下端（Y <= 258）に達したら、速度と視線を完全に維持したまま48ブロック上へシームレスループ
        if (player.getY() <= AbyssalShaftManager.LOOP_BOTTOM_Y && ticks < TOTAL_FALL_TICKS - 10) {
            Vec3 vel = player.getDeltaMovement();
            Set<RelativeMovement> relFlags = EnumSet.of(
                    RelativeMovement.X,
                    RelativeMovement.Z,
                    RelativeMovement.Y_ROT,
                    RelativeMovement.X_ROT
            );
            player.connection.teleport(0.0, player.getY() + AbyssalShaftManager.LOOP_HEIGHT, 0.0, 0.0F, 0.0F, relFlags);
            player.setDeltaMovement(vel);
            player.hurtMarked = true;
        }

        if (ticks % 20 == 0 && ticks < VORTEX_START_TICK) {
            float ratio = Mth.clamp((float) ticks / VORTEX_START_TICK, 0.0F, 1.0F);
            float pitch = 0.50F + ratio * 0.45F;
            player.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 0.75F, pitch);
            player.playNotifySound(SoundEvents.PORTAL_AMBIENT, SoundSource.AMBIENT, 0.55F, 0.52F + ratio * 0.35F);
        }

        if (ticks == VORTEX_START_TICK) {
            player.playNotifySound(SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.AMBIENT, 1.1F, 0.55F);
        }

        if (ticks >= TOTAL_FALL_TICKS) {
            completeDimensionTransfer(player);
            this.discard();
        }
    }

    private void completeDimensionTransfer(ServerPlayer player) {
        if (!(this.level() instanceof ServerLevel currentLevel)) {
            return;
        }

        BlockPos portalCenter = getPortalCenter();
        if (!portalCenter.equals(BlockPos.ZERO)) {
            AbyssalShaftManager.cleanupShaft(currentLevel, portalCenter);
        }

        ServerLevel targetLevel = currentLevel.getServer().getLevel(StarfallPortalBlock.STARFALL_DIM);
        if (targetLevel == null) {
            player.teleportTo(portalCenter.getX() + 0.5, portalCenter.getY() + 1.5, portalCenter.getZ() + 0.5);
            return;
        }

        player.fallDistance = 0.0F;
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
                    if (moved instanceof ServerPlayer sp) {
                        sp.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 45, 0, false, false, false));
                        sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 80, 0, true, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, true, false, true));
                    }
                }
        );
        player.changeDimension(transition);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("FallTicks")) {
            this.entityData.set(DATA_FALL_TICKS, tag.getInt("FallTicks"));
        }
        if (tag.contains("PortalX")) {
            setPortalCenter(new BlockPos(tag.getInt("PortalX"), tag.getInt("PortalY"), tag.getInt("PortalZ")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("FallTicks", getFallTicks());
        BlockPos c = getPortalCenter();
        tag.putInt("PortalX", c.getX());
        tag.putInt("PortalY", c.getY());
        tag.putInt("PortalZ", c.getZ());
    }
}