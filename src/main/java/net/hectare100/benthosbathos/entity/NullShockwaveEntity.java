package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModParticles;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

public class NullShockwaveEntity extends Entity {

    private static final EntityDataAccessor<Integer> DATA_MAX_AGE =
            SynchedEntityData.defineId(NullShockwaveEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_MAX_RADIUS =
            SynchedEntityData.defineId(NullShockwaveEntity.class, EntityDataSerializers.FLOAT);

    public NullShockwaveEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public static void spawnAtPlayer(ServerLevel level, Player player, int maxAgeTicks, float maxRadius) {
        double centerX = player.getX();
        double centerY = player.getY() + player.getBbHeight() * 0.5;
        double centerZ = player.getZ();

        NullShockwaveEntity shockwave = new NullShockwaveEntity(ModEntities.NULL_SHOCKWAVE.get(), level);
        shockwave.setPos(centerX, centerY, centerZ);
        shockwave.setMaxAge(maxAgeTicks);
        shockwave.setMaxRadius(maxRadius);
        level.addFreshEntity(shockwave);

        // 使用者の中央から淡い水色の発光パーティクルを全方向へブワッと高速拡散させる
        spawnPaleAquaBurst(level, centerX, centerY, centerZ, 72, 0.72);
    }

    public static void spawnHitBurst(ServerLevel level, double x, double y, double z) {
        spawnPaleAquaBurst(level, x, y, z, 24, 0.42);
    }

    private static void spawnPaleAquaBurst(ServerLevel level, double x, double y, double z, int count, double baseSpeed) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < count; i++) {
            // 球面一様分布＋水平方向をやや強調したベクトル生成
            double u = random.nextDouble() * 2.0 - 1.0;
            double theta = random.nextDouble() * Mth.TWO_PI;
            double sqrtOneMinusU2 = Math.sqrt(Math.max(0.0, 1.0 - u * u));

            double dirX = sqrtOneMinusU2 * Math.cos(theta);
            double dirY = u * 0.75;
            double dirZ = sqrtOneMinusU2 * Math.sin(theta);

            double speed = baseSpeed * (0.55 + random.nextDouble() * 0.75);
            level.sendParticles(
                    ModParticles.PALE_AQUA_GLOW.get(),
                    x, y, z,
                    0,
                    dirX * speed,
                    dirY * speed,
                    dirZ * speed,
                    1.0
            );
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_MAX_AGE, 12);
        builder.define(DATA_MAX_RADIUS, 7.0f);
    }

    public int getMaxAge() {
        return Math.max(1, this.entityData.get(DATA_MAX_AGE));
    }

    public void setMaxAge(int maxAge) {
        this.entityData.set(DATA_MAX_AGE, Math.max(1, maxAge));
    }

    public float getMaxRadius() {
        return this.entityData.get(DATA_MAX_RADIUS);
    }

    public void setMaxRadius(float maxRadius) {
        this.entityData.set(DATA_MAX_RADIUS, maxRadius);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.tickCount >= getMaxAge()) {
            this.discard();
        }
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 128.0 * 128.0;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        if (compound.contains("MaxAge")) {
            setMaxAge(compound.getInt("MaxAge"));
        }
        if (compound.contains("MaxRadius")) {
            setMaxRadius(compound.getFloat("MaxRadius"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        compound.putInt("MaxAge", getMaxAge());
        compound.putFloat("MaxRadius", getMaxRadius());
    }
}