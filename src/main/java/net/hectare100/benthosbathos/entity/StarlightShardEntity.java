package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class StarlightShardEntity extends Projectile {

    public StarlightShardEntity(EntityType<? extends StarlightShardEntity> type, Level level) {
        super(type, level);
        this.refreshDimensions();
    }

    public StarlightShardEntity(Level level, @Nullable Entity owner, Vec3 dir, double speed) {
        this(ModEntities.STARLIGHT_SHARD.get(), level);
        this.setOwner(owner);
        this.setDeltaMovement(dir.normalize().scale(speed));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        // 子弾の当たり判定を 3倍（1.35 x 1.35）に拡大
        return EntityDimensions.scalable(1.35F, 1.35F);
    }

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide && this.tickCount > 110) {
            this.discard();
            return;
        }

        if (!this.level().isClientSide && this.tickCount > 150) {
            this.discard();
            return;
        }

        // 広域まで到達しやすいよう空気抵抗を抑えつつ放物線で降り注ぐ
        Vec3 vel = this.getDeltaMovement().scale(0.992D).add(0.0D, -0.032D, 0.0D);
        this.setDeltaMovement(vel);

        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);

        // 大型化した当たり判定での接触チェック
        if (!this.level().isClientSide) {
            List<LivingEntity> overlapping = this.level().getEntitiesOfClass(
                    LivingEntity.class,
                    this.getBoundingBox().inflate(0.35D),
                    this::canHitEntity
            );
            if (!overlapping.isEmpty()) {
                burstShard(this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D));
                return;
            }
        }

        if (this.level().isClientSide) {
            this.level().addParticle(
                    ParticleTypes.END_ROD,
                    this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ(),
                    0.0D, 0.0D, 0.0D
            );
        }
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return target instanceof LivingEntity living
                && living.isAlive()
                && target != this.getOwner()
                && !(target instanceof InnocentAbyssEntity);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        burstShard(result.getLocation());
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        burstShard(result.getLocation());
    }

    private void burstShard(Vec3 pos) {
        if (this.level() instanceof ServerLevel serverLevel) {
            Entity owner = this.getOwner();
            // 着弾時のスプラッシュ判定も大型化（半径 3.4ブロック）
            AABB splashBox = new AABB(pos, pos).inflate(3.4D);
            List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
                    LivingEntity.class, splashBox,
                    e -> e.isAlive() && e != owner && !(e instanceof InnocentAbyssEntity)
            );
            for (LivingEntity target : targets) {
                target.hurt(this.damageSources().indirectMagic(this, owner), 7.5F);
            }

            serverLevel.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.2D, pos.z, 10, 0.45D, 0.45D, 0.45D, 0.12D);
            if (this.random.nextFloat() < 0.35F) {
                serverLevel.playSound(
                        null, pos.x, pos.y, pos.z,
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE,
                        1.1F, 1.4F + this.random.nextFloat() * 0.4F
                );
            }
        }
        this.discard();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }
}