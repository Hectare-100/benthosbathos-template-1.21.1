package net.hectare100.benthosbathos.entity;

import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.hectare100.benthosbathos.client.vfx.GateRitualVfx;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class GateRitualEntity extends Entity {
    public static final int GATHER_TICKS    = 45;  // 第1段階：火の粉収束＋コアからの放射閃光（2.25秒）
    public static final int BEAM_TICKS      = 50;  // 第2段階：半透明ビーコンビーム上昇＆拡散（2.5秒）
    public static final int SHOCKWAVE_TICKS = 14;  // 第3段階：空間を歪める衝撃波の拡散（0.7秒）
    public static final int FISSURE_TICKS   = 40;  // 第4段階：亀裂拡散＋高さ2マスの光の壁立ち昇り（2.0秒）
    public static final int CLEAR_TICKS     = 35;  // 第5段階：光の壁が晴れて生成された地面が見える（1.75秒）
    public static final int DURATION_TICKS  = GATHER_TICKS + BEAM_TICKS + SHOCKWAVE_TICKS + FISSURE_TICKS + CLEAR_TICKS;

    // ポータル本体：円をベースに縁を雑にランダム化した寸法設定
    public static final double PORTAL_BASE_RADIUS     = 5.5;
    public static final double PORTAL_EDGE_ROUGHNESS  = 1.25;
    public static final double PORTAL_MAX_RADIUS      = PORTAL_BASE_RADIUS + PORTAL_EDGE_ROUGHNESS + 0.8;
    // ポータル全周の最小黒曜石カバー厚
    public static final double PORTAL_RIM_THICKNESS   = 1.6;

    // 黒曜石のひび割れ（不均一な12芒星スパイク）：より遠くまで伸びる半径レンジ
    public static final double SPIKE_MIN_OUTER_RADIUS = 18.0;
    public static final double SPIKE_MAX_OUTER_RADIUS = 38.0;
    public static final double MAX_RIFT_RADIUS        = SPIKE_MAX_OUTER_RADIUS;

    private static final EntityDataAccessor<ItemStack> DATA_ITEM =
            SynchedEntityData.defineId(GateRitualEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Integer> DATA_AGE =
            SynchedEntityData.defineId(GateRitualEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<BlockPos> DATA_CENTER =
            SynchedEntityData.defineId(GateRitualEntity.class, EntityDataSerializers.BLOCK_POS);

    private RiftPlan cachedPlan = null;

    public GateRitualEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_ITEM, new ItemStack(ModItems.ABYSSAL_RIM_CORE.get()));
        builder.define(DATA_AGE, 0);
        builder.define(DATA_CENTER, BlockPos.ZERO);
    }

    public void setDisplayItem(ItemStack stack) {
        this.entityData.set(DATA_ITEM, stack);
    }

    public ItemStack getDisplayItem() {
        return this.entityData.get(DATA_ITEM);
    }

    public int getRitualAge() {
        return this.entityData.get(DATA_AGE);
    }

    public void setCenterPos(BlockPos pos) {
        this.entityData.set(DATA_CENTER, pos.immutable());
    }

    public BlockPos getCenterPos() {
        return this.entityData.get(DATA_CENTER);
    }

    @Override
    public void tick() {
        super.tick();
        int age = getRitualAge() + 1;
        if (!this.level().isClientSide) {
            this.entityData.set(DATA_AGE, age);
        }

        BlockPos centerPos = getCenterPos();
        BlockPos origin = !centerPos.equals(BlockPos.ZERO) ? centerPos : this.blockPosition();

        int beamStart = GATHER_TICKS;
        int shockwaveStart = beamStart + BEAM_TICKS;
        int fissureStart = shockwaveStart + SHOCKWAVE_TICKS;
        int clearStart = fissureStart + FISSURE_TICKS;

        // フェーズごとのコア高度制御
        double targetY;
        if (age <= beamStart) {
            float rise = (float) age / GATHER_TICKS;
            double easeOut = 1.0 - Math.pow(1.0 - rise, 2.5);
            targetY = origin.getY() + 1.1 + easeOut * 2.3;
        } else if (age <= shockwaveStart) {
            float beamRatio = (float) (age - beamStart) / BEAM_TICKS;
            targetY = origin.getY() + 3.4 + beamRatio * 0.8;
        } else {
            float dropRatio = Math.min(1.0F, (float) (age - shockwaveStart) / 10.0F);
            targetY = origin.getY() + 4.2 * (1.0 - dropRatio);
        }

        if (!centerPos.equals(BlockPos.ZERO)) {
            this.setPos(this.getX(), targetY, this.getZ());
        }

        // クライアント側演出
        if (this.level().isClientSide) {
            if (age <= beamStart) {
                float progress = (float) age / GATHER_TICKS;
                Vec3 coreCenter = new Vec3(this.getX(), this.getY() + 0.35, this.getZ());
                GateRitualVfx.spawnGatheringVfx(this.level(), coreCenter, progress);

            } else if (age <= fissureStart) {
                int beamAge = age - beamStart;
                float beamProgress = (float) beamAge / BEAM_TICKS;
                if (beamAge == 1) {
                    GateRitualVfx.triggerBeamRiseScreenshake(origin);
                }
                GateRitualVfx.spawnBeamAscendVfx(this.level(), origin, beamProgress);

                if (age > shockwaveStart) {
                    int shockAge = age - shockwaveStart;
                    float shockProgress = (float) shockAge / SHOCKWAVE_TICKS;
                    if (shockAge == 1) {
                        GateRitualVfx.triggerSpatialShockwaveScreenshake(origin);
                    }
                    double waveRadius = (1.0 - Math.pow(1.0 - shockProgress, 2.0)) * MAX_RIFT_RADIUS;
                    GateRitualVfx.spawnSpatialShockwaveVfx(this.level(), origin, waveRadius, shockProgress);
                }

            } else if (age <= clearStart) {
                int fissureAge = age - fissureStart;
                float fissureProgress = (float) fissureAge / FISSURE_TICKS;
                double crackRadius = (1.0 - Math.pow(1.0 - fissureProgress, 2.2)) * MAX_RIFT_RADIUS;
                GateRitualVfx.spawnFissureLightWallVfx(this.level(), origin, crackRadius, fissureProgress);
            }
            return;
        }

        // サーバー側：サウンド再生と光の壁の進行に完全同期した地形生成
        if (this.level() instanceof ServerLevel serverLevel) {
            if (age <= beamStart) {
                if (age % 9 == 0) {
                    float progress = (float) age / GATHER_TICKS;
                    float pitch = 0.6F + progress * 1.2F;
                    serverLevel.playSound(null, this.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, pitch);
                }
            } else if (age <= shockwaveStart) {
                int beamAge = age - beamStart;
                if (beamAge == 1) {
                    serverLevel.playSound(null, origin, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.8F, 0.72F);
                    serverLevel.playSound(null, origin, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.BLOCKS, 1.3F, 0.85F);
                }
            } else if (age <= fissureStart) {
                int shockAge = age - shockwaveStart;
                if (shockAge == 1) {
                    serverLevel.playSound(null, origin, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.BLOCKS, 1.6F, 0.58F);
                    serverLevel.playSound(null, origin, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.BLOCKS, 1.5F, 0.50F);
                }
            } else if (age <= clearStart) {
                int fissureAge = age - fissureStart;
                if (fissureAge == 1) {
                    this.cachedPlan = createRiftPlan(serverLevel, origin);
                    serverLevel.playSound(null, origin, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 1.4F, 0.68F);
                    serverLevel.playSound(null, origin, SoundEvents.WITHER_SPAWN, SoundSource.BLOCKS, 0.70F, 0.52F);
                }
                formBlocksBehindLightWall(serverLevel, origin, fissureAge);
            } else if (age == clearStart + 1) {
                finalizeRemainingBlocks(serverLevel, origin);
            }

            if (age >= DURATION_TICKS) {
                finalizeRemainingBlocks(serverLevel, origin);
                this.discard();
            }
        }
    }

    private void formBlocksBehindLightWall(ServerLevel level, BlockPos origin, int fissureAge) {
        if (this.cachedPlan == null) {
            this.cachedPlan = createRiftPlan(level, origin);
        }

        double prevRatio = Mth.clamp((double) (fissureAge - 1) / FISSURE_TICKS, 0.0, 1.0);
        double currRatio = Mth.clamp((double) fissureAge / FISSURE_TICKS, 0.0, 1.0);
        double prevRadius = (1.0 - Math.pow(1.0 - prevRatio, 2.2)) * MAX_RIFT_RADIUS;
        double currRadius = (1.0 - Math.pow(1.0 - currRatio, 2.2)) * MAX_RIFT_RADIUS;

        for (BlockPos clearPos : cachedPlan.airToClear) {
            double d = horizontalDist(origin, clearPos);
            if (d <= currRadius + 0.3) {
                if (!level.getBlockState(clearPos).isAir() && level.getBlockState(clearPos).getDestroySpeed(level, clearPos) >= 0) {
                    level.removeBlock(clearPos, false);
                }
            }
        }

        boolean placedAny = false;
        for (Map.Entry<BlockPos, BlockState> entry : cachedPlan.blocksToPlace.entrySet()) {
            BlockPos pos = entry.getKey();
            double d = horizontalDist(origin, pos);
            if (d > prevRadius - 0.6 && d <= currRadius + 0.4) {
                BlockState state = entry.getValue();
                if (!level.getBlockState(pos).equals(state)) {
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                    if (level.getBlockEntity(pos) instanceof StarfallPortalBlockEntity portalBE) {
                        portalBE.setPortalCenter(origin);
                    }
                    placedAny = true;

                    if (pos.getY() == origin.getY() - 1 && level.random.nextInt(3) == 0) {
                        level.sendParticles(
                                new BlockParticleOption(ParticleTypes.BLOCK, state),
                                pos.getX() + 0.5, pos.getY() + 1.02, pos.getZ() + 0.5,
                                2, 0.18, 0.08, 0.18, 0.06
                        );
                    }
                }
            }
        }

        if (placedAny && fissureAge % 4 == 0 && currRatio < 1.0) {
            float pitch = 0.52F + (float) currRatio * 0.35F;
            level.playSound(null, origin, SoundEvents.DEEPSLATE_BREAK, SoundSource.BLOCKS, 1.2F, pitch);
            level.playSound(null, origin, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.8F, pitch);
        }
    }

    private void finalizeRemainingBlocks(ServerLevel level, BlockPos origin) {
        if (this.cachedPlan == null) {
            this.cachedPlan = createRiftPlan(level, origin);
        }
        for (BlockPos clearPos : cachedPlan.airToClear) {
            if (!level.getBlockState(clearPos).isAir() && level.getBlockState(clearPos).getDestroySpeed(level, clearPos) >= 0) {
                level.removeBlock(clearPos, false);
            }
        }
        for (Map.Entry<BlockPos, BlockState> entry : cachedPlan.blocksToPlace.entrySet()) {
            BlockPos pos = entry.getKey();
            level.setBlock(pos, entry.getValue(), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof StarfallPortalBlockEntity portalBE) {
                portalBE.setPortalCenter(origin);
            }
        }
    }

    private static double horizontalDist(BlockPos origin, BlockPos target) {
        double dx = target.getX() - origin.getX();
        double dz = target.getZ() - origin.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public static void buildGroundRiftPortal(ServerLevel level, BlockPos center) {
        RiftPlan plan = createRiftPlan(level, center);
        for (BlockPos clearPos : plan.airToClear) {
            if (!level.getBlockState(clearPos).isAir() && level.getBlockState(clearPos).getDestroySpeed(level, clearPos) >= 0) {
                level.removeBlock(clearPos, false);
            }
        }
        for (Map.Entry<BlockPos, BlockState> entry : plan.blocksToPlace.entrySet()) {
            BlockPos pos = entry.getKey();
            level.setBlock(pos, entry.getValue(), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof StarfallPortalBlockEntity portalBE) {
                portalBE.setPortalCenter(center);
            }
        }
    }

    /**
     * 円をベースに、中心座標シードの角度ノイズで縁が雑にうねるポータル半径を返す（サーバー・クライアント共通）
     */
    public static double getJaggedPortalRadius(BlockPos center, double angle) {
        long seed = center.asLong() ^ 0x3F89D24B17C6A50EL;
        double p1 = ((seed & 0xFFFFL) / 65535.0) * Math.PI * 2.0;
        double p2 = (((seed >>> 16) & 0xFFFFL) / 65535.0) * Math.PI * 2.0;
        double p3 = (((seed >>> 32) & 0xFFFFL) / 65535.0) * Math.PI * 2.0;
        double p4 = (((seed >>> 48) & 0xFFFFL) / 65535.0) * Math.PI * 2.0;

        double wave =
                0.45 * Math.sin(angle * 3.0 + p1) +
                        0.35 * Math.sin(angle * 5.0 + p2) +
                        0.28 * Math.sin(angle * 9.0 + p3) +
                        0.22 * Math.sin(angle * 15.0 + p4);

        return PORTAL_BASE_RADIUS + wave * PORTAL_EDGE_ROUGHNESS;
    }

    /**
     * 中心座標をシードとして、サーバー・クライアント共通の不均一な12芒星プロファイル（外頂点12個＋内谷12個）を生成する
     */
    public static DodecagramProfile createDodecagramProfile(BlockPos center) {
        RandomSource seeded = RandomSource.create(center.asLong() ^ 0x5A3C9E17B24D80F1L);
        double rotOffset = seeded.nextDouble() * (Math.PI / 6.0);
        double[] outerRadii = new double[12];
        double[] innerRadii = new double[12];

        for (int i = 0; i < 12; i++) {
            // 長い主ひび割れ（28〜38マス）と中間のひび割れ（18〜26マス）のメリハリをつけた不均一12スパイク
            double base = (i % 2 == 0) ? 31.0 : 21.5;
            double jitter = (seeded.nextDouble() - 0.35) * 10.5;
            outerRadii[i] = Mth.clamp(base + jitter, SPIKE_MIN_OUTER_RADIUS, SPIKE_MAX_OUTER_RADIUS);

            // 円形ポータルの縁に食い込みすぎない谷の深さ（7.0〜9.6マス）
            innerRadii[i] = 7.0 + seeded.nextDouble() * 2.6;
        }
        return new DodecagramProfile(rotOffset, outerRadii, innerRadii);
    }

    public record DodecagramProfile(double rotOffset, double[] outerRadii, double[] innerRadii) {
        public double getRadiusAt(double angle) {
            double sector = Math.PI / 6.0;      // 30°（12芒星の1周期）
            double halfSector = Math.PI / 12.0; // 15°（頂点から谷までの角度）

            double rel = (angle - rotOffset) % (Math.PI * 2.0);
            if (rel < 0.0) {
                rel += Math.PI * 2.0;
            }

            int idx = ((int) Math.floor(rel / sector)) % 12;
            int nextIdx = (idx + 1) % 12;
            double localAngle = rel - idx * sector;

            double rA, rB, theta;
            if (localAngle <= halfSector) {
                rA = outerRadii[idx];
                rB = innerRadii[idx];
                theta = localAngle;
            } else {
                rA = innerRadii[idx];
                rB = outerRadii[nextIdx];
                theta = localAngle - halfSector;
            }

            double denom = rB * Math.sin(halfSector - theta) + rA * Math.sin(theta);
            if (denom <= 1.0E-6) {
                return Math.max(rA, rB);
            }
            return (rA * rB * Math.sin(halfSector)) / denom;
        }
    }

    public static boolean isInsidePortalVoxel(BlockPos center, int dx, int dz) {
        double dist = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        long cellHash = center.asLong() ^ (dx * 73428767L) ^ (dz * 912931L);
        double jitter = (((cellHash >>> 16) & 0xFFFFL) / 65535.0 - 0.5) * 1.4;
        double boundary = getJaggedPortalRadius(center, angle) + jitter;
        return dist <= boundary;
    }

    private static boolean isInsidePortalCircle(BlockPos center, int dx, int dz, RandomSource random) {
        return isInsidePortalVoxel(center, dx, dz);
    }

    private static RiftPlan createRiftPlan(ServerLevel level, BlockPos center) {
        RandomSource random = level.getRandom();
        BlockState portal = ModBlocks.STARFALL_PORTAL.get().defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cryingObsidian = Blocks.CRYING_OBSIDIAN.defaultBlockState();

        Map<BlockPos, BlockState> blocks = new HashMap<>();
        Set<BlockPos> airClear = new HashSet<>();

        DodecagramProfile dodecagram = createDodecagramProfile(center);
        int portalScanBound = (int) Math.ceil(PORTAL_MAX_RADIUS + PORTAL_RIM_THICKNESS) + 1;
        int fullScanBound = (int) Math.ceil(SPIKE_MAX_OUTER_RADIUS) + 1;
        int neighborRange = (int) Math.ceil(PORTAL_RIM_THICKNESS);

        // 1. 中央：円をベースに縁が雑にランダムなポータル領域を確定
        Set<Long> portalCoords = new HashSet<>();
        for (int dx = -portalScanBound; dx <= portalScanBound; dx++) {
            for (int dz = -portalScanBound; dz <= portalScanBound; dz++) {
                if (isInsidePortalCircle(center, dx, dz, random)) {
                    portalCoords.add(packOffset(dx, dz));

                    BlockPos floorPos = center.offset(dx, -1, dz);
                    BlockPos subFloorPos = center.offset(dx, -2, dz);
                    blocks.put(subFloorPos, (random.nextFloat() < 0.45F) ? cryingObsidian : obsidian);
                    blocks.put(floorPos, portal);

                    for (int dy = 0; dy <= 3; dy++) {
                        airClear.add(center.offset(dx, dy, dz));
                    }
                }
            }
        }

        // 2. 外周：ポータル全周の最小黒曜石カバー ＋ 遠くまで伸びる不均一12芒星ひび割れを生成
        for (int dx = -fullScanBound; dx <= fullScanBound; dx++) {
            for (int dz = -fullScanBound; dz <= fullScanBound; dz++) {
                if (portalCoords.contains(packOffset(dx, dz))) {
                    continue;
                }

                double dist = Math.sqrt(dx * dx + dz * dz);
                double angle = Math.atan2(dz, dx);
                double dodecaRadius = dodecagram.getRadiusAt(angle);

                // ポータル全周からの最短距離（浸食防止用の最低カバー厚判定）
                double minDistToPortal = Double.POSITIVE_INFINITY;
                if (Math.abs(dx) <= portalScanBound && Math.abs(dz) <= portalScanBound) {
                    for (int ox = -neighborRange; ox <= neighborRange; ox++) {
                        for (int oz = -neighborRange; oz <= neighborRange; oz++) {
                            if (portalCoords.contains(packOffset(dx + ox, dz + oz))) {
                                double d = Math.sqrt(ox * ox + oz * oz);
                                if (d < minDistToPortal) {
                                    minDistToPortal = d;
                                }
                            }
                        }
                    }
                }

                boolean inSafetyRim = minDistToPortal <= PORTAL_RIM_THICKNESS;
                boolean inDodecaSpike = dist <= dodecaRadius;

                if (inSafetyRim || inDodecaSpike) {
                    BlockPos floorPos = center.offset(dx, -1, dz);
                    if (level.getBlockState(floorPos).getDestroySpeed(level, floorPos) >= 0) {
                        // ポータル際ほど泣く黒曜石が多く、遠くのひび割れ先端ほど純黒曜石が濃くなる
                        float distRatio = Mth.clamp((float) ((dist - PORTAL_BASE_RADIUS) / (SPIKE_MAX_OUTER_RADIUS - PORTAL_BASE_RADIUS)), 0.0F, 1.0F);
                        float cryingProb = Mth.lerp(distRatio, 0.48F, 0.06F);
                        blocks.put(floorPos, (random.nextFloat() < cryingProb) ? cryingObsidian : obsidian);
                    }
                }
            }
        }

        return new RiftPlan(blocks, airClear);
    }

    private static long packOffset(int dx, int dz) {
        return (((long) dx) << 32) ^ (dz & 0xFFFFFFFFL);
    }

    private record RiftPlan(Map<BlockPos, BlockState> blocksToPlace, Set<BlockPos> airToClear) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("CenterX")) {
            setCenterPos(new BlockPos(tag.getInt("CenterX"), tag.getInt("CenterY"), tag.getInt("CenterZ")));
        }
        if (tag.contains("RitualAge")) {
            this.entityData.set(DATA_AGE, tag.getInt("RitualAge"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        BlockPos c = getCenterPos();
        tag.putInt("CenterX", c.getX());
        tag.putInt("CenterY", c.getY());
        tag.putInt("CenterZ", c.getZ());
        tag.putInt("RitualAge", getRitualAge());
    }
}