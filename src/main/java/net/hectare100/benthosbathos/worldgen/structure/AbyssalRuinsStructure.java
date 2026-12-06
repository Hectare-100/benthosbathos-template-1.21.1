package net.hectare100.benthosbathos.worldgen.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModStructures;
import net.hectare100.benthosbathos.worldgen.BlackSeaCircleHelper;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pools.DimensionPadding;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class AbyssalRuinsStructure extends Structure {

    // シンクホール底の泥層（Y = -50）の直上に接地する基準Y座標
    private static final int SEAFLOOR_SURFACE_Y = -49;

    public static final MapCodec<AbyssalRuinsStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            StructureTemplatePool.CODEC.fieldOf("start_pool").forGetter(s -> s.startPool),
            Codec.intRange(0, 20).fieldOf("size").forGetter(s -> s.maxDepth),
            Codec.intRange(1, 128).fieldOf("max_distance_from_center").forGetter(s -> s.maxDistanceFromCenter)
    ).apply(instance, AbyssalRuinsStructure::new));

    private final Holder<StructureTemplatePool> startPool;
    private final int maxDepth;
    private final int maxDistanceFromCenter;

    public AbyssalRuinsStructure(StructureSettings settings,
                                 Holder<StructureTemplatePool> startPool,
                                 int maxDepth,
                                 int maxDistanceFromCenter) {
        super(settings);
        this.startPool = startPool;
        this.maxDepth = maxDepth;
        this.maxDistanceFromCenter = maxDistanceFromCenter;
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        long worldSeed = context.seed();
        BlackSeaCircleHelper.syncWorldSeed(worldSeed);

        ChunkPos chunkPos = context.chunkPos();
        BlackSeaCircleHelper.SinkholeOrigin sinkhole = BlackSeaCircleHelper.findNearestSinkhole(
                chunkPos.getMiddleBlockX(),
                chunkPos.getMiddleBlockZ(),
                worldSeed,
                context.chunkGenerator().getBiomeSource(),
                context.randomState().sampler()
        );

        if (sinkhole == null) {
            return Optional.empty();
        }

        // シンクホール中心チャンクの直下を指定（シンクホール自体とは別構造物）
        int targetChunkX = sinkhole.centerX() >> 4;
        int targetChunkZ = sinkhole.centerZ() >> 4;
        if (chunkPos.x != targetChunkX || chunkPos.z != targetChunkZ) {
            return Optional.empty();
        }

        int centerX = sinkhole.centerX();
        int centerZ = sinkhole.centerZ();

        // 中層 Y=-16 で黒海バイオーム確認
        boolean isBlackSea = context.biomeSource().getNoiseBiome(
                QuartPos.fromBlock(centerX),
                QuartPos.fromBlock(-16),
                QuartPos.fromBlock(centerZ),
                context.randomState().sampler()
        ).is(ModBiomes.BLACK_SEA);

        if (!isBlackSea) {
            return Optional.empty();
        }

        BlockPos anchorPos = new BlockPos(centerX, SEAFLOOR_SURFACE_Y, centerZ);

        // 将来、自作Jigsaw連結パーツ（size > 0）へ切り替えた場合
        if (this.maxDepth > 0) {
            return JigsawPlacement.addPieces(
                    context,
                    this.startPool,
                    Optional.empty(),
                    this.maxDepth,
                    anchorPos,
                    false,
                    Optional.empty(),
                    this.maxDistanceFromCenter,
                    PoolAliasLookup.EMPTY,
                    DimensionPadding.ZERO,
                    LiquidSettings.IGNORE_WATERLOGGING
            );
        }

        // 構造群（クラスター）生成モード：全棟を泥層直上（Y = -49）へ高密度配置
        RandomSource random = context.random();
        StructureTemplatePool pool = this.startPool.value();
        List<PoolElementStructurePiece> clusterPieces = new ArrayList<>();
        List<BoundingBox> occupiedBoxes = new ArrayList<>();

        // 1. 中心の主遺跡（1棟目）を配置（チェスト確定）
        tryPlaceClusterMember(context, pool, random, anchorPos, clusterPieces, occupiedBoxes, 1, true);

        // 2. 周囲に衛星遺跡を高密度展開（合計 22〜28 棟）
        int targetTotalBuildings = 22 + random.nextInt(7);
        int maxAttempts = 150;

        for (int attempt = 0; attempt < maxAttempts && clusterPieces.size() < targetTotalBuildings; attempt++) {
            // 中心直下（半径 8〜24）と外側（半径 16〜44）に密に分布させる
            double dist = (attempt < 55)
                    ? (8.0 + random.nextDouble() * 16.0)
                    : (16.0 + random.nextDouble() * 28.0);
            double angle = random.nextDouble() * Math.PI * 2.0;

            int px = centerX + (int) Math.round(Math.cos(angle) * dist);
            int pz = centerZ + (int) Math.round(Math.sin(angle) * dist);

            // 衛星遺跡は約55%の確率でチェストを設置
            boolean spawnChest = random.nextFloat() < 0.55F;

            tryPlaceClusterMember(
                    context,
                    pool,
                    random,
                    new BlockPos(px, SEAFLOOR_SURFACE_Y, pz),
                    clusterPieces,
                    occupiedBoxes,
                    1,
                    spawnChest
            );
        }

        if (clusterPieces.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new GenerationStub(anchorPos, builder -> {
            for (PoolElementStructurePiece piece : clusterPieces) {
                builder.addPiece(piece);
            }
        }));
    }

    private static void tryPlaceClusterMember(GenerationContext context,
                                              StructureTemplatePool pool,
                                              RandomSource random,
                                              BlockPos pos,
                                              List<PoolElementStructurePiece> outPieces,
                                              List<BoundingBox> occupiedBoxes,
                                              int padding,
                                              boolean spawnChest) {
        StructurePoolElement element = pool.getRandomTemplate(random);
        Rotation rotation = Rotation.getRandom(random);
        BoundingBox rawBox = element.getBoundingBox(context.structureTemplateManager(), pos, rotation);

        // 既存の建物と重ならないよう最小余白付きで衝突判定
        BoundingBox paddedBox = new BoundingBox(
                rawBox.minX() - padding,
                rawBox.minY(),
                rawBox.minZ() - padding,
                rawBox.maxX() + padding,
                rawBox.maxY(),
                rawBox.maxZ() + padding
        );

        for (BoundingBox existing : occupiedBoxes) {
            if (existing.intersects(paddedBox)) {
                return;
            }
        }

        // 幅または奥行が10以上の建物を大型遺跡と判定
        boolean isLarge = (rawBox.getXSpan() >= 10 || rawBox.getZSpan() >= 10);

        PoolElementStructurePiece piece = new RuinWithChestPiece(
                context.structureTemplateManager(),
                element,
                pos,
                element.getGroundLevelDelta(),
                rotation,
                rawBox,
                LiquidSettings.IGNORE_WATERLOGGING,
                spawnChest,
                isLarge
        );

        outPieces.add(piece);
        occupiedBoxes.add(paddedBox);
    }

    @Override
    public StructureType<?> type() {
        return ModStructures.ABYSSAL_RUINS_TYPE.get();
    }

    /**
     * 建物配置後に水没チェストとルートテーブル（バニラ海底遺跡＋独自アイテム）を付与するピース
     */
    private static class RuinWithChestPiece extends PoolElementStructurePiece {
        private final boolean spawnChest;
        private final boolean isLarge;

        public RuinWithChestPiece(StructureTemplateManager manager,
                                  StructurePoolElement element,
                                  BlockPos pos,
                                  int groundLevelDelta,
                                  Rotation rotation,
                                  BoundingBox box,
                                  LiquidSettings liquidSettings,
                                  boolean spawnChest,
                                  boolean isLarge) {
            super(manager, element, pos, groundLevelDelta, rotation, box, liquidSettings);
            this.spawnChest = spawnChest;
            this.isLarge = isLarge;
        }

        @Override
        public void postProcess(WorldGenLevel level,
                                StructureManager structureManager,
                                ChunkGenerator generator,
                                RandomSource random,
                                BoundingBox chunkBox,
                                ChunkPos chunkPos,
                                BlockPos pivot) {
            super.postProcess(level, structureManager, generator, random, chunkBox, chunkPos, pivot);

            if (!this.spawnChest) {
                return;
            }

            // 建物中心が現在のチャンクに含まれるタイミングでのみチェストを配置
            int centerX = (this.boundingBox.minX() + this.boundingBox.maxX()) / 2;
            int centerZ = (this.boundingBox.minZ() + this.boundingBox.maxZ()) / 2;
            if (!chunkBox.isInside(centerX, this.boundingBox.minY(), centerZ)) {
                return;
            }

            // 建物内部の床面（minY または minY+1）で水が満たされている空きマスを探す
            List<BlockPos> candidates = new ArrayList<>();
            int scanMinX = Math.max(this.boundingBox.minX() + 1, chunkBox.minX());
            int scanMaxX = Math.min(this.boundingBox.maxX() - 1, chunkBox.maxX());
            int scanMinZ = Math.max(this.boundingBox.minZ() + 1, chunkBox.minZ());
            int scanMaxZ = Math.min(this.boundingBox.maxZ() - 1, chunkBox.maxZ());

            for (int x = scanMinX; x <= scanMaxX; x++) {
                for (int z = scanMinZ; z <= scanMaxZ; z++) {
                    for (int y = this.boundingBox.minY(); y <= this.boundingBox.minY() + 1; y++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        BlockState state = level.getBlockState(pos);
                        BlockState below = level.getBlockState(pos.below());
                        if (state.is(Blocks.WATER) && below.isSolidRender(level, pos.below())) {
                            candidates.add(pos);
                            break;
                        }
                    }
                }
            }

            if (candidates.isEmpty()) {
                return;
            }

            BlockPos chestPos = candidates.get(random.nextInt(candidates.size()));
            Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);

            BlockState chestState = Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, facing)
                    .setValue(ChestBlock.WATERLOGGED, true);

            level.setBlock(chestPos, chestState, 2);

            BlockEntity be = level.getBlockEntity(chestPos);
            if (be instanceof RandomizableContainerBlockEntity container) {
                ResourceKey<LootTable> lootTable = ResourceKey.create(
                        Registries.LOOT_TABLE,
                        ResourceLocation.fromNamespaceAndPath(
                                BenthosBathos.MODID,
                                this.isLarge ? "chests/abyssal_ruins_big" : "chests/abyssal_ruins_small"
                        )
                );
                container.setLootTable(lootTable, random.nextLong());
            }
        }
    }
}