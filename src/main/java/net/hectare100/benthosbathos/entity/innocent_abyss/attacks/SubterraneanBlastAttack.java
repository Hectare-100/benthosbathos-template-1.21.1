package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.AbyssalGroundWaveBlockEntity;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.registry.ModParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class SubterraneanBlastAttack implements BossAttackAction {

    private static final int MAX_PLAYERS = 3;                      // ヘイト上位最大3体まで対象
    private static final int LINE_BLAST_COUNT = 6;                 // 一直線に並ぶ起爆点数（6発）
    private static final double LINE_POINT_SPACING = 8.0D;         // 起爆点同士の一定間隔（8.0マス）
    private static final double LINE_START_OFFSET = -8.0D;         // 対象位置を基準に手前8マスから開始し奥32マスまで展開
    private static final int DEPLOY_INTERVAL_TICKS = 10;           // 0.5秒（10 tick）おきに出現
    private static final int FUSE_TICKS = 20;                      // 配置されてから起爆するまでの猶予（1.0秒）

    private static final double REFERENCE_HEIGHT_OFFSET = 2.5D;    // 地面探索の基準高さオフセット
    private static final int MAX_GROUND_SEARCH_DEPTH = 14;         // 下方向への地面探索マス数

    private static final double BLOCK_WAVE_RADIUS = 15.0D;         // 衝撃の波が同心円状に広がる地面半径（直径30マス）
    private static final double RIPPLE_DELAY_PER_BLOCK = 0.75D;    // 1マス外側へ衝撃波が伝わる時間差（素早く伝播）
    private static final double RIPPLE_FRONT_BAND = 1.85D;         // 衝撃波フロントのノックバック判定幅

    private static final double CORE_DAMAGE_RADIUS = 4.2D;         // 最大ダメージを受ける爆心半径
    private static final double MID_DAMAGE_RADIUS = 7.5D;          // 中距離の爆風ダメージ半径

    // 爆心・爆風・衝撃波余波のダメージ
    private static final float CORE_DAMAGE = 105.0F;
    private static final float GAMING_CORE_DAMAGE = 115.0F;
    private static final float MID_DAMAGE = 74.0F;
    private static final float GAMING_MID_DAMAGE = 82.0F;
    private static final float RIPPLE_WAVE_DAMAGE = 36.0F;
    private static final float GAMING_RIPPLE_WAVE_DAMAGE = 42.0F;

    private final List<ScheduledPlacement> scheduledPlacements = new ArrayList<>();
    private final List<ActiveBlastPoint> activeBlastPoints = new ArrayList<>();
    private final List<ExpandingGroundRipple> activeRipples = new ArrayList<>();
    private int lastScheduledTick = 0;

    @Override
    public String getId() {
        return "subterranean_blast";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.SUBTERRANEAN_BLAST;
    }

    @Override
    public String getAnimationName() {
        return "attack_subterranean_blast";
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.scheduledPlacements.clear();
        this.activeBlastPoints.clear();
        this.activeRipples.clear();
        this.lastScheduledTick = 0;

        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE,
                3.4F, 0.58F
        );

        List<LivingEntity> targets = resolveHateTargets(boss, target);
        for (LivingEntity victim : targets) {
            planStraightLineSequence(boss, victim);
        }
    }

    /**
     * 対象位置を基準にした一直線上に8マス間隔で並べ、0.5秒（10 tick）おきに出現するスケジュールを組む
     * 座標は開始時点で確定するため、途中で対象が死亡しても最後まで発破を完遂する
     */
    private void planStraightLineSequence(InnocentAbyssEntity boss, LivingEntity victim) {
        double dirX = victim.getX() - boss.getX();
        double dirZ = victim.getZ() - boss.getZ();
        double horizLenSqr = dirX * dirX + dirZ * dirZ;

        Vec3 lineDir;
        if (horizLenSqr > 1.0E-4D) {
            double invLen = 1.0D / Math.sqrt(horizLenSqr);
            lineDir = new Vec3(dirX * invLen, 0.0D, dirZ * invLen);
        } else {
            Vec3 look = victim.getLookAngle();
            double lookLen = Math.hypot(look.x, look.z);
            lineDir = lookLen > 1.0E-4D
                    ? new Vec3(look.x / lookLen, 0.0D, look.z / lookLen)
                    : new Vec3(1.0D, 0.0D, 0.0D);
        }

        double anchorX = victim.getX();
        double anchorY = victim.getY();
        double anchorZ = victim.getZ();

        for (int i = 0; i < LINE_BLAST_COUNT; i++) {
            double distAlongLine = LINE_START_OFFSET + i * LINE_POINT_SPACING;
            double worldX = anchorX + lineDir.x * distAlongLine;
            double worldZ = anchorZ + lineDir.z * distAlongLine;
            int deployTick = i * DEPLOY_INTERVAL_TICKS;

            this.scheduledPlacements.add(new ScheduledPlacement(deployTick, worldX, anchorY, worldZ));
            if (deployTick > this.lastScheduledTick) {
                this.lastScheduledTick = deployTick;
            }
        }
    }

    @Override
    public void tick(InnocentAbyssEntity boss, @Nullable LivingEntity target, int tick) {
        if (target != null && target.isAlive()) {
            boss.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.70D));

        if (!(boss.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        // 1. 0.5秒おきに一直線上の次の起爆点を配置（対象死亡後も継続）
        Iterator<ScheduledPlacement> scheduleIt = this.scheduledPlacements.iterator();
        while (scheduleIt.hasNext()) {
            ScheduledPlacement plan = scheduleIt.next();
            if (tick >= plan.deployTick) {
                deployBlastPoint(serverLevel, plan);
                scheduleIt.remove();
            }
        }

        // 2. 配置済みの起爆点のカウントダウンと起爆処理
        Iterator<ActiveBlastPoint> activeIt = this.activeBlastPoints.iterator();
        while (activeIt.hasNext()) {
            ActiveBlastPoint point = activeIt.next();
            ExpandingGroundRipple spawnedRipple = point.tickAndDetonate(serverLevel, boss);
            if (spawnedRipple != null) {
                this.activeRipples.add(spawnedRipple);
                activeIt.remove();
            }
        }

        // 3. 爆発後の広範囲衝撃波（キレのある地面隆起＋可視衝撃波リング＋ノックバック判定）を更新
        Iterator<ExpandingGroundRipple> rippleIt = this.activeRipples.iterator();
        while (rippleIt.hasNext()) {
            ExpandingGroundRipple ripple = rippleIt.next();
            if (ripple.tickWave(serverLevel, boss)) {
                rippleIt.remove();
            }
        }
    }

    private void deployBlastPoint(ServerLevel level, ScheduledPlacement plan) {
        double referenceTopY = plan.anchorY + REFERENCE_HEIGHT_OFFSET;
        GroundHit ground = resolveGroundBelow(level, plan.x, referenceTopY, plan.z, plan.anchorY);
        RandomSource rand = level.getRandom();

        int[][] crossOffsets = { {0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1} };
        for (int i = 0; i < crossOffsets.length; i++) {
            double bx = ground.blockPos.getX() + crossOffsets[i][0] + 0.5D;
            double bz = ground.blockPos.getZ() + crossOffsets[i][1] + 0.5D;
            GroundHit bHit = resolveGroundBelow(level, bx, referenceTopY, bz, ground.surfaceY);
            if (!bHit.blockState.isAir() && bHit.blockState.getRenderShape() != RenderShape.INVISIBLE && bHit.blockState.getFluidState().isEmpty()) {
                float lift = (i == 0) ? 0.45F : 0.24F;
                AbyssalGroundWaveBlockEntity telegraphBlock = new AbyssalGroundWaveBlockEntity(
                        level, bx, bHit.surfaceY, bz,
                        bHit.blockState, FUSE_TICKS, lift,
                        (rand.nextFloat() - 0.5F) * 18.0F,
                        (rand.nextFloat() - 0.5F) * 18.0F,
                        1.04F
                );
                level.addFreshEntity(telegraphBlock);
            }
        }

        spawnRingSplash(level, rand, plan.x, ground.surfaceY, plan.z, MID_DAMAGE_RADIUS, 26);
        spawnRingSplash(level, rand, plan.x, ground.surfaceY, plan.z, CORE_DAMAGE_RADIUS * 0.65D, 14);
        level.sendParticles(
                ModParticles.ABYSSAL_SPARK.get(),
                plan.x, ground.surfaceY + 0.25D, plan.z,
                6, 0.35D, 0.25D, 0.35D, 0.08D
        );

        level.playSound(
                null, plan.x, ground.surfaceY, plan.z,
                SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE,
                2.0F, 1.25F + rand.nextFloat() * 0.20F
        );

        this.activeBlastPoints.add(new ActiveBlastPoint(plan.x, ground.surfaceY, plan.z, referenceTopY, FUSE_TICKS));
    }

    private List<LivingEntity> resolveHateTargets(InnocentAbyssEntity boss, @Nullable LivingEntity fallbackTarget) {
        List<LivingEntity> selected = new ArrayList<>(MAX_PLAYERS);

        List<Player> rankedPlayers = boss.getHateManager().getPlayersSortedByThreat();
        for (Player player : rankedPlayers) {
            if (player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative()) {
                selected.add(player);
                if (selected.size() >= MAX_PLAYERS) {
                    return selected;
                }
            }
        }

        if (selected.isEmpty()) {
            for (LivingEntity entity : boss.getHateManager().getTargetsSortedByThreat()) {
                if (entity.isAlive() && !entity.isRemoved()) {
                    selected.add(entity);
                    if (selected.size() >= MAX_PLAYERS) {
                        return selected;
                    }
                }
            }
        }

        if (selected.isEmpty() && fallbackTarget != null && fallbackTarget.isAlive()) {
            selected.add(fallbackTarget);
        }

        return selected;
    }

    private record ScheduledPlacement(int deployTick, double x, double anchorY, double z) {
    }

    private record GroundHit(double surfaceY, BlockPos blockPos, BlockState blockState) {
    }

    private static GroundHit resolveGroundBelow(ServerLevel level, double x, double referenceTopY, double z, double fallbackY) {
        int blockX = Mth.floor(x);
        int blockZ = Mth.floor(z);
        int startBlockY = Mth.floor(referenceTopY);

        for (int dy = 0; dy <= MAX_GROUND_SEARCH_DEPTH; dy++) {
            BlockPos pos = new BlockPos(blockX, startBlockY - dy, blockZ);
            BlockState state = level.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (!shape.isEmpty()) {
                double topY = pos.getY() + shape.max(Direction.Axis.Y);
                if (topY <= referenceTopY + 0.35D) {
                    return new GroundHit(topY, pos, state);
                }
            }

            FluidState fluid = level.getFluidState(pos);
            if (!fluid.isEmpty() && level.getFluidState(pos.above()).isEmpty()) {
                double fluidTopY = pos.getY() + fluid.getHeight(level, pos);
                if (fluidTopY <= referenceTopY + 0.35D) {
                    return new GroundHit(fluidTopY, pos, state);
                }
            }
        }

        BlockPos fallbackPos = new BlockPos(blockX, Mth.floor(fallbackY - 0.5D), blockZ);
        return new GroundHit(fallbackY, fallbackPos, level.getBlockState(fallbackPos));
    }

    private static int resolveAbyssParticleColor(InnocentAbyssEntity boss) {
        if (boss.isGamingMode()) {
            int rgb = Mth.hsvToRgb(boss.getHueShift(0.0F), 0.92F, 1.0F);
            return 0xFF000000 | (rgb & 0x00FFFFFF);
        }
        return boss.getHpRatio() >= 0.50F ? 0xFFF4F8FF : 0xFFDC0C24;
    }

    private static void spawnRingSplash(ServerLevel level, RandomSource rand,
                                        double x, double groundY, double z, double radius, int count) {
        for (int i = 0; i < count; i++) {
            double angle = (Mth.TWO_PI * i) / count + rand.nextDouble() * 0.25D;
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            level.sendParticles(
                    ParticleTypes.SPLASH,
                    px, groundY + 0.12D, pz,
                    0,
                    Math.cos(angle) * 0.16D,
                    0.24D,
                    Math.sin(angle) * 0.16D,
                    1.0D
            );
        }
    }

    private static boolean canDamageEntity(InnocentAbyssEntity boss, LivingEntity entity) {
        if (!entity.isAlive() || entity.isRemoved() || entity == boss) {
            return false;
        }
        if (entity instanceof InnocentAbyssEntity || boss.isAlliedTo(entity)) {
            return false;
        }
        if (entity instanceof Player player) {
            return !player.isSpectator() && !player.isCreative();
        }
        return entity == boss.getTarget() || boss.getHateManager().isValidCombatTarget(entity);
    }

    @Override
    public void stop(InnocentAbyssEntity boss) {
        this.scheduledPlacements.clear();
        this.activeBlastPoints.clear();
        this.activeRipples.clear();
        boss.setAttackAnimation("");
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick > this.lastScheduledTick
                && this.scheduledPlacements.isEmpty()
                && this.activeBlastPoints.isEmpty()
                && this.activeRipples.isEmpty();
    }

    private static final class ActiveBlastPoint {
        private final double x;
        private final double groundY;
        private final double z;
        private final double referenceTopY;
        private int fuseRemaining;

        private ActiveBlastPoint(double x, double groundY, double z, double referenceTopY, int fuseTicks) {
            this.x = x;
            this.groundY = groundY;
            this.z = z;
            this.referenceTopY = referenceTopY;
            this.fuseRemaining = fuseTicks;
        }

        @Nullable
        private ExpandingGroundRipple tickAndDetonate(ServerLevel level, InnocentAbyssEntity boss) {
            this.fuseRemaining--;
            RandomSource rand = level.getRandom();

            if (this.fuseRemaining > 0) {
                float progress = 1.0F - (this.fuseRemaining / (float) FUSE_TICKS);
                double outerRing = Mth.lerp(progress, MID_DAMAGE_RADIUS, 1.2D);
                if (this.fuseRemaining % 2 == 0) {
                    spawnRingSplash(level, rand, this.x, this.groundY, this.z, outerRing, 20);
                }
                if (this.fuseRemaining % 4 == 0) {
                    level.sendParticles(
                            ModParticles.ABYSSAL_SPARK.get(),
                            this.x, this.groundY + 0.3D, this.z,
                            4, outerRing * 0.45D, 0.25D, outerRing * 0.45D, 0.12D
                    );
                }
                if (this.fuseRemaining == 8) {
                    level.playSound(
                            null, this.x, this.groundY, this.z,
                            SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.HOSTILE,
                            2.2F, 1.90F
                    );
                }
                return null;
            }

            Set<UUID> initialHitIds = detonate(level, boss);
            return ExpandingGroundRipple.create(level, this.x, this.groundY, this.z, this.referenceTopY, initialHitIds);
        }

        private Set<UUID> detonate(ServerLevel level, InnocentAbyssEntity boss) {
            RandomSource rand = level.getRandom();

            // 1. 縦に噴き上がる多段爆発ドーム
            double[] verticalHeights = { 0.6D, 1.8D, 3.1D, 4.4D, 5.6D };
            for (int i = 0; i < verticalHeights.length; i++) {
                double jitterX = (rand.nextDouble() - 0.5D) * (0.35D + i * 0.12D);
                double jitterZ = (rand.nextDouble() - 0.5D) * (0.35D + i * 0.12D);
                level.sendParticles(
                        ParticleTypes.EXPLOSION_EMITTER,
                        this.x + jitterX,
                        this.groundY + verticalHeights[i],
                        this.z + jitterZ,
                        1, 0.0D, 0.0D, 0.0D, 0.0D
                );
            }

            // 2. 真上へ鋭く噴き上がる高圧水柱・水しぶき
            for (int i = 0; i < 84; i++) {
                double angle = rand.nextDouble() * Mth.TWO_PI;
                double coneSpread = 0.06D + rand.nextDouble() * 0.34D;
                double upwardSpeed = 0.55D + rand.nextDouble() * 1.15D;
                double startRadius = rand.nextDouble() * 0.95D;
                double startY = this.groundY + 0.15D + rand.nextDouble() * 0.85D;

                level.sendParticles(
                        ParticleTypes.SPLASH,
                        this.x + Math.cos(angle) * startRadius,
                        startY,
                        this.z + Math.sin(angle) * startRadius,
                        0,
                        Math.cos(angle) * coneSpread,
                        upwardSpeed,
                        Math.sin(angle) * coneSpread,
                        1.0D
                );
            }

            // 3. 上空へ噴き上げる爆煙柱
            for (int i = 0; i < 34; i++) {
                double angle = rand.nextDouble() * Mth.TWO_PI;
                double lateralDrift = 0.04D + rand.nextDouble() * 0.24D;
                double upwardSmoke = 0.35D + rand.nextDouble() * 0.75D;
                level.sendParticles(
                        ParticleTypes.CLOUD,
                        this.x + Math.cos(angle) * 0.55D,
                        this.groundY + 0.30D + rand.nextDouble() * 0.70D,
                        this.z + Math.sin(angle) * 0.55D,
                        0,
                        Math.cos(angle) * lateralDrift,
                        upwardSmoke,
                        Math.sin(angle) * lateralDrift,
                        1.0D
                );
            }

            // 4. 深淵スパーク＆属性カラー飛沫
            int abyssColor = resolveAbyssParticleColor(boss);
            ColorParticleOption tintOption = ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, abyssColor);
            level.sendParticles(
                    tintOption,
                    this.x, this.groundY + 2.4D, this.z,
                    30, 0.85D, 2.2D, 0.85D, 0.14D
            );
            for (int i = 0; i < 28; i++) {
                double angle = rand.nextDouble() * Mth.TWO_PI;
                double lateralSpeed = 0.08D + rand.nextDouble() * 0.32D;
                double upwardSpeed = 0.48D + rand.nextDouble() * 0.85D;
                level.sendParticles(
                        ModParticles.ABYSSAL_SPARK.get(),
                        this.x + Math.cos(angle) * 0.4D,
                        this.groundY + 0.35D,
                        this.z + Math.sin(angle) * 0.4D,
                        0,
                        Math.cos(angle) * lateralSpeed,
                        upwardSpeed,
                        Math.sin(angle) * lateralSpeed,
                        1.0D
                );
            }

            // 5. 大爆発サウンド
            level.playSound(
                    null, this.x, this.groundY, this.z,
                    SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                    4.0F, 0.65F + rand.nextFloat() * 0.15F
            );
            level.playSound(
                    null, this.x, this.groundY, this.z,
                    SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE,
                    2.6F, 0.55F + rand.nextFloat() * 0.15F
            );

            // 6. 爆心〜中距離の直撃ダメージ＆大ノックバック判定
            AABB blastBox = new AABB(
                    this.x - MID_DAMAGE_RADIUS, this.groundY - 1.5D, this.z - MID_DAMAGE_RADIUS,
                    this.x + MID_DAMAGE_RADIUS, this.groundY + 5.5D, this.z + MID_DAMAGE_RADIUS
            );

            List<LivingEntity> victims = level.getEntitiesOfClass(
                    LivingEntity.class,
                    blastBox,
                    e -> canDamageEntity(boss, e)
            );

            Set<UUID> hitEntities = new HashSet<>();
            boolean isGaming = boss.isGamingMode();
            float coreDmg = isGaming ? GAMING_CORE_DAMAGE : CORE_DAMAGE;
            float midDmg = isGaming ? GAMING_MID_DAMAGE : MID_DAMAGE;

            for (LivingEntity victim : victims) {
                double dx = victim.getX() - this.x;
                double dz = victim.getZ() - this.z;
                double horizDist = Math.hypot(dx, dz);
                if (horizDist > MID_DAMAGE_RADIUS) {
                    continue;
                }

                hitEntities.add(victim.getUUID());
                float finalDamage = horizDist <= CORE_DAMAGE_RADIUS ? coreDmg : midDmg;
                double knockStrength = horizDist <= CORE_DAMAGE_RADIUS ? 2.05D : 1.55D;
                double upwardKnock = horizDist <= CORE_DAMAGE_RADIUS ? 1.38D : 1.08D;

                victim.hurt(boss.damageSources().mobAttack(boss), finalDamage);

                double knockX = horizDist > 1.0E-4D ? (dx / horizDist) : (rand.nextDouble() - 0.5D);
                double knockZ = horizDist > 1.0E-4D ? (dz / horizDist) : (rand.nextDouble() - 0.5D);
                victim.push(knockX * knockStrength, upwardKnock, knockZ * knockStrength);
                victim.hurtMarked = true;
            }

            return hitEntities;
        }
    }

    /**
     * 爆発の衝撃波が半径15.0m（直径30m）の大きな円を描いて素早く伝播し、
     * メリハリのある短い周期で地面を跳ね上げつつ衝撃波リングで吹き飛ばすコントローラ
     */
    private static final class ExpandingGroundRipple {
        private record RippleCell(
                int delayTick,
                double x,
                double groundY,
                double z,
                BlockState state,
                float distRatio,
                double dirX,
                double dirZ
        ) {
        }

        private final double centerX;
        private final double centerY;
        private final double centerZ;
        private final List<RippleCell> cells;
        private final int maxDelayTick;
        private final Set<UUID> affectedEntityIds;
        private int elapsedTicks = 0;

        private ExpandingGroundRipple(double centerX, double centerY, double centerZ,
                                      List<RippleCell> cells, int maxDelayTick, Set<UUID> initialHitIds) {
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.cells = cells;
            this.maxDelayTick = maxDelayTick;
            this.affectedEntityIds = initialHitIds;
        }

        private static ExpandingGroundRipple create(ServerLevel level, double centerX, double fallbackY,
                                                    double centerZ, double referenceTopY, Set<UUID> initialHitIds) {
            int radiusCeil = Mth.ceil(BLOCK_WAVE_RADIUS);
            int centerBlockX = Mth.floor(centerX);
            int centerBlockZ = Mth.floor(centerZ);

            List<RippleCell> cells = new ArrayList<>();
            int maxDelay = 0;

            for (int dx = -radiusCeil; dx <= radiusCeil; dx++) {
                for (int dz = -radiusCeil; dz <= radiusCeil; dz++) {
                    double sampleX = centerBlockX + dx + 0.5D;
                    double sampleZ = centerBlockZ + dz + 0.5D;
                    double dist = Math.hypot(sampleX - centerX, sampleZ - centerZ);
                    if (dist > BLOCK_WAVE_RADIUS) {
                        continue;
                    }

                    GroundHit hit = resolveGroundBelow(level, sampleX, referenceTopY, sampleZ, fallbackY);
                    BlockState state = hit.blockState;
                    if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE || !state.getFluidState().isEmpty()) {
                        continue;
                    }

                    int delay = Math.max(0, (int) Math.round(dist * RIPPLE_DELAY_PER_BLOCK));
                    if (delay > maxDelay) {
                        maxDelay = delay;
                    }

                    float distRatio = (float) Mth.clamp(dist / BLOCK_WAVE_RADIUS, 0.0D, 1.0D);
                    double dirX = dist > 1.0E-4D ? (sampleX - centerX) / dist : 0.0D;
                    double dirZ = dist > 1.0E-4D ? (sampleZ - centerZ) / dist : 0.0D;

                    cells.add(new RippleCell(delay, sampleX, hit.surfaceY, sampleZ, state, distRatio, dirX, dirZ));
                }
            }

            return new ExpandingGroundRipple(centerX, fallbackY, centerZ, cells, maxDelay, initialHitIds);
        }

        private boolean tickWave(ServerLevel level, InnocentAbyssEntity boss) {
            RandomSource rand = level.getRandom();
            int currentTick = this.elapsedTicks;
            boolean spawnedAny = false;

            // 1. 地面ブロックの波打ちアニメーション生成（8〜11 tick の短い滞空時間で素早く跳ねて落ちる）
            for (RippleCell cell : this.cells) {
                if (cell.delayTick != currentTick) {
                    continue;
                }
                spawnedAny = true;

                float smoothFalloff = 1.0F - (cell.distRatio * cell.distRatio * 0.72F);
                float maxHeight = (2.60F * smoothFalloff) + rand.nextFloat() * 0.22F;
                int duration = Math.round(Mth.lerp(cell.distRatio, 11.0F, 8.0F)) + rand.nextInt(2);

                float waveTiltStrength = Mth.lerp(cell.distRatio, 52.0F, 24.0F);
                float tiltX = (float) (cell.dirZ * waveTiltStrength) + (rand.nextFloat() - 0.5F) * 14.0F;
                float tiltZ = (float) (-cell.dirX * waveTiltStrength) + (rand.nextFloat() - 0.5F) * 14.0F;
                float scale = 1.03F + rand.nextFloat() * 0.05F;

                AbyssalGroundWaveBlockEntity waveBlock = new AbyssalGroundWaveBlockEntity(
                        level, cell.x, cell.groundY, cell.z,
                        cell.state, duration, maxHeight, tiltX, tiltZ, scale
                );
                level.addFreshEntity(waveBlock);

                if (cell.distRatio <= 0.50F || rand.nextFloat() < 0.25F) {
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, cell.state),
                            cell.x, cell.groundY + 0.35D, cell.z,
                            cell.distRatio <= 0.28F ? 4 : 2,
                            0.35D, 0.30D, 0.35D, 0.22D
                    );
                }
            }

            // 2. 衝撃波フロントリングの視覚演出＆ノックバック判定
            double currentWaveRadius = currentTick / RIPPLE_DELAY_PER_BLOCK;
            if (currentWaveRadius > 0.5D && currentWaveRadius <= BLOCK_WAVE_RADIUS + RIPPLE_FRONT_BAND) {
                spawnShockwaveRingVisuals(level, rand, currentWaveRadius);
                applyShockwaveFrontKnockback(level, boss, currentWaveRadius);
            }

            // 3. 衝撃波が外周へ走る地鳴りサウンド
            if (spawnedAny && currentTick > 0 && currentTick % 3 == 0) {
                float progress = Mth.clamp(currentTick / (float) Math.max(1, this.maxDelayTick), 0.0F, 1.0F);
                level.playSound(
                        null, this.centerX, this.centerY, this.centerZ,
                        SoundEvents.STONE_BREAK, SoundSource.HOSTILE,
                        2.1F * (1.0F - progress * 0.40F),
                        0.72F - progress * 0.22F
                );
            }

            this.elapsedTicks++;
            return this.elapsedTicks > this.maxDelayTick;
        }

        private void spawnShockwaveRingVisuals(ServerLevel level, RandomSource rand, double radius) {
            int points = Math.max(16, (int) Math.round(radius * 4.5D));
            for (int i = 0; i < points; i++) {
                double angle = (Mth.TWO_PI * i) / points + rand.nextDouble() * 0.12D;
                double cos = Math.cos(angle);
                double sin = Math.sin(angle);
                double px = this.centerX + cos * radius;
                double pz = this.centerZ + sin * radius;

                if (i % 2 == 0) {
                    level.sendParticles(
                            ParticleTypes.CLOUD,
                            px, this.centerY + 0.25D, pz,
                            0,
                            cos * 0.35D, 0.08D, sin * 0.35D,
                            1.0D
                    );
                }
                level.sendParticles(
                        ParticleTypes.SPLASH,
                        px, this.centerY + 0.20D, pz,
                        0,
                        cos * 0.32D, 0.26D + rand.nextDouble() * 0.16D, sin * 0.32D,
                        1.0D
                );
                if (i % 4 == 0) {
                    level.sendParticles(
                            ModParticles.ABYSSAL_SPARK.get(),
                            px, this.centerY + 0.35D, pz,
                            0,
                            cos * 0.28D, 0.18D, sin * 0.28D,
                            1.0D
                    );
                }
            }
        }

        private void applyShockwaveFrontKnockback(ServerLevel level, InnocentAbyssEntity boss, double frontRadius) {
            double minR = Math.max(0.0D, frontRadius - RIPPLE_FRONT_BAND);
            double maxR = Math.min(BLOCK_WAVE_RADIUS + 0.85D, frontRadius + RIPPLE_FRONT_BAND);

            AABB ringBox = new AABB(
                    this.centerX - maxR, this.centerY - 2.0D, this.centerZ - maxR,
                    this.centerX + maxR, this.centerY + 4.0D, this.centerZ + maxR
            );

            List<LivingEntity> candidates = level.getEntitiesOfClass(
                    LivingEntity.class,
                    ringBox,
                    e -> canDamageEntity(boss, e) && !this.affectedEntityIds.contains(e.getUUID())
            );

            float waveDmg = boss.isGamingMode() ? GAMING_RIPPLE_WAVE_DAMAGE : RIPPLE_WAVE_DAMAGE;
            RandomSource rand = level.getRandom();

            for (LivingEntity victim : candidates) {
                double dx = victim.getX() - this.centerX;
                double dz = victim.getZ() - this.centerZ;
                double horizDist = Math.hypot(dx, dz);
                if (horizDist < minR || horizDist > maxR) {
                    continue;
                }

                this.affectedEntityIds.add(victim.getUUID());

                double distRatio = Mth.clamp(horizDist / BLOCK_WAVE_RADIUS, 0.0D, 1.0D);
                float scaledDamage = (float) Mth.lerp(distRatio, waveDmg * 1.25D, waveDmg * 0.70D);
                victim.hurt(boss.damageSources().mobAttack(boss), scaledDamage);

                // 衝撃波の進行方向（外側）＋上方へ弾き飛ばすノックバック
                double dirX = horizDist > 1.0E-4D ? (dx / horizDist) : (rand.nextDouble() - 0.5D);
                double dirZ = horizDist > 1.0E-4D ? (dz / horizDist) : (rand.nextDouble() - 0.5D);
                double horizontalKnock = Mth.lerp(distRatio, 1.65D, 1.05D);
                double verticalKnock = Mth.lerp(distRatio, 1.02D, 0.68D);

                victim.push(dirX * horizontalKnock, verticalKnock, dirZ * horizontalKnock);
                victim.hurtMarked = true;
            }
        }
    }
}