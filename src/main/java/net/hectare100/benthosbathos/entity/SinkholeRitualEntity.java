package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class SinkholeRitualEntity extends Entity {

    // 召喚演出の長さ（160 tick = 8.0秒）＋ 消滅フェードの長さ（60 tick = 3.0秒）
    public static final int RITUAL_DURATION_TICKS = 160;
    public static final int FADE_OUT_DURATION_TICKS = 60;
    public static final int TOTAL_VISUAL_TICKS = RITUAL_DURATION_TICKS + FADE_OUT_DURATION_TICKS;

    private static final int WATER_SCAN_TOP_Y = 90;
    private static final int WATER_SCAN_BOTTOM_Y = -48;

    private static final EntityDataAccessor<Float> SINKHOLE_RADIUS =
            SynchedEntityData.defineId(SinkholeRitualEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CENTER_WATER_Y =
            SynchedEntityData.defineId(SinkholeRitualEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RITUAL_TICK =
            SynchedEntityData.defineId(SinkholeRitualEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> BOSS_SPAWNED =
            SynchedEntityData.defineId(SinkholeRitualEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private UUID bossUuid = null;

    public SinkholeRitualEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public void initializeRitual(double centerX, double centerZ, double sinkholeRadius) {
        int bx = Mth.floor(centerX);
        int bz = Mth.floor(centerZ);
        int centerSurfaceY = findNearestWaterSurfaceY(this.level(), bx, bz, 24);

        this.setPos(bx + 0.5D, centerSurfaceY + 0.5D, bz + 0.5D);
        this.entityData.set(SINKHOLE_RADIUS, (float) sinkholeRadius);
        this.entityData.set(CENTER_WATER_Y, centerSurfaceY);
    }

    private static int findColumnWaterSurfaceY(Level level, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, WATER_SCAN_TOP_Y, z);
        for (int y = WATER_SCAN_TOP_Y; y >= WATER_SCAN_BOTTOM_Y; y--) {
            pos.setY(y);
            if (level.getFluidState(pos).is(FluidTags.WATER)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static int findNearestWaterSurfaceY(Level level, int x, int z, int fallbackY) {
        int direct = findColumnWaterSurfaceY(level, x, z);
        if (direct != Integer.MIN_VALUE) {
            return direct;
        }
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) {
                        continue;
                    }
                    int nearby = findColumnWaterSurfaceY(level, x + dx, z + dz);
                    if (nearby != Integer.MIN_VALUE) {
                        return nearby;
                    }
                }
            }
        }
        return fallbackY;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SINKHOLE_RADIUS, 24.0F);
        builder.define(CENTER_WATER_Y, 24);
        builder.define(RITUAL_TICK, 0);
        builder.define(BOSS_SPAWNED, false);
    }

    public float getSinkholeRadius() {
        return this.entityData.get(SINKHOLE_RADIUS);
    }

    public int getCenterWaterY() {
        return this.entityData.get(CENTER_WATER_Y);
    }

    public int getRitualTick() {
        return this.entityData.get(RITUAL_TICK);
    }

    public boolean isBossSpawned() {
        return this.entityData.get(BOSS_SPAWNED);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return this.getBoundingBox().inflate(110.0D, 150.0D, 110.0D);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        // 140m（140^2 = 19600）以内のみ描画
        return distance < 19600.0D;
    }

    @Override
    public void tick() {
        super.tick();

        if (this.level().isClientSide) {
            return;
        }

        ServerLevel serverLevel = (ServerLevel) this.level();

        // ブロック設置ゼロ・AABB検索ゼロの超軽量座標ガード＆弾き返し
        this.tickRepulsionField(serverLevel);

        int currentTick = this.getRitualTick();
        if (currentTick < TOTAL_VISUAL_TICKS) {
            int nextTick = currentTick + 1;
            this.entityData.set(RITUAL_TICK, nextTick);

            if (!this.isBossSpawned()) {
                this.tickSummonSounds(serverLevel, nextTick);
                if (nextTick >= RITUAL_DURATION_TICKS) {
                    this.spawnBossAboveSinkhole(serverLevel);
                }
            }
        }

        if (!this.isBossSpawned()) {
            return;
        }

        // ボス生存チェック（20tick = 1秒ごと）
        if (this.tickCount % 20 == 0) {
            Entity boss = (this.bossUuid != null) ? serverLevel.getEntity(this.bossUuid) : null;
            boolean bossAlive = (boss != null && boss.isAlive());
            if (!bossAlive && this.bossUuid == null) {
                bossAlive = !serverLevel.getEntitiesOfClass(
                        InnocentAbyssEntity.class,
                        this.getBoundingBox().inflate(160.0D),
                        Entity::isAlive
                ).isEmpty();
            }

            if (!bossAlive) {
                this.releaseAndDiscard(serverLevel);
            }
        }
    }

    private void tickSummonSounds(ServerLevel level, int tick) {
        double cx = this.getX();
        double cy = this.getCenterWaterY() + 2.0;
        double cz = this.getZ();

        if (tick == 1) {
            level.playSound(null, cx, cy, cz, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 3.5F, 0.55F);
        } else if (tick % 20 == 0) {
            float pitch = 0.65F + ((float) tick / RITUAL_DURATION_TICKS) * 0.6F;
            level.playSound(null, cx, cy, cz, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 4.0F, pitch);
        }
    }

    private void spawnBossAboveSinkhole(ServerLevel level) {
        double cx = this.getX();
        double cz = this.getZ();
        double spawnY = this.getCenterWaterY() + 14.0D;

        InnocentAbyssEntity boss = ModEntities.INNOCENT_ABYSS.get().create(level);
        if (boss != null) {
            boss.moveTo(cx, spawnY, cz, level.random.nextFloat() * 360.0F, 0.0F);
            boss.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(cx, spawnY, cz)),
                    MobSpawnType.EVENT, null);
            level.addFreshEntity(boss);
            this.bossUuid = boss.getUUID();
        }

        level.playSound(null, cx, spawnY, cz, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 4.5F, 0.75F);
        this.entityData.set(BOSS_SPAWNED, true);
    }

    /**
     * ブロック設置なしの超軽量座標ガード＆弾き返し処理
     * 侵入半径内に入ったプレイヤーを外周へ直接押し戻しつつ弾き飛ばす
     */
    private void tickRepulsionField(ServerLevel level) {
        double cx = this.getX();
        double cz = this.getZ();
        int waterY = this.getCenterWaterY();
        double minY = waterY - 24.0D;
        double maxY = waterY + 56.0D;
        double repelRadius = this.getSinkholeRadius() + 2.5D;
        double repelRadiusSq = repelRadius * repelRadius;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            double py = player.getY();
            if (py < minY || py > maxY) {
                continue;
            }

            double dx = player.getX() - cx;
            double dz = player.getZ() - cz;
            double distSq = dx * dx + dz * dz;

            if (distSq < repelRadiusSq) {
                double dist = Math.sqrt(distSq);
                double nx = (dist < 0.05D) ? Math.cos(this.tickCount * 0.5D) : (dx / dist);
                double nz = (dist < 0.05D) ? Math.sin(this.tickCount * 0.5D) : (dz / dist);

                double safeDist = repelRadius + 0.45D;
                double pushX = cx + nx * safeDist;
                double pushZ = cz + nz * safeDist;
                double pushY = Math.max(py, waterY + 1.2D);
                player.setPos(pushX, pushY, pushZ);

                double vy = (py < waterY + 1.5D) ? 0.75D : 0.42D;
                player.setDeltaMovement(nx * 1.35D, vy, nz * 1.35D);
                player.fallDistance = 0.0F;
                player.hurtMarked = true;

                if (player.tickCount % 6 == 0) {
                    level.playSound(null, pushX, pushY, pushZ,
                            SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.BLOCKS, 0.9F, 1.3F);
                }
            }
        }
    }

    private void releaseAndDiscard(ServerLevel level) {
        level.playSound(null, this.getX(), this.getCenterWaterY() + 1.0, this.getZ(),
                SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 3.0F, 0.7F);
        this.discard();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        this.entityData.set(RITUAL_TICK, compound.getInt("RitualTick"));
        this.entityData.set(SINKHOLE_RADIUS, compound.getFloat("SinkholeRadius"));
        if (compound.contains("CenterWaterY")) {
            this.entityData.set(CENTER_WATER_Y, compound.getInt("CenterWaterY"));
        }
        this.entityData.set(BOSS_SPAWNED, compound.getBoolean("BossSpawned"));

        if (compound.hasUUID("BossUuid")) {
            this.bossUuid = compound.getUUID("BossUuid");
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        compound.putInt("RitualTick", this.getRitualTick());
        compound.putFloat("SinkholeRadius", this.getSinkholeRadius());
        compound.putInt("CenterWaterY", this.getCenterWaterY());
        compound.putBoolean("BossSpawned", this.isBossSpawned());

        if (this.bossUuid != null) {
            compound.putUUID("BossUuid", this.bossUuid);
        }
    }
}