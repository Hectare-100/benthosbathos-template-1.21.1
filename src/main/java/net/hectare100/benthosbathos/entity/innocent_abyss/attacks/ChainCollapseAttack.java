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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ChainCollapseAttack implements BossAttackAction {

    private static final int MAX_PLAYERS = 3;                      // ヘイト上位最大3体まで対象
    private static final int VOLLEY_COUNT = 5;                     // 発射回数（5回）
    private static final int SIMULTANEOUS_TRACKS = 2;              // 同時に2つの軌道を生成
    private static final int VOLLEY_INTERVAL_TICKS = 20;           // 1.0秒（20 tick）おきに発生
    private static final int LAST_VOLLEY_TICK = (VOLLEY_COUNT - 1) * VOLLEY_INTERVAL_TICKS;

    private static final double SPAWN_DISTANCE_FROM_TARGET = 20.0D;// 対象から20マス離れた位置を起点にする（出現範囲を拡大）
    private static final double MAX_LATERAL_BOUND = 10.5D;         // プレイヤー基準軸から過度に離れない最大横幅
    private static final double REFERENCE_HEIGHT_OFFSET = 2.0D;    // 地面探索の基準高さオフセット
    private static final int MAX_GROUND_SEARCH_DEPTH = 14;         // 基準から下方向へブロックを探す最大マス数

    private static final double ADVANCE_SPEED_PER_TICK = 1.25D;    // 1 tickあたり1.25マス前進
    private static final double SAMPLE_SPACING = 0.40D;            // 曲線パスのサンプリング間隔（0.40マス）
    private static final int BLOCK_LINGER_TICKS = 34;              // 持ち上がったブロックの残存時間（約1.7秒）
    private static final int ENTITY_REHIT_COOLDOWN_TICKS = 12;     // 障害物に触れ続けた際の連続ヒット間隔（0.6秒）

    private static final double HIT_HALF_WIDTH = 0.72D;            // 幅1マス分の判定半径
    private static final double HIT_HEIGHT = 1.65D;                // 持ち上がったブロックの壁の高さ判定
    private static final float BASE_DAMAGE = 12.0F;                // 通常時ダメージ（後半戦は1.3倍）

    private final List<CurvedGroundCollapseWave> activeWaves = new ArrayList<>();
    private int volleysFired = 0;

    @Override
    public String getId() {
        return "chain_collapse";
    }

    @Override
    public InnocentAbyssAttackConfig.AttackSpec getSpec() {
        return InnocentAbyssAttackConfig.CHAIN_COLLAPSE;
    }

    @Override
    public String getAnimationName() {
        return "attack_chain_collapse";
    }

    @Override
    public void start(InnocentAbyssEntity boss, LivingEntity target) {
        this.activeWaves.clear();
        this.volleysFired = 0;

        boss.level().playSound(
                null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.HOSTILE,
                3.2F, 1.35F
        );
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

        if (this.volleysFired < VOLLEY_COUNT && tick % VOLLEY_INTERVAL_TICKS == 0) {
            List<LivingEntity> targets = resolveHateTargets(boss, target);
            RandomSource rand = boss.getRandom();
            for (LivingEntity victim : targets) {
                double baseAngle = rand.nextDouble() * Mth.TWO_PI;
                for (int track = 0; track < SIMULTANEOUS_TRACKS; track++) {
                    // 同時に2本の軌道が重なりすぎないよう角度をずらして生成
                    double angleOffset = (track == 0)
                            ? 0.0D
                            : (Mth.PI * (0.55D + rand.nextDouble() * 0.90D));
                    spawnCurvedCollapseWave(serverLevel, boss, victim, baseAngle + angleOffset);
                }
            }
            this.volleysFired++;
        }

        float damage = boss.isGamingMode() ? BASE_DAMAGE * 1.3F : BASE_DAMAGE;
        Iterator<CurvedGroundCollapseWave> it = this.activeWaves.iterator();
        while (it.hasNext()) {
            CurvedGroundCollapseWave wave = it.next();
            boolean finished = wave.tickAdvanceAndLinger(serverLevel, boss, damage);
            if (finished) {
                it.remove();
            }
        }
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

    /**
     * プレイヤーの方向を基準としつつ真上を直撃狙いせず、周辺をランダムに蛇行して行動を阻害する曲線軌道を生成する
     */
    private void spawnCurvedCollapseWave(ServerLevel level, InnocentAbyssEntity boss, LivingEntity target, double startAngle) {
        RandomSource rand = boss.getRandom();
        double centerX = target.getX();
        double centerZ = target.getZ();

        double originX = centerX + Math.cos(startAngle) * SPAWN_DISTANCE_FROM_TARGET;
        double originZ = centerZ + Math.sin(startAngle) * SPAWN_DISTANCE_FROM_TARGET;

        // プレイヤー方向を基準軸にする
        double forwardX = -Math.cos(startAngle);
        double forwardZ = -Math.sin(startAngle);
        double rightX = -forwardZ;
        double rightZ = forwardX;

        // プレイヤーの真上をまっすぐ通らず、周囲を塞ぐようにランダム蛇行する制御点（過度に離れないようMAX_LATERAL_BOUND内に収める）
        double sideSign = rand.nextBoolean() ? 1.0D : -1.0D;
        double midOffset = sideSign * (3.2D + rand.nextDouble() * 4.2D); // プレイヤーの少し横（3.2〜7.4m）を通過して進路を塞ぐ

        double bend1 = Mth.clamp(midOffset + (rand.nextBoolean() ? 1.0D : -1.0D) * (3.0D + rand.nextDouble() * 4.0D),
                -MAX_LATERAL_BOUND, MAX_LATERAL_BOUND);
        double bend2 = Mth.clamp(-midOffset * 0.75D + (rand.nextDouble() * 2.0D - 1.0D) * 4.5D,
                -MAX_LATERAL_BOUND, MAX_LATERAL_BOUND);
        double bend3 = Mth.clamp(sideSign * (2.5D + rand.nextDouble() * 5.5D),
                -MAX_LATERAL_BOUND, MAX_LATERAL_BOUND);
        double endLateral = Mth.clamp((rand.nextDouble() * 2.0D - 1.0D) * 8.5D,
                -MAX_LATERAL_BOUND, MAX_LATERAL_BOUND);

        List<Vec3> controlPoints = List.of(
                new Vec3(originX, 0.0D, originZ),
                new Vec3(
                        centerX - forwardX * 12.0D + rightX * bend1,
                        0.0D,
                        centerZ - forwardZ * 12.0D + rightZ * bend1
                ),
                new Vec3(
                        centerX - forwardX * 4.0D + rightX * midOffset,
                        0.0D,
                        centerZ - forwardZ * 4.0D + rightZ * midOffset
                ),
                new Vec3(
                        centerX + forwardX * 4.5D + rightX * bend2,
                        0.0D,
                        centerZ + forwardZ * 4.5D + rightZ * bend2
                ),
                new Vec3(
                        centerX + forwardX * 12.5D + rightX * bend3,
                        0.0D,
                        centerZ + forwardZ * 12.5D + rightZ * bend3
                ),
                new Vec3(
                        centerX + forwardX * SPAWN_DISTANCE_FROM_TARGET + rightX * endLateral,
                        0.0D,
                        centerZ + forwardZ * SPAWN_DISTANCE_FROM_TARGET + rightZ * endLateral
                )
        );

        List<CurvePoint> curvePoints = buildUniformCatmullRomPath(controlPoints, SAMPLE_SPACING);
        if (curvePoints.isEmpty()) {
            return;
        }

        double referenceTopY = target.getY() + REFERENCE_HEIGHT_OFFSET;
        GroundHit ground = resolveGroundBelow(level, originX, referenceTopY, originZ, target.getY());

        int abyssColor = resolveAbyssParticleColor(boss);
        ColorParticleOption tintOption = ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, abyssColor);

        level.sendParticles(
                ParticleTypes.SPLASH,
                originX, ground.surfaceY + 0.15D, originZ,
                22, 0.30D, 0.25D, 0.30D, 0.16D
        );
        level.sendParticles(
                tintOption,
                originX, ground.surfaceY + 0.15D, originZ,
                8, 0.25D, 0.12D, 0.25D, 0.03D
        );
        level.sendParticles(
                ModParticles.ABYSSAL_SPARK.get(),
                originX, ground.surfaceY + 0.25D, originZ,
                6, 0.20D, 0.20D, 0.20D, 0.06D
        );

        level.playSound(
                null, originX, ground.surfaceY, originZ,
                SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.HOSTILE,
                2.0F, 1.15F + rand.nextFloat() * 0.25F
        );
        level.playSound(
                null, originX, ground.surfaceY, originZ,
                SoundEvents.STONE_BREAK, SoundSource.HOSTILE,
                1.8F, 0.70F + rand.nextFloat() * 0.20F
        );

        this.activeWaves.add(new CurvedGroundCollapseWave(curvePoints, referenceTopY, target.getY()));
    }

    private static List<CurvePoint> buildUniformCatmullRomPath(List<Vec3> controls, double spacing) {
        if (controls.size() < 2) {
            return List.of();
        }

        List<Vec3> rawSamples = new ArrayList<>();
        int segmentCount = controls.size() - 1;
        int stepsPerSegment = 32;

        for (int i = 0; i < segmentCount; i++) {
            Vec3 p0 = controls.get(Math.max(0, i - 1));
            Vec3 p1 = controls.get(i);
            Vec3 p2 = controls.get(i + 1);
            Vec3 p3 = controls.get(Math.min(controls.size() - 1, i + 2));

            int startStep = (i == 0) ? 0 : 1;
            for (int step = startStep; step <= stepsPerSegment; step++) {
                double t = step / (double) stepsPerSegment;
                rawSamples.add(evalCatmullRom(p0, p1, p2, p3, t));
            }
        }

        List<CurvePoint> uniformPoints = new ArrayList<>();
        Vec3 first = rawSamples.get(0);
        Vec3 second = rawSamples.get(Math.min(1, rawSamples.size() - 1));
        Vec3 initDir = horizontalNormalize(second.x - first.x, second.z - first.z);
        uniformPoints.add(new CurvePoint(first.x, first.z, initDir.x, initDir.z, 0.0D));

        double accumulated = 0.0D;
        double nextTargetDist = spacing;

        for (int i = 1; i < rawSamples.size(); i++) {
            Vec3 a = rawSamples.get(i - 1);
            Vec3 b = rawSamples.get(i);
            double segLen = Math.hypot(b.x - a.x, b.z - a.z);
            if (segLen < 1.0E-6D) {
                continue;
            }

            while (accumulated + segLen >= nextTargetDist) {
                double alpha = (nextTargetDist - accumulated) / segLen;
                double px = Mth.lerp(alpha, a.x, b.x);
                double pz = Mth.lerp(alpha, a.z, b.z);
                Vec3 dir = horizontalNormalize(b.x - a.x, b.z - a.z);
                uniformPoints.add(new CurvePoint(px, pz, dir.x, dir.z, nextTargetDist));
                nextTargetDist += spacing;
            }
            accumulated += segLen;
        }

        Vec3 last = rawSamples.get(rawSamples.size() - 1);
        Vec3 prev = rawSamples.get(Math.max(0, rawSamples.size() - 2));
        Vec3 endDir = horizontalNormalize(last.x - prev.x, last.z - prev.z);
        uniformPoints.add(new CurvePoint(last.x, last.z, endDir.x, endDir.z, accumulated));

        return uniformPoints;
    }

    private static Vec3 evalCatmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;

        double x = 0.5D * ((2.0D * p1.x)
                + (-p0.x + p2.x) * t
                + (2.0D * p0.x - 5.0D * p1.x + 4.0D * p2.x - p3.x) * t2
                + (-p0.x + 3.0D * p1.x - 3.0D * p2.x + p3.x) * t3);

        double z = 0.5D * ((2.0D * p1.z)
                + (-p0.z + p2.z) * t
                + (2.0D * p0.z - 5.0D * p1.z + 4.0D * p2.z - p3.z) * t2
                + (-p0.z + 3.0D * p1.z - 3.0D * p2.z + p3.z) * t3);

        return new Vec3(x, 0.0D, z);
    }

    private static Vec3 horizontalNormalize(double dx, double dz) {
        double len = Math.hypot(dx, dz);
        if (len > 1.0E-5D) {
            return new Vec3(dx / len, 0.0D, dz / len);
        }
        return new Vec3(1.0D, 0.0D, 0.0D);
    }

    private record CurvePoint(double x, double z, double dirX, double dirZ, double distanceAlongCurve) {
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
            int rgb = Mth.hsvToRgb(boss.getHueShift(0.0F), 0.90F, 1.0F);
            return 0xFF000000 | (rgb & 0x00FFFFFF);
        }
        return boss.getHpRatio() >= 0.50F ? 0xFFF4F8FF : 0xFFDC0C24;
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
        this.activeWaves.clear();
        boss.setAttackAnimation("");
    }

    @Override
    public boolean isFinished(InnocentAbyssEntity boss, int tick) {
        return tick >= LAST_VOLLEY_TICK && this.volleysFired >= VOLLEY_COUNT && this.activeWaves.isEmpty();
    }

    /**
     * 幅1マスの曲線軌道に沿ってブロックを持ち上げ、一定時間「行動を阻害する隆起壁」として残存する波
     */
    private static final class CurvedGroundCollapseWave {
        private static final class LingeringObstacleCell {
            private final double x;
            private final double groundY;
            private final double z;
            private final double dirX;
            private final double dirZ;
            private int remainingTicks;

            private LingeringObstacleCell(double x, double groundY, double z, double dirX, double dirZ, int remainingTicks) {
                this.x = x;
                this.groundY = groundY;
                this.z = z;
                this.dirX = dirX;
                this.dirZ = dirZ;
                this.remainingTicks = remainingTicks;
            }
        }

        private final List<CurvePoint> path;
        private final double totalLength;
        private final double referenceTopY;
        private final double fallbackY;
        private final Set<Long> spawnedBlockColumns = new HashSet<>();
        private final List<LingeringObstacleCell> lingeringCells = new ArrayList<>();
        private final Map<UUID, Integer> entityHitCooldowns = new HashMap<>();
        private int nextPointIndex = 0;
        private double traveledDistance = 0.0D;

        private CurvedGroundCollapseWave(List<CurvePoint> path, double referenceTopY, double fallbackY) {
            this.path = path;
            this.totalLength = path.get(path.size() - 1).distanceAlongCurve;
            this.referenceTopY = referenceTopY;
            this.fallbackY = fallbackY;
        }

        private boolean tickAdvanceAndLinger(ServerLevel level, InnocentAbyssEntity boss, float damage) {
            // ヒットクールダウンの減算
            if (!this.entityHitCooldowns.isEmpty()) {
                this.entityHitCooldowns.replaceAll((id, cd) -> cd - 1);
                this.entityHitCooldowns.entrySet().removeIf(entry -> entry.getValue() <= 0);
            }

            // 1. 軌道の先端を前進させて新たなブロックを隆起させる
            if (this.nextPointIndex < this.path.size()) {
                this.traveledDistance = Math.min(this.totalLength, this.traveledDistance + ADVANCE_SPEED_PER_TICK);

                int abyssColor = resolveAbyssParticleColor(boss);
                ColorParticleOption tintOption = ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, abyssColor);

                double lastGroundY = this.fallbackY;
                CurvePoint lastPoint = null;

                while (this.nextPointIndex < this.path.size()) {
                    CurvePoint pt = this.path.get(this.nextPointIndex);
                    if (pt.distanceAlongCurve > this.traveledDistance + 1.0E-4D) {
                        break;
                    }
                    this.nextPointIndex++;
                    lastPoint = pt;

                    GroundHit ground = resolveGroundBelow(level, pt.x, this.referenceTopY, pt.z, this.fallbackY);
                    lastGroundY = ground.surfaceY;

                    int lingerDuration = spawnSingleColumnUplift(level, ground, pt);
                    if (lingerDuration > 0) {
                        this.lingeringCells.add(new LingeringObstacleCell(
                                ground.blockPos.getX() + 0.5D,
                                ground.surfaceY,
                                ground.blockPos.getZ() + 0.5D,
                                pt.dirX,
                                pt.dirZ,
                                lingerDuration
                        ));
                    }

                    spawnLineParticles(level, tintOption, pt.x, ground.surfaceY, pt.z);
                }

                if (lastPoint != null && Mth.floor(this.traveledDistance) % 2 == 0) {
                    level.playSound(
                            null, lastPoint.x, lastGroundY, lastPoint.z,
                            SoundEvents.STONE_BREAK, SoundSource.HOSTILE,
                            1.5F, 0.65F + level.getRandom().nextFloat() * 0.25F
                    );
                    level.playSound(
                            null, lastPoint.x, lastGroundY, lastPoint.z,
                            SoundEvents.PLAYER_SPLASH, SoundSource.HOSTILE,
                            1.3F, 1.25F + level.getRandom().nextFloat() * 0.30F
                    );
                }
            }

            // 2. 持ち上がって残存しているブロック壁の行動阻害（接触ダメージ＆弾き飛ばし）判定
            Iterator<LingeringObstacleCell> cellIt = this.lingeringCells.iterator();
            while (cellIt.hasNext()) {
                LingeringObstacleCell cell = cellIt.next();
                applyObstacleHazard(level, boss, cell, damage);
                cell.remainingTicks--;
                if (cell.remainingTicks <= 0) {
                    cellIt.remove();
                }
            }

            return this.nextPointIndex >= this.path.size() && this.lingeringCells.isEmpty();
        }

        private int spawnSingleColumnUplift(ServerLevel level, GroundHit hit, CurvePoint pt) {
            BlockState state = hit.blockState;
            if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE || !state.getFluidState().isEmpty()) {
                return 0;
            }

            long columnKey = BlockPos.asLong(hit.blockPos.getX(), 0, hit.blockPos.getZ());
            if (!this.spawnedBlockColumns.add(columnKey)) {
                return 0;
            }

            RandomSource rand = level.getRandom();
            // 行動阻害の壁として視認しやすい高さ（1.35 〜 1.75 ブロック）＆長い残存時間
            float maxHeight = 1.35F + rand.nextFloat() * 0.40F;
            int duration = BLOCK_LINGER_TICKS + rand.nextInt(8);

            float tiltX = (float) (pt.dirZ * 24.0D) + (rand.nextFloat() - 0.5F) * 18.0F;
            float tiltZ = (float) (-pt.dirX * 24.0D) + (rand.nextFloat() - 0.5F) * 18.0F;
            float scale = 1.02F + rand.nextFloat() * 0.04F;

            double spawnX = hit.blockPos.getX() + 0.5D;
            double spawnZ = hit.blockPos.getZ() + 0.5D;

            AbyssalGroundWaveBlockEntity waveBlock = new AbyssalGroundWaveBlockEntity(
                    level, spawnX, hit.surfaceY, spawnZ,
                    state, duration, maxHeight, tiltX, tiltZ, scale
            );
            level.addFreshEntity(waveBlock);

            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, state),
                    spawnX, hit.surfaceY + 0.45D, spawnZ,
                    8,
                    0.22D, 0.30D, 0.22D, 0.16D
            );

            return duration;
        }

        private void spawnLineParticles(ServerLevel level, ColorParticleOption tintOption,
                                        double x, double groundY, double z) {
            level.sendParticles(
                    ParticleTypes.SPLASH,
                    x, groundY + 0.20D, z,
                    6, 0.18D, 0.28D, 0.18D, 0.24D
            );
            level.sendParticles(
                    tintOption,
                    x, groundY + 0.25D, z,
                    3, 0.16D, 0.22D, 0.16D, 0.03D
            );
        }

        private void applyObstacleHazard(ServerLevel level, InnocentAbyssEntity boss,
                                         LingeringObstacleCell cell, float damage) {
            AABB hazardBox = new AABB(
                    cell.x - HIT_HALF_WIDTH, cell.groundY - 0.35D, cell.z - HIT_HALF_WIDTH,
                    cell.x + HIT_HALF_WIDTH, cell.groundY + HIT_HEIGHT, cell.z + HIT_HALF_WIDTH
            );

            List<LivingEntity> victims = level.getEntitiesOfClass(
                    LivingEntity.class,
                    hazardBox,
                    e -> canDamageEntity(boss, e) && !this.entityHitCooldowns.containsKey(e.getUUID())
            );

            for (LivingEntity victim : victims) {
                this.entityHitCooldowns.put(victim.getUUID(), ENTITY_REHIT_COOLDOWN_TICKS);
                victim.hurt(boss.damageSources().mobAttack(boss), damage);

                // 壁に弾き返されるような進行阻止ノックバック
                double pushOutX = victim.getX() - cell.x;
                double pushOutZ = victim.getZ() - cell.z;
                double len = Math.hypot(pushOutX, pushOutZ);
                double nx = len > 1.0E-4D ? (pushOutX / len) : cell.dirX;
                double nz = len > 1.0E-4D ? (pushOutZ / len) : cell.dirZ;

                victim.push(nx * 0.42D, 0.56D, nz * 0.42D);
                victim.hurtMarked = true;
            }
        }
    }
}