package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public class WitheringLightningEntity extends Entity {
    private static final EntityDataAccessor<Vector3f> END_POS =
            SynchedEntityData.defineId(WitheringLightningEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Long> SEED =
            SynchedEntityData.defineId(WitheringLightningEntity.class, EntityDataSerializers.LONG);

    public static final int MAX_LIFE = 10; // 0.5秒間残光を表示

    public WitheringLightningEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noCulling = true;
    }

    public WitheringLightningEntity(Level level, Vec3 start, Vec3 end) {
        this(ModEntities.WITHERING_LIGHTNING.get(), level);
        this.setPos(start);
        this.entityData.set(END_POS, new Vector3f((float) end.x, (float) end.y, (float) end.z));
        this.entityData.set(SEED, level.random.nextLong());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(END_POS, new Vector3f());
        builder.define(SEED, 0L);
    }

    public Vec3 getEndPos() {
        Vector3f v = this.entityData.get(END_POS);
        return new Vec3(v.x, v.y, v.z);
    }

    public long getSeed() {
        return this.entityData.get(SEED);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.tickCount >= MAX_LIFE) {
            this.discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}